"""IrssiDroid backend bridge: Unix socket <-> SQLite <-> FastAPI/WebSocket <-> Ntfy & DCC."""

from __future__ import annotations

import asyncio
import gzip
import hashlib
import hmac
import html as html_lib
import ipaddress
import json
import logging
import os
import re
import shutil
import socket
import sqlite3
import subprocess
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any
from urllib.parse import quote, urljoin, urlparse

import httpx
import yaml
from dotenv import load_dotenv
from fastapi import (
    Depends,
    FastAPI,
    File,
    Form,
    HTTPException,
    Query,
    UploadFile,
    WebSocket,
    WebSocketDisconnect,
    status,
)
from fastapi.responses import FileResponse, Response
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, Field

load_dotenv()

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)
log = logging.getLogger("irssi-bridge")

SOCKET_PATH = Path(os.getenv("IRSSI_BRIDGE_SOCK", "/run/irssi-bridge/irssi.sock"))
DB_PATH = Path(os.getenv("IRSSI_BRIDGE_DB", "/opt/irssi-bridge/data/history.db"))
DCC_DIR = Path(os.getenv("IRSSI_DCC_DIR", "/opt/irssi-bridge/dcc_tmp"))
DCC_IN_DIR = DCC_DIR / "received"
PREVIEW_CACHE_DIR = DB_PATH.parent / "preview_cache"
MAX_PREVIEW_BYTES = 5 * 1024 * 1024  # 5 MB
PREVIEW_TTL_OK = 24 * 3600
PREVIEW_TTL_NEG = 15 * 60
AUTOOP_FILE = Path(os.getenv("IRSSI_AUTOOP_FILE", str(Path.home() / ".irssi" / "autoop")))
SCRIPTS_DIR = Path(os.getenv("IRSSI_SCRIPTS_DIR", str(Path.home() / ".irssi" / "scripts")))
IRCLOGS_DIR = Path(os.getenv("IRSSI_LOGS_DIR", str(Path.home() / "irclogs")))
ARCHIVE_DIR = IRCLOGS_DIR / "archive"
CATALOG_CACHE_FILE = DB_PATH.parent / "scripts_catalog.json"
CATALOG_URL = "https://scripts.irssi.org/scripts.yml"
RAW_SCRIPT_BASE = "https://raw.githubusercontent.com/irssi/scripts.irssi.org/master/scripts/"
SAFE_SCRIPT_RE = re.compile(r"^[A-Za-z0-9_.-]+\.pl$")
_perl_module_cache: dict[str, bool] = {}
MAX_DCC_BYTES = int(os.getenv("MAX_DCC_BYTES", str(50 * 1024 * 1024)))  # 50 MB
AUTH_TOKEN = os.getenv("IRSSI_BRIDGE_TOKEN", "")
NTFY_URL = os.getenv("NTFY_URL", "http://127.0.0.1:8084").rstrip("/")
NTFY_TOPIC = os.getenv("NTFY_TOPIC", "IRC")
NTFY_TOKEN = os.getenv("NTFY_TOKEN", "")
NTFY_ENABLED = os.getenv("NTFY_ENABLED", "1") == "1"
NTFY_NOTIFY_WHEN_ACTIVE = os.getenv("NTFY_NOTIFY_WHEN_ACTIVE", "0") == "1"
MAX_MESSAGES_PER_CHANNEL = int(os.getenv("MAX_MESSAGES_PER_CHANNEL", "2500"))

bearer_scheme = HTTPBearer(auto_error=False)


def now_ms() -> int:
    return int(time.time() * 1000)


def check_token(candidate: str | None) -> bool:
    if not AUTH_TOKEN or not candidate:
        return False
    return hmac.compare_digest(candidate.encode("utf-8"), AUTH_TOKEN.encode("utf-8"))


async def require_auth(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
) -> str:
    token = credentials.credentials if credentials else None
    if not check_token(token):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing token",
        )
    return token or ""


def sanitize_filename(name: str) -> str:
    base = Path(name or "plik").name
    clean = re.sub(r"[^A-Za-z0-9._-]+", "_", base).strip("._")
    return clean[:120] or f"file_{int(time.time())}"


class MessageStore:
    """Thread-safe lightweight SQLite store (WAL mode) for channels, settings, and message backlog."""

    DEFAULT_NOTIFY_SETTINGS: dict[str, Any] = {
        "enabled": NTFY_ENABLED,
        "notify_pm": True,
        "notify_highlight": True,
        "notify_all": False,
        "notify_when_shell_active": False,
        "otr_no_log": True,
        "keywords": "",
        "topic": NTFY_TOPIC,
    }

    def __init__(self, path: Path) -> None:
        self.path = path
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.conn = sqlite3.connect(str(self.path), check_same_thread=False)
        self.conn.row_factory = sqlite3.Row
        self.conn.execute("PRAGMA journal_mode=WAL;")
        self.conn.execute("PRAGMA synchronous=NORMAL;")
        self._init_schema()

    def _init_schema(self) -> None:
        self.conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS channels (
                network TEXT NOT NULL,
                target TEXT NOT NULL,
                is_pm INTEGER NOT NULL DEFAULT 0,
                topic TEXT NOT NULL DEFAULT '',
                own_nick TEXT NOT NULL DEFAULT '',
                last_msg_ts INTEGER NOT NULL DEFAULT 0,
                last_msg_preview TEXT NOT NULL DEFAULT '',
                last_read_id INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0,
                highlight_count INTEGER NOT NULL DEFAULT 0,
                notify_mode TEXT NOT NULL DEFAULT 'default',
                pinned INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (network, target)
            );

            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS nick_marks (
                network TEXT NOT NULL,
                scope_target TEXT NOT NULL,
                nick TEXT NOT NULL,
                color_hex TEXT NOT NULL DEFAULT '',
                highlight_bg INTEGER NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                notify_msg INTEGER NOT NULL DEFAULT 0,
                notify_join INTEGER NOT NULL DEFAULT 0,
                notify_part_quit INTEGER NOT NULL DEFAULT 0,
                notify_nick INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (network, scope_target, nick)
            );

            CREATE TABLE IF NOT EXISTS messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                network TEXT NOT NULL,
                target TEXT NOT NULL,
                nick TEXT NOT NULL,
                text TEXT NOT NULL,
                kind TEXT NOT NULL,
                is_pm INTEGER NOT NULL DEFAULT 0,
                is_highlight INTEGER NOT NULL DEFAULT 0,
                ts INTEGER NOT NULL
            );

            CREATE INDEX IF NOT EXISTS idx_messages_lookup
                ON messages (network, target, id DESC);
            """
        )
        cols = {r["name"] for r in self.conn.execute("PRAGMA table_info(channels)").fetchall()}
        if "notify_mode" not in cols:
            self.conn.execute("ALTER TABLE channels ADD COLUMN notify_mode TEXT NOT NULL DEFAULT 'default'")
        if "pinned" not in cols:
            self.conn.execute("ALTER TABLE channels ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        if "no_log" not in cols:
            self.conn.execute("ALTER TABLE channels ADD COLUMN no_log INTEGER NOT NULL DEFAULT 0")
        self.conn.commit()

    def set_channel_no_log(self, network: str, target: str, no_log: bool) -> None:
        self.conn.execute(
            "UPDATE channels SET no_log = ? WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (1 if no_log else 0, network, target),
        )
        self.conn.commit()

    def is_channel_no_log(self, network: str, target: str) -> bool:
        row = self.conn.execute(
            "SELECT no_log FROM channels WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (network, target),
        ).fetchone()
        return bool(row["no_log"]) if row else False

    def get_nick_marks(self) -> list[dict[str, Any]]:
        rows = self.conn.execute(
            """
            SELECT network, scope_target, nick, color_hex, highlight_bg, note,
                   notify_msg, notify_join, notify_part_quit, notify_nick
            FROM nick_marks
            ORDER BY nick COLLATE NOCASE ASC, scope_target COLLATE NOCASE ASC
            """
        ).fetchall()
        return [
            {
                "network": r["network"],
                "scope_target": r["scope_target"],
                "nick": r["nick"],
                "color_hex": r["color_hex"],
                "highlight_bg": bool(r["highlight_bg"]),
                "note": r["note"],
                "notify_msg": bool(r["notify_msg"]),
                "notify_join": bool(r["notify_join"]),
                "notify_part_quit": bool(r["notify_part_quit"]),
                "notify_nick": bool(r["notify_nick"]),
            }
            for r in rows
        ]

    def upsert_nick_mark(self, data: dict[str, Any]) -> dict[str, Any]:
        net = str(data.get("network") or "")
        scope = str(data.get("scope_target") or "*")
        nick = str(data.get("nick") or "").strip()
        self.conn.execute(
            """
            INSERT INTO nick_marks (
                network, scope_target, nick, color_hex, highlight_bg, note,
                notify_msg, notify_join, notify_part_quit, notify_nick
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(network, scope_target, nick) DO UPDATE SET
                color_hex = excluded.color_hex,
                highlight_bg = excluded.highlight_bg,
                note = excluded.note,
                notify_msg = excluded.notify_msg,
                notify_join = excluded.notify_join,
                notify_part_quit = excluded.notify_part_quit,
                notify_nick = excluded.notify_nick
            """,
            (
                net,
                scope,
                nick,
                str(data.get("color_hex") or ""),
                1 if data.get("highlight_bg") else 0,
                str(data.get("note") or ""),
                1 if data.get("notify_msg") else 0,
                1 if data.get("notify_join") else 0,
                1 if data.get("notify_part_quit") else 0,
                1 if data.get("notify_nick") else 0,
            ),
        )
        self.conn.commit()
        return {"ok": True}

    def delete_nick_mark(self, network: str, scope_target: str, nick: str) -> None:
        self.conn.execute(
            """
            DELETE FROM nick_marks
            WHERE LOWER(network) = LOWER(?) AND LOWER(scope_target) = LOWER(?) AND LOWER(nick) = LOWER(?)
            """,
            (network, scope_target, nick),
        )
        self.conn.commit()

    def find_nick_mark(self, network: str, target: str, nick: str) -> dict[str, Any] | None:
        # Prefer channel-specific mark, fall back to global ('*')
        row = self.conn.execute(
            """
            SELECT network, scope_target, nick, color_hex, highlight_bg, note,
                   notify_msg, notify_join, notify_part_quit, notify_nick
            FROM nick_marks
            WHERE LOWER(nick) = LOWER(?)
              AND (LOWER(network) = LOWER(?) OR network = '')
              AND (LOWER(scope_target) = LOWER(?) OR scope_target = '*')
            ORDER BY CASE WHEN scope_target = '*' THEN 1 ELSE 0 END ASC
            LIMIT 1
            """,
            (nick, network, target),
        ).fetchone()
        if not row:
            return None
        return {
            "network": row["network"],
            "scope_target": row["scope_target"],
            "nick": row["nick"],
            "color_hex": row["color_hex"],
            "highlight_bg": bool(row["highlight_bg"]),
            "note": row["note"],
            "notify_msg": bool(row["notify_msg"]),
            "notify_join": bool(row["notify_join"]),
            "notify_part_quit": bool(row["notify_part_quit"]),
            "notify_nick": bool(row["notify_nick"]),
        }

    def get_notify_settings(self) -> dict[str, Any]:
        row = self.conn.execute("SELECT value FROM settings WHERE key = 'notifications'").fetchone()
        merged = dict(self.DEFAULT_NOTIFY_SETTINGS)
        if row:
            try:
                loaded = json.loads(row["value"])
                if isinstance(loaded, dict):
                    merged.update(loaded)
            except json.JSONDecodeError:
                pass
        return merged

    def set_notify_settings(self, data: dict[str, Any]) -> dict[str, Any]:
        merged = self.get_notify_settings()
        for k in self.DEFAULT_NOTIFY_SETTINGS:
            if k in data and data[k] is not None:
                merged[k] = data[k]
        self.conn.execute(
            """
            INSERT INTO settings (key, value) VALUES ('notifications', ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
            """,
            (json.dumps(merged, ensure_ascii=False),),
        )
        self.conn.commit()
        return merged

    def set_channel_notify_mode(self, network: str, target: str, mode: str) -> None:
        if mode not in ("default", "all", "mentions", "mute"):
            raise ValueError("Invalid notify_mode")
        self.conn.execute(
            "UPDATE channels SET notify_mode = ? WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (mode, network, target),
        )
        self.conn.commit()

    def get_channel_notify_mode(self, network: str, target: str) -> str:
        row = self.conn.execute(
            "SELECT notify_mode FROM channels WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (network, target),
        ).fetchone()
        return str(row["notify_mode"]) if row and row["notify_mode"] else "default"

    def set_channel_pinned(self, network: str, target: str, pinned: bool) -> None:
        self.conn.execute(
            "UPDATE channels SET pinned = ? WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (1 if pinned else 0, network, target),
        )
        self.conn.commit()

    def clear_messages(self, network: str, target: str) -> int:
        cur = self.conn.execute(
            "DELETE FROM messages WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
            (network, target),
        )
        self.conn.execute(
            """
            UPDATE channels
            SET last_msg_preview = '', unread_count = 0, highlight_count = 0
            WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)
            """,
            (network, target),
        )
        self.conn.commit()
        return cur.rowcount

    def upsert_channel(
        self,
        network: str,
        target: str,
        is_pm: bool,
        topic: str | None = None,
        own_nick: str | None = None,
    ) -> None:
        self.conn.execute(
            """
            INSERT INTO channels (network, target, is_pm, topic, own_nick)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(network, target) DO UPDATE SET
                is_pm = excluded.is_pm,
                topic = COALESCE(NULLIF(excluded.topic, ''), channels.topic),
                own_nick = COALESCE(NULLIF(excluded.own_nick, ''), channels.own_nick)
            """,
            (network, target, 1 if is_pm else 0, topic or "", own_nick or ""),
        )
        self.conn.commit()

    def set_topic(self, network: str, target: str, topic: str) -> None:
        self.conn.execute(
            """
            INSERT INTO channels (network, target, is_pm, topic)
            VALUES (?, ?, 0, ?)
            ON CONFLICT(network, target) DO UPDATE SET topic = excluded.topic
            """,
            (network, target, topic),
        )
        self.conn.commit()

    def add_message(self, event: dict[str, Any], increment_unread: bool = True) -> dict[str, Any]:
        network = str(event.get("network") or "")
        target = str(event.get("target") or "")
        nick = str(event.get("nick") or "")
        text = str(event.get("text") or "")
        kind = str(event.get("kind") or "msg")
        is_pm = 1 if event.get("is_pm") else 0
        is_highlight = 1 if event.get("is_highlight") else 0
        ts = int(event.get("ts") or now_ms())

        cur = self.conn.execute(
            """
            INSERT INTO messages (network, target, nick, text, kind, is_pm, is_highlight, ts)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (network, target, nick, text, kind, is_pm, is_highlight, ts),
        )
        msg_id = int(cur.lastrowid)

        preview = f"{nick}: {text}" if kind not in ("event",) else f"* {nick} {text}"
        if len(preview) > 120:
            preview = preview[:117] + "..."

        is_own = kind in ("own", "own_action")
        is_event = kind == "event"
        add_unread = 1 if (increment_unread and not is_own and not is_event) else 0
        add_hl = 1 if (increment_unread and not is_own and is_highlight) else 0

        self.conn.execute(
            """
            INSERT INTO channels (
                network, target, is_pm, last_msg_ts, last_msg_preview,
                unread_count, highlight_count
            )
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(network, target) DO UPDATE SET
                is_pm = excluded.is_pm,
                last_msg_ts = CASE WHEN ? = 1 THEN channels.last_msg_ts ELSE excluded.last_msg_ts END,
                last_msg_preview = CASE WHEN ? = 1 THEN channels.last_msg_preview ELSE excluded.last_msg_preview END,
                unread_count = channels.unread_count + ?,
                highlight_count = channels.highlight_count + ?
            """,
            (
                network,
                target,
                is_pm,
                ts if not is_event else 0,
                preview if not is_event else "",
                add_unread,
                add_hl,
                1 if is_event else 0,
                1 if is_event else 0,
                add_unread,
                add_hl,
            ),
        )

        if msg_id % 100 == 0:
            self.conn.execute(
                """
                DELETE FROM messages
                WHERE network = ? AND target = ?
                  AND id NOT IN (
                      SELECT id FROM messages
                      WHERE network = ? AND target = ?
                      ORDER BY id DESC
                      LIMIT ?
                  )
                """,
                (network, target, network, target, MAX_MESSAGES_PER_CHANNEL),
            )
        self.conn.commit()

        return {
            "id": msg_id,
            "network": network,
            "target": target,
            "nick": nick,
            "text": text,
            "kind": kind,
            "is_pm": bool(is_pm),
            "is_highlight": bool(is_highlight),
            "ts": ts,
        }

    def mark_read(self, network: str, target: str, last_read_id: int | None = None) -> None:
        if last_read_id is None:
            row = self.conn.execute(
                "SELECT COALESCE(MAX(id), 0) AS max_id FROM messages WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
                (network, target),
            ).fetchone()
            last_read_id = int(row["max_id"]) if row else 0
        self.conn.execute(
            """
            UPDATE channels
            SET last_read_id = MAX(last_read_id, ?),
                unread_count = 0,
                highlight_count = 0
            WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)
            """,
            (last_read_id, network, target),
        )
        self.conn.commit()

    def get_channels(self, ignored_masks: list[str] | None = None) -> list[dict[str, Any]]:
        masks_lower = [m.lower() for m in (ignored_masks or [])]

        def is_ignored(nick: str) -> bool:
            ln = nick.lower()
            for m in masks_lower:
                if m == ln or m == f"{ln}!*@*" or m.startswith(f"{ln}!"):
                    return True
            return False

        rows = self.conn.execute(
            """
            SELECT network, target, is_pm, topic, own_nick,
                   last_msg_ts, last_msg_preview, last_read_id,
                   unread_count, highlight_count, notify_mode, pinned
            FROM channels
            ORDER BY pinned DESC, is_pm DESC, highlight_count DESC, last_msg_ts DESC, target COLLATE NOCASE ASC
            """
        ).fetchall()
        return [
            {
                "network": r["network"],
                "target": r["target"],
                "is_pm": bool(r["is_pm"]),
                "topic": r["topic"],
                "own_nick": r["own_nick"],
                "last_msg_ts": r["last_msg_ts"],
                "last_msg_preview": r["last_msg_preview"],
                "last_read_id": r["last_read_id"],
                "unread_count": r["unread_count"],
                "highlight_count": r["highlight_count"],
                "notify_mode": r["notify_mode"] or "default",
                "pinned": bool(r["pinned"]),
                "ignored": bool(r["is_pm"]) and is_ignored(r["target"]),
            }
            for r in rows
        ]

    def get_messages(
        self,
        network: str,
        target: str,
        before_id: int | None = None,
        after_id: int | None = None,
        limit: int = 100,
    ) -> list[dict[str, Any]]:
        limit = max(1, min(limit, 300))
        if after_id is not None:
            rows = self.conn.execute(
                """
                SELECT id, network, target, nick, text, kind, is_pm, is_highlight, ts
                FROM messages
                WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?) AND id > ?
                ORDER BY id ASC
                LIMIT ?
                """,
                (network, target, after_id, limit),
            ).fetchall()
        elif before_id is not None:
            rows = self.conn.execute(
                """
                SELECT id, network, target, nick, text, kind, is_pm, is_highlight, ts
                FROM messages
                WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?) AND id < ?
                ORDER BY id DESC
                LIMIT ?
                """,
                (network, target, before_id, limit),
            ).fetchall()
            rows = list(reversed(rows))
        else:
            rows = self.conn.execute(
                """
                SELECT id, network, target, nick, text, kind, is_pm, is_highlight, ts
                FROM messages
                WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)
                ORDER BY id DESC
                LIMIT ?
                """,
                (network, target, limit),
            ).fetchall()
            rows = list(reversed(rows))

        return [
            {
                "id": r["id"],
                "network": r["network"],
                "target": r["target"],
                "nick": r["nick"],
                "text": r["text"],
                "kind": r["kind"],
                "is_pm": bool(r["is_pm"]),
                "is_highlight": bool(r["is_highlight"]),
                "ts": r["ts"],
            }
            for r in rows
        ]


class BridgeHub:
    """Manages connected Android WebSocket clients and the irssi Unix socket connection."""

    def __init__(self, store: MessageStore) -> None:
        self.store = store
        self.irssi_writer: asyncio.StreamWriter | None = None
        self.irssi_server: asyncio.AbstractServer | None = None
        self.servers: list[dict[str, Any]] = []
        self.ignores: list[str] = []
        self.live_channels: set[tuple[str, str]] = set()
        self.has_synced: bool = False
        self.loaded_scripts: set[str] = set()
        self.otr_states: dict[str, str] = {}
        self.dcc_offers: list[dict[str, Any]] = []
        self.clients: dict[WebSocket, tuple[str, str] | None] = {}
        self.http_client: httpx.AsyncClient | None = None
        self._last_ntfy_ts = 0.0

    @property
    def irssi_connected(self) -> bool:
        return self.irssi_writer is not None and not self.irssi_writer.is_closing()

    async def start(self) -> None:
        DCC_DIR.mkdir(parents=True, exist_ok=True)
        DCC_IN_DIR.mkdir(parents=True, exist_ok=True)
        PREVIEW_CACHE_DIR.mkdir(parents=True, exist_ok=True)
        self.http_client = httpx.AsyncClient(timeout=8.0)
        SOCKET_PATH.parent.mkdir(parents=True, exist_ok=True)
        if SOCKET_PATH.exists():
            SOCKET_PATH.unlink()
        self.irssi_server = await asyncio.start_unix_server(
            self._handle_irssi_client,
            path=str(SOCKET_PATH),
        )
        os.chmod(SOCKET_PATH, 0o660)
        log.info("Listening for irssi on %s", SOCKET_PATH)

    async def stop(self) -> None:
        if self.irssi_writer:
            self.irssi_writer.close()
        if self.irssi_server:
            self.irssi_server.close()
            await self.irssi_server.wait_closed()
        if SOCKET_PATH.exists():
            try:
                SOCKET_PATH.unlink()
            except OSError:
                pass
        if self.http_client:
            await self.http_client.aclose()

    async def send_to_irssi(self, payload: dict[str, Any]) -> bool:
        if not self.irssi_connected or self.irssi_writer is None:
            return False
        try:
            line = (json.dumps(payload, ensure_ascii=False) + "\n").encode("utf-8")
            self.irssi_writer.write(line)
            await self.irssi_writer.drain()
            return True
        except Exception as exc:
            log.warning("Failed writing to irssi socket: %s", exc)
            return False

    async def broadcast(self, event: dict[str, Any]) -> None:
        dead: list[WebSocket] = []
        payload = json.dumps(event, ensure_ascii=False)
        for ws in list(self.clients.keys()):
            try:
                await ws.send_text(payload)
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.clients.pop(ws, None)

    def get_channels_with_status(self) -> list[dict[str, Any]]:
        channels = self.store.get_channels(self.ignores)
        for ch in channels:
            if ch.get("is_pm") or not self.has_synced:
                ch["joined"] = True
            else:
                key = (str(ch.get("network") or "").lower(), str(ch.get("target") or "").lower())
                ch["joined"] = key in self.live_channels
        return channels

    async def broadcast_channels(self) -> None:
        await self.broadcast(
            {
                "type": "channels_update",
                "irssi_connected": self.irssi_connected,
                "servers": self.servers,
                "channels": self.get_channels_with_status(),
            }
        )

    def _is_target_actively_viewed(self, network: str, target: str) -> bool:
        for active in self.clients.values():
            if active and active[0].lower() == network.lower() and active[1].lower() == target.lower():
                return True
        return False

    def _is_tmux_attached(self) -> bool:
        try:
            res = subprocess.run(
                ["tmux", "list-clients"],
                capture_output=True,
                text=True,
                timeout=1.5,
            )
            return res.returncode == 0 and bool(res.stdout.strip())
        except Exception:
            return False

    def _should_notify(self, msg: dict[str, Any], actively_viewed: bool) -> bool:
        cfg = self.store.get_notify_settings()
        if not cfg.get("enabled", True):
            return False
        if not cfg.get("notify_when_shell_active", False) and self._is_tmux_attached():
            return False
        if actively_viewed:
            return False
        if msg["kind"] in ("own", "own_action"):
            return False

        # Per-nick watchlist alerts (even for events!)
        mark = self.store.find_nick_mark(msg["network"], msg["target"], msg["nick"])
        if mark:
            if msg["kind"] == "event":
                t = str(msg.get("text") or "").lower()
                if "dołączył" in t and mark.get("notify_join"):
                    return True
                if ("opuścił" in t or "rozłączył" in t) and mark.get("notify_part_quit"):
                    return True
                if "zmienił(a) nick" in t and mark.get("notify_nick"):
                    return True
                return False
            if mark.get("notify_msg"):
                return True

        if msg["kind"] == "event":
            return False

        mode = self.store.get_channel_notify_mode(msg["network"], msg["target"])
        if mode == "mute":
            return False
        if mode == "all":
            return True

        kw_raw = str(cfg.get("keywords") or "")
        text_lower = str(msg.get("text") or "").lower()
        keyword_hit = any(k.strip().lower() in text_lower for k in kw_raw.split(",") if k.strip())

        if mode == "mentions":
            return bool(msg["is_pm"] or msg["is_highlight"] or keyword_hit)

        if msg["is_pm"] and cfg.get("notify_pm", True):
            return True
        if (msg["is_highlight"] or keyword_hit) and cfg.get("notify_highlight", True):
            return True
        if not msg["is_pm"] and cfg.get("notify_all", False):
            return True
        return False

    async def _send_ntfy(self, msg: dict[str, Any], force: bool = False) -> tuple[bool, str]:
        cfg = self.store.get_notify_settings()
        topic = str(cfg.get("topic") or NTFY_TOPIC).strip()
        if not topic or not self.http_client:
            return False, "Missing Ntfy topic"
        now = time.monotonic()
        if not force and now - self._last_ntfy_ts < 1.0:
            return False, "Rate limited"
        self._last_ntfy_ts = now

        net = str(msg.get("network") or "")
        tgt = str(msg.get("target") or "")
        deep_link = f"irssidroid://chat?network={quote(net, safe='')}&target={quote(tgt, safe='')}"

        title = f"PM: {msg['nick']}" if msg.get("is_pm") else f"{tgt} - {msg['nick']}"
        body = str(msg.get("text") or "")
        headers: dict[str, str] = {}
        if NTFY_TOKEN:
            headers["Authorization"] = f"Bearer {NTFY_TOKEN}"

        payload = {
            "topic": topic,
            "title": title,
            "message": body,
            "priority": 4 if msg.get("is_pm") else 3,
            "tags": ["speech_balloon" if msg.get("is_pm") else "bell"],
            "click": deep_link,
        }

        try:
            resp = await self.http_client.post(f"{NTFY_URL}/", json=payload, headers=headers)
            if resp.status_code >= 400:
                log.warning("Ntfy returned HTTP %s: %s", resp.status_code, resp.text[:200])
                return False, f"HTTP {resp.status_code}"
            return True, "ok"
        except Exception as exc:
            log.warning("Failed sending Ntfy notification: %s", exc)
            return False, str(exc)

    async def _handle_irssi_event(self, event: dict[str, Any]) -> None:
        etype = event.get("type")

        if etype == "sync":
            self.servers = event.get("servers") or []
            self.ignores = [str(m) for m in (event.get("ignores") or [])]
            live: set[tuple[str, str]] = set()
            for ch in event.get("channels") or []:
                net = str(ch.get("network") or "")
                tgt = str(ch.get("target") or "")
                live.add((net.lower(), tgt.lower()))
                self.store.upsert_channel(
                    network=net,
                    target=tgt,
                    is_pm=False,
                    topic=str(ch.get("topic") or ""),
                    own_nick=str(ch.get("own_nick") or ""),
                )
            self.live_channels = live
            self.has_synced = True
            for q in event.get("queries") or []:
                self.store.upsert_channel(
                    network=str(q.get("network") or ""),
                    target=str(q.get("target") or ""),
                    is_pm=True,
                    own_nick=str(q.get("own_nick") or ""),
                )
            await self.broadcast_channels()
            return

        if etype == "topic":
            net = str(event.get("network") or "")
            tgt = str(event.get("target") or "")
            topic = str(event.get("topic") or "")
            self.store.set_topic(net, tgt, topic)
            await self.broadcast(
                {
                    "type": "topic",
                    "network": net,
                    "target": tgt,
                    "topic": topic,
                    "by": str(event.get("by") or ""),
                    "ts": int(event.get("ts") or now_ms()),
                }
            )
            await self.broadcast_channels()
            return

        if etype == "scripts_loaded":
            self.loaded_scripts = {str(s).lower() for s in (event.get("loaded") or [])}
            await self.broadcast({"type": "scripts_update", "scripts": build_scripts_list(self.loaded_scripts)})
            return

        if etype == "otr_status":
            net = str(event.get("network") or "")
            tgt = str(event.get("target") or "")
            state = str(event.get("state") or "off")
            self.otr_states[f"{net.lower()}|{tgt.lower()}"] = state
            await self.broadcast(event)
            return

        if etype == "dcc_offer":
            offer = {
                "network": str(event.get("network") or ""),
                "nick": str(event.get("nick") or ""),
                "file": str(event.get("file") or ""),
                "size": int(event.get("size") or 0),
                "ip": str(event.get("ip") or ""),
                "port": int(event.get("port") or 0),
                "ts": int(event.get("ts") or now_ms()),
            }
            self.dcc_offers = [
                o for o in self.dcc_offers
                if not (
                    o["network"].lower() == offer["network"].lower()
                    and o["nick"].lower() == offer["nick"].lower()
                    and o["file"] == offer["file"]
                )
            ]
            self.dcc_offers.insert(0, offer)
            self.dcc_offers = self.dcc_offers[:20]
            await self.broadcast({"type": "dcc_offer", "offer": offer, "offers": self.dcc_offers})
            return

        if etype == "dcc_status":
            net = str(event.get("network") or "")
            nick = str(event.get("nick") or "")
            fname = str(event.get("file") or "")
            st = str(event.get("status") or "")
            if st in ("started", "done", "closed"):
                self.dcc_offers = [
                    o for o in self.dcc_offers
                    if not (
                        o["network"].lower() == net.lower()
                        and o["nick"].lower() == nick.lower()
                        and o["file"] == fname
                    )
                ]
            await self.broadcast(
                {
                    "type": "dcc_status",
                    "status": st,
                    "network": net,
                    "nick": nick,
                    "file": fname,
                    "size": int(event.get("size") or 0),
                    "transfd": int(event.get("transfd") or 0),
                    "offers": self.dcc_offers,
                }
            )
            return

        if etype in ("names", "channel_info", "mode_list", "whois", "ctcp_reply", "otr_info"):
            await self.broadcast(event)
            return

        if etype == "message":
            net = str(event.get("network") or "")
            tgt = str(event.get("target") or "")
            actively_viewed = self._is_target_actively_viewed(net, tgt)
            cfg = self.store.get_notify_settings()
            is_otr = bool(event.get("is_otr"))
            no_log = self.store.is_channel_no_log(net, tgt)
            if (is_otr and cfg.get("otr_no_log", True)) or no_log:
                ephemeral = {
                    "id": -now_ms(),
                    "network": net,
                    "target": tgt,
                    "nick": str(event.get("nick") or ""),
                    "text": str(event.get("text") or ""),
                    "kind": str(event.get("kind") or "msg"),
                    "is_pm": bool(event.get("is_pm")),
                    "is_highlight": bool(event.get("is_highlight")),
                    "is_otr": is_otr,
                    "ts": int(event.get("ts") or now_ms()),
                }
                await self.broadcast({"type": "message", "message": ephemeral})
                if self._should_notify(ephemeral, actively_viewed):
                    asyncio.create_task(self._send_ntfy(ephemeral))
                return

            saved = self.store.add_message(event, increment_unread=not actively_viewed)
            await self.broadcast({"type": "message", "message": saved})
            await self.broadcast_channels()
            if self._should_notify(saved, actively_viewed):
                asyncio.create_task(self._send_ntfy(saved))

    async def _handle_irssi_client(
        self,
        reader: asyncio.StreamReader,
        writer: asyncio.StreamWriter,
    ) -> None:
        log.info("irssi connected via Unix socket")
        if self.irssi_writer and not self.irssi_writer.is_closing():
            self.irssi_writer.close()
        self.irssi_writer = writer
        await self.broadcast({"type": "irssi_status", "irssi_connected": True})

        try:
            while True:
                line = await reader.readline()
                if not line:
                    break
                try:
                    event = json.loads(line.decode("utf-8", errors="replace"))
                    if isinstance(event, dict):
                        await self._handle_irssi_event(event)
                except json.JSONDecodeError as exc:
                    log.warning("Invalid JSON from irssi: %s", exc)
        except Exception as exc:
            log.warning("irssi socket error: %s", exc)
        finally:
            log.info("irssi disconnected")
            if self.irssi_writer is writer:
                self.irssi_writer = None
            writer.close()
            await self.broadcast({"type": "irssi_status", "irssi_connected": False})


store = MessageStore(DB_PATH)
hub = BridgeHub(store)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    if not AUTH_TOKEN:
        log.warning("IRSSI_BRIDGE_TOKEN is empty! All authenticated endpoints will reject requests.")
    await hub.start()
    yield
    await hub.stop()


app = FastAPI(title="IrssiDroid Bridge API", version="1.2.0", lifespan=lifespan)


class SendMsgBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    text: str = Field(..., min_length=1)


class ReadBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    last_read_id: int | None = None


class JoinBody(BaseModel):
    network: str = ""
    channel: str = Field(..., min_length=1)


class QueryBody(BaseModel):
    network: str = ""
    nick: str = Field(..., min_length=1)


class CloseBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)


class PinBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    pinned: bool


class IgnoreBody(BaseModel):
    nick: str = Field(..., min_length=1)
    mask: str | None = None


class ModeBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    mode: str = Field(..., min_length=1)


class TopicBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    topic: str = ""


class KickBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    nick: str = Field(..., min_length=1)
    reason: str = ""


class BanBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    mask: str = Field(..., min_length=1)
    kick_nick: str = ""
    reason: str = ""


class WhoisBody(BaseModel):
    network: str = ""
    nick: str = Field(..., min_length=1)


class ChannelNotifyBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    notify_mode: str = Field(..., pattern="^(default|all|mentions|mute)$")


@app.get("/api/health")
async def health() -> dict[str, Any]:
    return {"status": "ok", "irssi_connected": hub.irssi_connected}


@app.get("/api/apk")
async def download_apk(
    token: str | None = Query(None),
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
):
    candidate = token or (credentials.credentials if credentials else None)
    if not check_token(candidate):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or missing token")
    apk_path = Path(os.getenv("IRSSI_APK_PATH", "/opt/irssi-bridge/IrssiDroid.apk"))
    if not apk_path.is_file():
        raise HTTPException(status_code=404, detail="APK not found")
    return FileResponse(
        path=str(apk_path),
        media_type="application/vnd.android.package-archive",
        filename="IrssiDroid.apk",
    )


@app.get("/api/channels", dependencies=[Depends(require_auth)])
async def get_channels() -> dict[str, Any]:
    return {
        "irssi_connected": hub.irssi_connected,
        "servers": hub.servers,
        "channels": hub.get_channels_with_status(),
    }


@app.get("/api/messages", dependencies=[Depends(require_auth)])
async def get_messages(
    network: str = Query(""),
    target: str = Query(..., min_length=1),
    before_id: int | None = Query(None),
    after_id: int | None = Query(None),
    limit: int = Query(100, ge=1, le=300),
) -> dict[str, Any]:
    return {
        "network": network,
        "target": target,
        "messages": store.get_messages(network, target, before_id=before_id, after_id=after_id, limit=limit),
    }


@app.post("/api/read", dependencies=[Depends(require_auth)])
async def mark_read(body: ReadBody) -> dict[str, Any]:
    store.mark_read(body.network, body.target, body.last_read_id)
    await hub.broadcast_channels()
    return {"ok": True}


@app.post("/api/send", dependencies=[Depends(require_auth)])
async def send_message(body: SendMsgBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi(
        {"cmd": "send_msg", "network": body.network, "target": body.target, "text": body.text}
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/join", dependencies=[Depends(require_auth)])
async def join_channel(body: JoinBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "join", "network": body.network, "channel": body.channel})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/part", dependencies=[Depends(require_auth)])
async def part_channel(body: JoinBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "part", "network": body.network, "channel": body.channel})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/query", dependencies=[Depends(require_auth)])
async def open_query(body: QueryBody) -> dict[str, Any]:
    store.upsert_channel(body.network, body.nick, is_pm=True)
    ok = await hub.send_to_irssi({"cmd": "query", "network": body.network, "nick": body.nick})
    await hub.broadcast_channels()
    return {"ok": ok}


@app.post("/api/close", dependencies=[Depends(require_auth)])
async def close_window(body: CloseBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "close_window", "network": body.network, "target": body.target})
    store.conn.execute(
        "DELETE FROM channels WHERE LOWER(network) = LOWER(?) AND LOWER(target) = LOWER(?)",
        (body.network, body.target),
    )
    store.conn.commit()
    await hub.broadcast_channels()
    return {"ok": ok}


@app.post("/api/channels/pin", dependencies=[Depends(require_auth)])
async def pin_channel(body: PinBody) -> dict[str, Any]:
    store.set_channel_pinned(body.network, body.target, body.pinned)
    await hub.broadcast_channels()
    return {"ok": True, "pinned": body.pinned}


@app.post("/api/channels/clear", dependencies=[Depends(require_auth)])
async def clear_channel_history(body: CloseBody) -> dict[str, Any]:
    deleted = store.clear_messages(body.network, body.target)
    await hub.broadcast_channels()
    await hub.broadcast({"type": "history_cleared", "network": body.network, "target": body.target})
    return {"ok": True, "deleted": deleted}


@app.post("/api/ignore", dependencies=[Depends(require_auth)])
async def ignore_user(body: IgnoreBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "ignore", "nick": body.nick, "mask": body.mask})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/unignore", dependencies=[Depends(require_auth)])
async def unignore_user(body: IgnoreBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "unignore", "nick": body.nick})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/mode", dependencies=[Depends(require_auth)])
async def set_mode(body: ModeBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "set_mode", "network": body.network, "target": body.target, "mode": body.mode})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/topic", dependencies=[Depends(require_auth)])
async def set_topic(body: TopicBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "set_topic", "network": body.network, "target": body.target, "topic": body.topic})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/kick", dependencies=[Depends(require_auth)])
async def kick_user(body: KickBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi(
        {"cmd": "kick", "network": body.network, "target": body.target, "nick": body.nick, "reason": body.reason}
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/ban", dependencies=[Depends(require_auth)])
async def ban_user(body: BanBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi(
        {
            "cmd": "ban",
            "network": body.network,
            "target": body.target,
            "mask": body.mask,
            "kick_nick": body.kick_nick,
            "reason": body.reason,
        }
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/whois", dependencies=[Depends(require_auth)])
async def request_whois(body: WhoisBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "whois", "network": body.network, "nick": body.nick})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.get("/api/channel_info", dependencies=[Depends(require_auth)])
async def get_channel_info(
    network: str = Query(""),
    target: str = Query(..., min_length=1),
) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "get_channel_info", "network": network, "target": target})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.post("/api/dcc/send", dependencies=[Depends(require_auth)])
async def dcc_send_file(
    network: str = Form(""),
    nick: str = Form(...),
    file: UploadFile = File(...),
) -> dict[str, Any]:
    DCC_DIR.mkdir(parents=True, exist_ok=True)
    safe_name = sanitize_filename(file.filename or "plik")
    dest = DCC_DIR / f"{int(time.time())}_{safe_name}"

    total = 0
    try:
        with dest.open("wb") as out:
            while True:
                chunk = await file.read(1024 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > MAX_DCC_BYTES:
                    out.close()
                    dest.unlink(missing_ok=True)
                    raise HTTPException(status_code=413, detail="Plik przekracza limit 50 MB")
                out.write(chunk)
    except HTTPException:
        raise
    except Exception as exc:
        dest.unlink(missing_ok=True)
        raise HTTPException(status_code=500, detail=f"Błąd zapisu pliku: {exc}")

    ok = await hub.send_to_irssi(
        {"cmd": "dcc_send", "network": network, "nick": nick.strip(), "path": str(dest)}
    )
    if not ok:
        dest.unlink(missing_ok=True)
        raise HTTPException(status_code=503, detail="irssi is not connected")

    return {"ok": True, "filename": safe_name, "size": total}


def _list_dcc_received() -> list[dict[str, Any]]:
    DCC_IN_DIR.mkdir(parents=True, exist_ok=True)
    items: list[dict[str, Any]] = []
    for p in sorted(DCC_IN_DIR.iterdir(), key=lambda x: x.stat().st_mtime if x.exists() else 0, reverse=True):
        if p.is_file():
            st = p.stat()
            items.append({"name": p.name, "size": st.st_size, "mtime": int(st.st_mtime * 1000)})
    return items


class DccOfferAction(BaseModel):
    network: str = ""
    nick: str
    file: str = ""


@app.get("/api/dcc/files", dependencies=[Depends(require_auth)])
async def dcc_list_files() -> dict[str, Any]:
    return {"offers": hub.dcc_offers, "files": _list_dcc_received()}


@app.post("/api/dcc/accept", dependencies=[Depends(require_auth)])
async def dcc_accept(body: DccOfferAction) -> dict[str, Any]:
    DCC_IN_DIR.mkdir(parents=True, exist_ok=True)
    ok = await hub.send_to_irssi(
        {
            "cmd": "dcc_accept",
            "network": body.network,
            "nick": body.nick.strip(),
            "file": body.file,
            "dest_dir": str(DCC_IN_DIR),
        }
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    hub.dcc_offers = [
        o for o in hub.dcc_offers
        if not (
            o["network"].lower() == body.network.lower()
            and o["nick"].lower() == body.nick.strip().lower()
            and o["file"] == body.file
        )
    ]
    await hub.broadcast({"type": "dcc_status", "status": "accepting", "network": body.network, "nick": body.nick, "file": body.file, "offers": hub.dcc_offers})
    return {"ok": True, "offers": hub.dcc_offers}


@app.post("/api/dcc/reject", dependencies=[Depends(require_auth)])
async def dcc_reject(body: DccOfferAction) -> dict[str, Any]:
    await hub.send_to_irssi(
        {"cmd": "dcc_reject", "network": body.network, "nick": body.nick.strip(), "file": body.file}
    )
    hub.dcc_offers = [
        o for o in hub.dcc_offers
        if not (
            o["network"].lower() == body.network.lower()
            and o["nick"].lower() == body.nick.strip().lower()
            and o["file"] == body.file
        )
    ]
    await hub.broadcast({"type": "dcc_status", "status": "rejected", "network": body.network, "nick": body.nick, "file": body.file, "offers": hub.dcc_offers})
    return {"ok": True, "offers": hub.dcc_offers}


@app.get("/api/dcc/download")
async def dcc_download_file(
    file: str = Query(...),
    token: str | None = Query(None),
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
) -> FileResponse:
    candidate = token or (credentials.credentials if credentials else None)
    if not check_token(candidate):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or missing token")
    base = DCC_IN_DIR.resolve()
    target = (base / Path(file).name).resolve()
    if base not in target.parents or not target.is_file():
        raise HTTPException(status_code=404, detail="Plik nie istnieje")
    return FileResponse(path=target, filename=target.name, media_type="application/octet-stream")


@app.delete("/api/dcc/file", dependencies=[Depends(require_auth)])
async def dcc_delete_file(file: str = Query(...)) -> dict[str, Any]:
    base = DCC_IN_DIR.resolve()
    target = (base / Path(file).name).resolve()
    if base not in target.parents or not target.is_file():
        raise HTTPException(status_code=404, detail="Plik nie istnieje")
    target.unlink(missing_ok=True)
    return {"ok": True, "files": _list_dcc_received()}


# --- Safe image preview proxy (direct images + og:image/twitter:image HTML wrappers like ibb.co) ---
_OG_IMAGE_PATTERNS = [
    re.compile(r'<meta[^>]+(?:property|name)=["\']og:image(?::secure_url)?["\'][^>]+content=["\']([^"\']+)["\']', re.I),
    re.compile(r'<meta[^>]+content=["\']([^"\']+)["\'][^>]+(?:property|name)=["\']og:image(?::secure_url)?["\']', re.I),
    re.compile(r'<meta[^>]+(?:property|name)=["\']twitter:image(?::src)?["\'][^>]+content=["\']([^"\']+)["\']', re.I),
    re.compile(r'<meta[^>]+content=["\']([^"\']+)["\'][^>]+(?:property|name)=["\']twitter:image(?::src)?["\']', re.I),
    re.compile(r'<link[^>]+rel=["\']image_src["\'][^>]+href=["\']([^"\']+)["\']', re.I),
]


def _is_safe_public_url(url: str) -> bool:
    try:
        parsed = urlparse(url)
    except Exception:
        return False
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return False
    host = parsed.hostname
    if host.lower() in ("localhost", "ip6-localhost"):
        return False
    try:
        infos = socket.getaddrinfo(host, None)
    except Exception:
        return False
    if not infos:
        return False
    for info in infos:
        ip_str = info[4][0]
        try:
            ip_obj = ipaddress.ip_address(ip_str)
        except ValueError:
            return False
        if (
            ip_obj.is_private
            or ip_obj.is_loopback
            or ip_obj.is_link_local
            or ip_obj.is_multicast
            or ip_obj.is_reserved
            or ip_obj.is_unspecified
        ):
            return False
    return True


def _extract_og_image(html_text: str, base_url: str) -> str | None:
    for pat in _OG_IMAGE_PATTERNS:
        m = pat.search(html_text)
        if m:
            raw = html_lib.unescape(m.group(1).strip())
            if raw:
                return urljoin(base_url, raw)
    return None


async def _safe_fetch_preview(url: str) -> tuple[bytes, str] | None:
    headers = {
        "User-Agent": "Mozilla/5.0 (compatible; IrssiDroidPreview/1.0)",
        "Accept": "image/avif,image/webp,image/png,image/jpeg,image/gif,text/html;q=0.9,*/*;q=0.5",
    }
    async with httpx.AsyncClient(timeout=6.0, follow_redirects=False, headers=headers) as client:
        cur = url
        for _ in range(4):
            if not _is_safe_public_url(cur):
                return None
            async with client.stream("GET", cur) as resp:
                if resp.status_code in (301, 302, 303, 307, 308):
                    loc = resp.headers.get("location")
                    if not loc:
                        return None
                    cur = urljoin(cur, loc)
                    continue
                if resp.status_code != 200:
                    return None
                ctype = (resp.headers.get("content-type") or "").split(";")[0].strip().lower()
                if ctype.startswith("image/"):
                    buf = bytearray()
                    async for chunk in resp.aiter_bytes(65536):
                        buf.extend(chunk)
                        if len(buf) > MAX_PREVIEW_BYTES:
                            return None
                    return (bytes(buf), ctype) if buf else None
                if ctype in ("text/html", "application/xhtml+xml"):
                    buf = bytearray()
                    async for chunk in resp.aiter_bytes(32768):
                        buf.extend(chunk)
                        if len(buf) >= 131072:
                            break
                    text = buf.decode("utf-8", errors="ignore")
                    img_url = _extract_og_image(text, cur)
                    if not img_url or img_url == cur:
                        return None
                    cur = img_url
                    continue
                return None
    return None


@app.get("/api/preview")
async def get_image_preview(
    url: str = Query(...),
    token: str | None = Query(None),
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
) -> Response:
    candidate = token or (credentials.credentials if credentials else None)
    if not check_token(candidate):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or missing token")
    clean_url = url.strip()
    if not clean_url.startswith(("http://", "https://")) or len(clean_url) > 2048:
        raise HTTPException(status_code=400, detail="Invalid URL")

    PREVIEW_CACHE_DIR.mkdir(parents=True, exist_ok=True)
    digest = hashlib.sha256(clean_url.encode("utf-8")).hexdigest()
    meta_path = PREVIEW_CACHE_DIR / f"{digest}.json"
    data_path = PREVIEW_CACHE_DIR / f"{digest}.bin"
    now = time.time()

    if meta_path.is_file():
        try:
            meta = json.loads(meta_path.read_text(encoding="utf-8"))
            age = now - float(meta.get("ts") or 0)
            if meta.get("ok") and age < PREVIEW_TTL_OK and data_path.is_file():
                return Response(
                    content=data_path.read_bytes(),
                    media_type=str(meta.get("content_type") or "image/jpeg"),
                    headers={"Cache-Control": "public, max-age=86400"},
                )
            if not meta.get("ok") and age < PREVIEW_TTL_NEG:
                raise HTTPException(status_code=404, detail="No preview")
        except HTTPException:
            raise
        except Exception:
            pass

    result = await _safe_fetch_preview(clean_url)
    if result is None:
        try:
            meta_path.write_text(json.dumps({"ok": False, "ts": now}), encoding="utf-8")
        except Exception:
            pass
        raise HTTPException(status_code=404, detail="No preview")

    img_bytes, ctype = result
    try:
        data_path.write_bytes(img_bytes)
        meta_path.write_text(
            json.dumps({"ok": True, "ts": now, "content_type": ctype, "size": len(img_bytes)}),
            encoding="utf-8",
        )
    except Exception:
        pass
    return Response(
        content=img_bytes,
        media_type=ctype,
        headers={"Cache-Control": "public, max-age=86400"},
    )


def read_autoop_entries() -> list[dict[str, Any]]:
    entries: list[dict[str, Any]] = []
    if not AUTOOP_FILE.is_file():
        return entries
    for idx, raw in enumerate(AUTOOP_FILE.read_text(encoding="utf-8", errors="replace").splitlines()):
        line = raw.strip()
        if not line:
            continue
        parts = line.split("\t")
        mask = parts[0].strip() if len(parts) > 0 else ""
        channels = parts[1].strip() if len(parts) > 1 else ""
        dynamic = (parts[2].strip() == "1") if len(parts) > 2 else False
        entries.append({"index": idx, "mask": mask, "channels": channels, "dynamic": dynamic})
    return entries


def write_autoop_entries(entries: list[dict[str, Any]]) -> None:
    if AUTOOP_FILE.is_file():
        shutil.copy2(AUTOOP_FILE, str(AUTOOP_FILE) + ".bak")
    lines = [
        f"{e['mask'].strip()}\t{e['channels'].strip()}\t{'1' if e.get('dynamic') else '0'}"
        for e in entries
        if e.get("mask", "").strip() and e.get("channels", "").strip()
    ]
    AUTOOP_FILE.write_text("\n".join(lines) + ("\n" if lines else ""), encoding="utf-8")


def extract_script_meta(path: Path) -> dict[str, Any]:
    description = ""
    version = ""
    commands: list[str] = []
    try:
        src = path.read_text(encoding="utf-8", errors="replace")
        m_ver = re.search(r'\$VERSION\s*=\s*["\']([^"\']+)["\']', src)
        if m_ver:
            version = m_ver.group(1).strip()
        m_desc = re.search(r'description\s*=>\s*["\']([^"\']+)["\']', src)
        if m_desc:
            description = m_desc.group(1).strip()
        for m_cmd in re.finditer(r'command_bind\s*\(\s*["\']([^"\']+)["\']', src):
            cmd = m_cmd.group(1).strip().lstrip("/")
            if cmd and f"/{cmd}" not in commands:
                commands.append(f"/{cmd}")
        commands.sort()
    except Exception:
        pass
    return {"description": description, "version": version, "commands": commands}


def build_scripts_list(loaded_set: set[str]) -> list[dict[str, Any]]:
    found: dict[str, dict[str, Any]] = {}
    if SCRIPTS_DIR.is_dir():
        for p in sorted(SCRIPTS_DIR.glob("*.pl")):
            mod = p.stem.lower()
            meta = extract_script_meta(p)
            found[p.name] = {
                "name": p.name,
                "autorun": False,
                "loaded": mod in loaded_set,
                "protected": p.name == "irssi_bridge.pl",
                **meta,
            }
        autorun = SCRIPTS_DIR / "autorun"
        if autorun.is_dir():
            for p in sorted(autorun.glob("*.pl")):
                mod = p.stem.lower()
                if p.name in found:
                    found[p.name]["autorun"] = True
                else:
                    meta = extract_script_meta(p.resolve() if p.is_symlink() else p)
                    found[p.name] = {
                        "name": p.name,
                        "autorun": True,
                        "loaded": mod in loaded_set,
                        "protected": p.name == "irssi_bridge.pl",
                        **meta,
                    }
    return sorted(found.values(), key=lambda x: x["name"].lower())


class AutoopEntryBody(BaseModel):
    mask: str = Field(..., min_length=1)
    channels: str = Field(..., min_length=1)
    dynamic: bool = False


class ScriptActionBody(BaseModel):
    name: str = Field(..., min_length=1)
    action: str = Field(..., pattern="^(load|reload|unload)$")


class CtcpBody(BaseModel):
    network: str = ""
    nick: str = Field(..., min_length=1)
    command: str = Field(..., min_length=1)
    text: str = ""


class OtrBody(BaseModel):
    network: str = ""
    nick: str = Field(..., min_length=1)
    action: str = Field(..., pattern="^(start|finish|auth|trust|distrust|contexts)$")
    secret: str = ""


class NotifySettingsBody(BaseModel):
    enabled: bool | None = None
    notify_pm: bool | None = None
    notify_highlight: bool | None = None
    notify_all: bool | None = None
    notify_when_shell_active: bool | None = None
    otr_no_log: bool | None = None
    keywords: str | None = None
    topic: str | None = None


@app.get("/api/autoop", dependencies=[Depends(require_auth)])
async def get_autoop() -> dict[str, Any]:
    return {"entries": read_autoop_entries()}


@app.post("/api/autoop", dependencies=[Depends(require_auth)])
async def add_autoop(body: AutoopEntryBody) -> dict[str, Any]:
    entries = read_autoop_entries()
    entries.append({"mask": body.mask, "channels": body.channels, "dynamic": body.dynamic})
    write_autoop_entries(entries)
    await hub.send_to_irssi({"cmd": "reload_autoop"})
    return {"ok": True, "entries": read_autoop_entries()}


@app.put("/api/autoop/{index}", dependencies=[Depends(require_auth)])
async def update_autoop(index: int, body: AutoopEntryBody) -> dict[str, Any]:
    entries = read_autoop_entries()
    if index < 0 or index >= len(entries):
        raise HTTPException(status_code=404, detail="Entry not found")
    entries[index] = {"mask": body.mask, "channels": body.channels, "dynamic": body.dynamic}
    write_autoop_entries(entries)
    await hub.send_to_irssi({"cmd": "reload_autoop"})
    return {"ok": True, "entries": read_autoop_entries()}


@app.delete("/api/autoop/{index}", dependencies=[Depends(require_auth)])
async def delete_autoop(index: int) -> dict[str, Any]:
    entries = read_autoop_entries()
    if index < 0 or index >= len(entries):
        raise HTTPException(status_code=404, detail="Entry not found")
    entries.pop(index)
    write_autoop_entries(entries)
    await hub.send_to_irssi({"cmd": "reload_autoop"})
    return {"ok": True, "entries": read_autoop_entries()}


@app.get("/api/scripts", dependencies=[Depends(require_auth)])
async def get_scripts() -> dict[str, Any]:
    await hub.send_to_irssi({"cmd": "list_scripts"})
    await asyncio.sleep(0.25)
    return {"scripts": build_scripts_list(hub.loaded_scripts)}


def check_perl_module(module: str) -> bool:
    mod = module.strip()
    if not mod or not re.match(r"^[A-Za-z0-9_:]+$", mod):
        return True
    if mod in _perl_module_cache:
        return _perl_module_cache[mod]
    try:
        res = subprocess.run(
            ["perl", f"-M{mod}", "-e", "1"],
            capture_output=True,
            timeout=2.0,
        )
        ok = res.returncode == 0
    except Exception:
        ok = False
    _perl_module_cache[mod] = ok
    return ok


async def load_scripts_catalog() -> list[dict[str, Any]]:
    now = time.time()
    if CATALOG_CACHE_FILE.is_file() and (now - CATALOG_CACHE_FILE.stat().st_mtime) < 86400:
        try:
            data = json.loads(CATALOG_CACHE_FILE.read_text(encoding="utf-8"))
            if isinstance(data, list) and data:
                return data
        except Exception:
            pass

    async with httpx.AsyncClient(timeout=20.0, follow_redirects=True) as client:
        resp = await client.get(CATALOG_URL)
        resp.raise_for_status()
        parsed = yaml.safe_load(resp.text)

    items: list[dict[str, Any]] = []
    if isinstance(parsed, list):
        for entry in parsed:
            if not isinstance(entry, dict):
                continue
            fname = str(entry.get("filename") or "").strip()
            if not fname or not SAFE_SCRIPT_RE.match(fname):
                continue
            mods_raw = entry.get("modules")
            if isinstance(mods_raw, list):
                modules = [str(m).strip() for m in mods_raw if str(m).strip()]
            elif isinstance(mods_raw, str):
                modules = [m.strip() for m in mods_raw.split() if m.strip()]
            else:
                modules = []
            items.append(
                {
                    "filename": fname,
                    "name": str(entry.get("name") or fname).strip(),
                    "description": str(entry.get("description") or "").strip(),
                    "authors": str(entry.get("authors") or "").strip(),
                    "version": str(entry.get("version") or "").strip(),
                    "modules": modules,
                }
            )
    items.sort(key=lambda x: x["filename"].lower())
    CATALOG_CACHE_FILE.parent.mkdir(parents=True, exist_ok=True)
    CATALOG_CACHE_FILE.write_text(json.dumps(items, ensure_ascii=False), encoding="utf-8")
    return items


def installed_script_names() -> set[str]:
    names: set[str] = set()
    if SCRIPTS_DIR.is_dir():
        for p in SCRIPTS_DIR.glob("*.pl"):
            names.add(p.name)
        autorun = SCRIPTS_DIR / "autorun"
        if autorun.is_dir():
            for p in autorun.glob("*.pl"):
                names.add(p.name)
    return names


class ScriptInstallBody(BaseModel):
    name: str = Field(..., min_length=1)


class ScriptAutorunBody(BaseModel):
    name: str = Field(..., min_length=1)
    enabled: bool


@app.get("/api/scripts/catalog", dependencies=[Depends(require_auth)])
async def get_scripts_catalog(
    q: str = Query(""),
    limit: int = Query(60, ge=1, le=200),
) -> dict[str, Any]:
    catalog = await load_scripts_catalog()
    installed = installed_script_names()
    query = q.strip().lower()
    if query:
        filtered = [
            item
            for item in catalog
            if query in item["filename"].lower()
            or query in item["name"].lower()
            or query in item["description"].lower()
            or query in item["authors"].lower()
        ]
    else:
        filtered = catalog

    result: list[dict[str, Any]] = []
    for item in filtered[:limit]:
        missing = [m for m in item["modules"] if not check_perl_module(m)]
        result.append(
            {
                **item,
                "installed": item["filename"] in installed,
                "missing_modules": missing,
            }
        )
    return {"total": len(filtered), "scripts": result}


@app.post("/api/scripts/install", dependencies=[Depends(require_auth)])
async def install_script(body: ScriptInstallBody) -> dict[str, Any]:
    fname = body.name.strip()
    if not SAFE_SCRIPT_RE.match(fname):
        raise HTTPException(status_code=400, detail="Nieprawidłowa nazwa skryptu")

    catalog = await load_scripts_catalog()
    entry = next((c for c in catalog if c["filename"] == fname), None)
    if not entry:
        raise HTTPException(status_code=404, detail="Skrypt nie znajduje się w oficjalnym katalogu scripts.irssi.org")

    missing = [m for m in entry["modules"] if not check_perl_module(m)]
    if missing:
        raise HTTPException(
            status_code=422,
            detail=f"Brakujące moduły Perl: {', '.join(missing)}",
        )

    async with httpx.AsyncClient(timeout=20.0, follow_redirects=True) as client:
        resp = await client.get(RAW_SCRIPT_BASE + fname)
        if resp.status_code != 200:
            raise HTTPException(status_code=502, detail=f"Błąd pobierania skryptu (HTTP {resp.status_code})")
        content = resp.content

    SCRIPTS_DIR.mkdir(parents=True, exist_ok=True)
    dest = SCRIPTS_DIR / fname
    dest.write_bytes(content)

    # Refresh installed list WITHOUT auto-loading or adding to autorun
    await hub.send_to_irssi({"cmd": "list_scripts"})
    await asyncio.sleep(0.2)
    return {
        "ok": True,
        "name": fname,
        "installed": True,
        "scripts": build_scripts_list(hub.loaded_scripts),
    }


@app.post("/api/scripts/autorun", dependencies=[Depends(require_auth)])
async def set_script_autorun(body: ScriptAutorunBody) -> dict[str, Any]:
    fname = body.name.strip()
    if not SAFE_SCRIPT_RE.match(fname):
        raise HTTPException(status_code=400, detail="Nieprawidłowa nazwa skryptu")

    src = SCRIPTS_DIR / fname
    autorun_dir = SCRIPTS_DIR / "autorun"
    link = autorun_dir / fname
    autorun_dir.mkdir(parents=True, exist_ok=True)

    if body.enabled:
        if not src.exists() and not link.exists():
            raise HTTPException(status_code=404, detail="Plik skryptu nie istnieje")
        if link.is_symlink() or link.exists():
            if link.is_symlink():
                link.unlink()
        if src.exists():
            link.symlink_to(Path("..") / fname)
    else:
        if fname == "irssi_bridge.pl":
            raise HTTPException(status_code=400, detail="Nie można wyłączyć autorun dla irssi_bridge.pl")
        if link.is_symlink() or link.exists():
            link.unlink()

    return {"ok": True, "scripts": build_scripts_list(hub.loaded_scripts)}


@app.delete("/api/scripts/{name}", dependencies=[Depends(require_auth)])
async def delete_script(name: str) -> dict[str, Any]:
    fname = name.strip()
    if not SAFE_SCRIPT_RE.match(fname):
        raise HTTPException(status_code=400, detail="Nieprawidłowa nazwa skryptu")
    if fname == "irssi_bridge.pl":
        raise HTTPException(status_code=400, detail="Nie można usunąć irssi_bridge.pl")

    await hub.send_to_irssi({"cmd": "script_action", "name": fname, "action": "unload"})
    await asyncio.sleep(0.25)

    for p in (SCRIPTS_DIR / "autorun" / fname, SCRIPTS_DIR / fname):
        if p.is_symlink() or p.exists():
            p.unlink()

    await hub.send_to_irssi({"cmd": "list_scripts"})
    await asyncio.sleep(0.2)
    return {"ok": True, "scripts": build_scripts_list(hub.loaded_scripts)}


@app.post("/api/scripts/action", dependencies=[Depends(require_auth)])
async def script_action(body: ScriptActionBody) -> dict[str, Any]:
    if body.action == "unload" and body.name == "irssi_bridge.pl":
        raise HTTPException(status_code=400, detail="Nie można wyładować irssi_bridge.pl")
    ok = await hub.send_to_irssi({"cmd": "script_action", "name": body.name, "action": body.action})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    await asyncio.sleep(0.45)
    return {"ok": True, "scripts": build_scripts_list(hub.loaded_scripts)}


@app.post("/api/ctcp", dependencies=[Depends(require_auth)])
async def send_ctcp(body: CtcpBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi(
        {
            "cmd": "ctcp",
            "network": body.network,
            "nick": body.nick,
            "command": body.command,
            "text": body.text,
        }
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


def _resolve_log_path(network: str, target: str) -> Path | None:
    if not network or not target:
        return None
    if not IRCLOGS_DIR.is_dir():
        return None
    direct = IRCLOGS_DIR / network / f"{target}.log"
    if direct.is_file():
        return direct
    for p in IRCLOGS_DIR.glob("*/*.log"):
        if p.parent.name.lower() == network.lower() and p.stem.lower() == target.lower():
            return p
    return direct


def _safe_rel_log(rel: str) -> Path | None:
    if not rel or ".." in rel or rel.startswith("/"):
        return None
    full = (IRCLOGS_DIR / rel).resolve()
    base = IRCLOGS_DIR.resolve()
    if not str(full).startswith(str(base) + os.sep):
        return None
    return full


class LogToggleBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)
    enabled: bool


class LogTargetBody(BaseModel):
    network: str = ""
    target: str = Field(..., min_length=1)


@app.get("/api/logs", dependencies=[Depends(require_auth)])
async def list_logs() -> dict[str, Any]:
    active: list[dict[str, Any]] = []
    archives: list[dict[str, Any]] = []
    total_bytes = 0

    if IRCLOGS_DIR.is_dir():
        for p in sorted(IRCLOGS_DIR.glob("*/*.log")):
            if p.parent.name == "archive":
                continue
            st = p.stat()
            total_bytes += st.st_size
            net = p.parent.name
            tgt = p.stem
            rel = str(p.relative_to(IRCLOGS_DIR)).replace("\\", "/")
            active.append(
                {
                    "network": net,
                    "target": tgt,
                    "rel_path": rel,
                    "size_bytes": st.st_size,
                    "modified_ts": int(st.st_mtime * 1000),
                    "enabled": not store.is_channel_no_log(net, tgt),
                }
            )

    if ARCHIVE_DIR.is_dir():
        for p in sorted(ARCHIVE_DIR.glob("*.log.gz"), reverse=True):
            st = p.stat()
            total_bytes += st.st_size
            rel = str(p.relative_to(IRCLOGS_DIR)).replace("\\", "/")
            archives.append(
                {
                    "name": p.name,
                    "rel_path": rel,
                    "size_bytes": st.st_size,
                    "modified_ts": int(st.st_mtime * 1000),
                }
            )

    return {"total_bytes": total_bytes, "active": active, "archives": archives}


@app.post("/api/logs/toggle", dependencies=[Depends(require_auth)])
async def toggle_log(body: LogToggleBody) -> dict[str, Any]:
    store.set_channel_no_log(body.network, body.target, not body.enabled)
    # Also toggle irssi autolog file handle if currently open
    cmd_text = f"/log open -targets {body.target} ~/irclogs/{body.network}/{body.target}.log" if body.enabled else f"/log close {body.target}"
    await hub.send_to_irssi({"cmd": "send_msg", "network": body.network, "target": body.target, "text": cmd_text})
    return {"ok": True, "enabled": body.enabled}


@app.post("/api/logs/archive", dependencies=[Depends(require_auth)])
async def archive_log(body: LogTargetBody) -> dict[str, Any]:
    log_path = _resolve_log_path(body.network, body.target)
    if not log_path or not log_path.is_file() or log_path.stat().st_size == 0:
        raise HTTPException(status_code=404, detail="Plik logu nie istnieje lub jest pusty")

    ARCHIVE_DIR.mkdir(parents=True, exist_ok=True)
    stamp = time.strftime("%Y%m%d_%H%M%S")
    safe_target = sanitize_filename(body.target)
    safe_net = sanitize_filename(body.network)
    dest = ARCHIVE_DIR / f"{safe_net}_{safe_target}_{stamp}.log.gz"

    with log_path.open("rb") as src, gzip.open(dest, "wb") as dst:
        shutil.copyfileobj(src, dst)
    log_path.write_text("", encoding="utf-8")
    return {"ok": True, "archive": dest.name}


@app.delete("/api/logs/file", dependencies=[Depends(require_auth)])
async def delete_log_file(
    network: str = Query(""),
    target: str = Query(..., min_length=1),
    clear_db: bool = Query(False),
) -> dict[str, Any]:
    log_path = _resolve_log_path(network, target)
    if log_path and log_path.is_file():
        log_path.unlink()
    if clear_db:
        store.clear_messages(network, target)
        await hub.broadcast_channels()
    return {"ok": True}


@app.delete("/api/logs/archive", dependencies=[Depends(require_auth)])
async def delete_log_archive(file: str = Query(..., min_length=1)) -> dict[str, Any]:
    path = _safe_rel_log(file)
    if not path or not path.is_file():
        raise HTTPException(status_code=404, detail="Archiwum nie istnieje")
    path.unlink()
    return {"ok": True}


@app.get("/api/logs/download")
async def download_log(
    file: str = Query(..., min_length=1),
    token: str | None = Query(None),
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
):
    candidate = token or (credentials.credentials if credentials else None)
    if not check_token(candidate):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or missing token")
    path = _safe_rel_log(file)
    if not path or not path.is_file():
        raise HTTPException(status_code=404, detail="Plik nie istnieje")
    media = "application/gzip" if path.name.endswith(".gz") else "text/plain; charset=utf-8"
    return FileResponse(path=str(path), media_type=media, filename=path.name)


@app.get("/api/logs/search", dependencies=[Depends(require_auth)])
async def search_logs(
    q: str = Query(..., min_length=2),
    limit: int = Query(50, ge=1, le=200),
) -> dict[str, Any]:
    needle = q.strip().lower()
    hits: list[dict[str, str]] = []
    if IRCLOGS_DIR.is_dir():
        for p in sorted(IRCLOGS_DIR.glob("*/*.log")):
            if p.parent.name == "archive":
                continue
            try:
                for line in p.read_text(encoding="utf-8", errors="replace").splitlines():
                    if needle in line.lower():
                        hits.append({"network": p.parent.name, "target": p.stem, "line": line[:240]})
            except Exception:
                continue
    return {"hits": hits[-limit:][::-1]}


class NickMarkBody(BaseModel):
    network: str = ""
    scope_target: str = "*"
    nick: str = Field(..., min_length=1)
    color_hex: str = ""
    highlight_bg: bool = False
    note: str = ""
    notify_msg: bool = False
    notify_join: bool = False
    notify_part_quit: bool = False
    notify_nick: bool = False


@app.get("/api/marks", dependencies=[Depends(require_auth)])
async def get_marks() -> dict[str, Any]:
    return {"marks": store.get_nick_marks()}


@app.post("/api/marks", dependencies=[Depends(require_auth)])
async def save_mark(body: NickMarkBody) -> dict[str, Any]:
    store.upsert_nick_mark(body.model_dump())
    marks = store.get_nick_marks()
    await hub.broadcast({"type": "marks_update", "marks": marks})
    return {"ok": True, "marks": marks}


@app.delete("/api/marks/all", dependencies=[Depends(require_auth)])
async def remove_all_marks() -> dict[str, Any]:
    store.conn.execute("DELETE FROM nick_marks")
    store.conn.commit()
    await hub.broadcast({"type": "marks_update", "marks": []})
    return {"ok": True, "marks": []}


@app.delete("/api/marks", dependencies=[Depends(require_auth)])
async def remove_mark(
    network: str = Query(""),
    scope_target: str = Query("*"),
    nick: str = Query(..., min_length=1),
) -> dict[str, Any]:
    store.delete_nick_mark(network, scope_target, nick)
    marks = store.get_nick_marks()
    await hub.broadcast({"type": "marks_update", "marks": marks})
    return {"ok": True, "marks": marks}


@app.post("/api/otr", dependencies=[Depends(require_auth)])
async def otr_action(body: OtrBody) -> dict[str, Any]:
    ok = await hub.send_to_irssi(
        {
            "cmd": "otr_action",
            "network": body.network,
            "nick": body.nick,
            "action": body.action,
            "secret": body.secret,
        }
    )
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.get("/api/notifications", dependencies=[Depends(require_auth)])
async def get_notifications() -> dict[str, Any]:
    return store.get_notify_settings()


@app.put("/api/notifications", dependencies=[Depends(require_auth)])
async def update_notifications(body: NotifySettingsBody) -> dict[str, Any]:
    return store.set_notify_settings(body.model_dump(exclude_none=True))


@app.post("/api/notifications/test", dependencies=[Depends(require_auth)])
async def test_notification() -> dict[str, Any]:
    first_chan = next((c for c in store.get_channels() if not c["is_pm"]), None)
    net = first_chan["network"] if first_chan else ""
    tgt = first_chan["target"] if first_chan else "#test"
    ok, detail = await hub._send_ntfy(
        {
            "network": net,
            "nick": "IrssiDroid",
            "target": tgt,
            "text": "Testowe powiadomienie z IrssiDroid! Kliknij, aby otworzyć kanał.",
            "is_pm": False,
        },
        force=True,
    )
    if not ok:
        raise HTTPException(status_code=502, detail=f"Ntfy error: {detail}")
    return {"ok": True}


@app.post("/api/channels/notify", dependencies=[Depends(require_auth)])
async def set_channel_notify(body: ChannelNotifyBody) -> dict[str, Any]:
    store.set_channel_notify_mode(body.network, body.target, body.notify_mode)
    await hub.broadcast_channels()
    return {"ok": True, "notify_mode": body.notify_mode}


@app.get("/api/names", dependencies=[Depends(require_auth)])
async def get_names(
    network: str = Query(""),
    target: str = Query(..., min_length=1),
) -> dict[str, Any]:
    ok = await hub.send_to_irssi({"cmd": "get_names", "network": network, "target": target})
    if not ok:
        raise HTTPException(status_code=503, detail="irssi is not connected")
    return {"ok": True}


@app.websocket("/ws")
async def websocket_endpoint(ws: WebSocket) -> None:
    token = ws.query_params.get("token")
    if not token:
        auth_header = ws.headers.get("authorization", "")
        if auth_header.lower().startswith("bearer "):
            token = auth_header[7:].strip()

    if not check_token(token):
        await ws.close(code=4401, reason="Unauthorized")
        return

    await ws.accept()
    hub.clients[ws] = None
    log.info("WebSocket client connected (%d total)", len(hub.clients))

    await ws.send_text(
        json.dumps(
            {
                "type": "hello",
                "irssi_connected": hub.irssi_connected,
                "servers": hub.servers,
                "channels": hub.get_channels_with_status(),
            },
            ensure_ascii=False,
        )
    )

    try:
        while True:
            raw = await ws.receive_text()
            try:
                msg = json.loads(raw)
            except json.JSONDecodeError:
                continue

            action = msg.get("cmd")
            if action == "ping":
                await ws.send_text(json.dumps({"type": "pong", "ts": now_ms()}))
            elif action == "set_active":
                net = msg.get("network")
                tgt = msg.get("target")
                if tgt:
                    hub.clients[ws] = (str(net or ""), str(tgt))
                    store.mark_read(str(net or ""), str(tgt))
                    await hub.broadcast_channels()
                else:
                    hub.clients[ws] = None
            elif action == "send_msg":
                await hub.send_to_irssi(
                    {
                        "cmd": "send_msg",
                        "network": str(msg.get("network") or ""),
                        "target": str(msg.get("target") or ""),
                        "text": str(msg.get("text") or ""),
                    }
                )
            elif action == "mark_read":
                store.mark_read(
                    str(msg.get("network") or ""),
                    str(msg.get("target") or ""),
                    msg.get("last_read_id"),
                )
                await hub.broadcast_channels()
            elif action == "get_names":
                await hub.send_to_irssi(
                    {
                        "cmd": "get_names",
                        "network": str(msg.get("network") or ""),
                        "target": str(msg.get("target") or ""),
                    }
                )
            elif action == "get_channel_info":
                await hub.send_to_irssi(
                    {
                        "cmd": "get_channel_info",
                        "network": str(msg.get("network") or ""),
                        "target": str(msg.get("target") or ""),
                    }
                )
            elif action == "get_sync":
                await hub.send_to_irssi({"cmd": "get_sync"})
    except WebSocketDisconnect:
        pass
    finally:
        hub.clients.pop(ws, None)
        log.info("WebSocket client disconnected (%d remaining)", len(hub.clients))
