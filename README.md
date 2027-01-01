# IrssiDroid

**English** | [Polski](README.pl.md)

A native **Android** client (Kotlin + Jetpack Compose + Material 3) connected **live to your existing `irssi` session running inside `tmux`** — zero disconnects, zero duplicate IRC connections, full SQLite message history, and optional self-hosted push notifications.

When you close the app, your `irssi` session keeps running in `tmux`. Switch back to your phone anytime **or** run `tmux a` over SSH and see the exact same state.

---

## Architecture

```mermaid
flowchart LR
    IRC["IRC Networks"] <--> IRSSI["irssi (in tmux)"]
    IRSSI <-->|"Unix socket (NDJSON)"| BRIDGE["irssi_bridge.pl (Perl)"]
    BRIDGE <--> API["FastAPI + SQLite + WebSocket"]
    API <-->|"HTTPS / WSS (Bearer token)"| APP["IrssiDroid (Android)"]
    API -.->|"Optional (JSON POST)"| NTFY["Ntfy Server"]
    NTFY -.->|"Push + Deep Link"| PHONE["Ntfy App"]
```

- **`irssi/irssi_bridge.pl`** — lightweight Perl script loaded inside your running `irssi` (reconnects automatically to the backend over a local Unix socket).
- **`backend/app.py`** — FastAPI + WebSocket + SQLite (WAL) bridge handling history, moderation, DCC send & receive, safe image preview proxy (with SSRF protection), logs, script catalog, and optional Ntfy push alerts.
- **`android/`** — native Android app (Kotlin, Jetpack Compose, Material 3, OkHttp).

---

## Features (v2.0.0)

- **Instant PL / EN / System language switcher** inside Settings (0 ms live switch, no restart needed) — even historical SQLite status events translate dynamically!
- **Full channel & DM history** in SQLite with paginated *Load older messages*, smart scroll anchoring, theme-colored boundary line, and floating **`↓ New (N)` / `↓ Bottom`** pill.
- **Unread mention navigation:** floating **`↑ Mention (N)`** pill in bottom-left; tap jumps through unread highlights one by one, long-press opens the mentions list with timestamp, nick, jump-to-message, and **Clear**.
- **Channel sorting & grouping:** switch between **Recently active**, **Alphabetical (A → Z)**, and **Custom order** right from the **`⇅`** icon in the sidebar header; **Move up / Move down** in long-press menu (strictly isolated per group: Pinned / DMs / Channels) with thin dividers.
- **Offline channel indicator:** channels you're not currently joined to appear dimmed (`offline`) in the sidebar with a compact **`Join`** banner inside the chat view.
- **Inline image previews (via VPS proxy):** supports both direct images (`image/*`) and HTML wrapper pages (`ibb.co`, `imgur.com`, `postimg.cc`, `prnt.sc` via `og:image`/`twitter:image`), disk-cached, 5 MB cap, SSRF-protected, with **global / per-channel / per-DM toggles**. Your phone's IP is never exposed to link hosts.
- **DCC SEND & DCC GET:** send files from Android straight through the server, or accept/reject incoming DCC offers with a live banner and manage received files in **Settings → DCC files** (download / delete).
- **Dynamic `/` command autocomplete** merging built-in commands with **live commands parsed from your loaded `irssi` scripts** (e.g. `/ppl`, `/autoop_*`, `/hostname`, `/keepnick`), plus first-word **nick autocomplete** (`$nick: `).
- **Moderation & RFC channel controls:** user list with **live search bar** (great for 500+ user channels), `+v/+h/+o`, `Whois` (IRCop, TLS/SSL, cloaked host, modes, idle, signon, clickable channels with prestiges), `CTCP`, `Kick`, `Ban` / `Kick+Ban`, channel modes (`+n/+t/+m/+i/+s/+p/+c/+M/+R/+z/+k/+l`, `+b/+e/+I`).
- **Display filters (global & per-channel):** toggle `Chat only`, `JOIN`, `PART`, `QUIT`, `NICK`, `MODE`, `TOPIC`, `KICK / BAN` right from **Settings** or the **Filters** tab inside channel settings.
- **Colors & per-nick alerts:** 16-color palette + custom `#HEX` with auto-contrast guard, notes, per-nick Ntfy watchlist (`msg`, `join`, `part/quit`, `nick`), and a dedicated browser with confirmed *Delete all*.
- **Granular haptic feedback:** master switch + separate toggles for **highlights**, **incoming DMs** (plus per-DM override), **long-press**, **send**, **buttons/actions**, and **channel switching**.
- **Optional Ntfy push notifications:** global, per-channel, per-nick, keywords, quiet when `tmux a` is attached, deep links opening the exact channel/DM.
- **OTR (`irssi-plugin-otr`), Autoop (`autooper.pl`), `scripts.irssi.org` store (live Perl dependency checks + opt-in load/autorun), and `irssi` log manager** (enable/disable, `.log.gz` archive, download, search, delete).
- **6 themes with unified tonal surface tinting:** Dark, AMOLED, **Amber CRT** (monospace), **Terminal** (monospace), Nord, Light — plus pinch-to-zoom font scaling and dedicated **landscape layout**.
- **About & Update Checker:** built-in GitHub Releases check inside Settings → About.

---

## Requirements

### Required (on the server running `irssi`)
- **Any modern Linux distribution** (Debian, Ubuntu, Fedora, RHEL/Alma/Rocky, Arch, openSUSE, Alpine, etc.)
- **`irssi`** (recommended inside **`tmux`** or `screen`)
- **`perl`** with core modules: `JSON::PP`, `IO::Socket::UNIX`, `IO::Select`, `Encode`, `Time::HiRes`
- **`python3` (>= 3.10)** with `venv` support

### Optional (not required for chat to work!)
- **Ntfy server + Ntfy app** — only for push notifications (`NTFY_ENABLED=0` works completely fine without it).
- **Domain + reverse proxy (Apache/Nginx) + SSL** — recommended for internet access, or use **Tailscale / WireGuard** with no public domain.
- **`irssi-plugin-otr`** — for OTR encrypted DMs.
- **`autooper.pl`** — for managing `~/.irssi/autoop` from the app.

---

## Quick Install

Download and run the interactive installer (supports `apt`, `dnf`/`yum`, `pacman`, `zypper`, and `apk`):

```bash
git clone https://github.com/pajretX/IrssiDroid.git
cd IrssiDroid
bash install.sh
```

> Polish installer: `bash install.pl.sh`

The script will:
1. Check for missing system packages and **tell you before asking for `sudo`/root password**.
2. Optionally configure Ntfy (you can safely disable it with `N`).
3. Install the backend into `/opt/irssi-bridge` with a random Bearer token in `.env` (`chmod 600`).
4. Install `irssi/irssi_bridge.pl` into `~/.irssi/scripts/` (and optionally symlink in `autorun/`).
5. Optionally install and start the `systemd` unit `irssi-bridge.service`.

Then inside `irssi` (in `tmux`):
```text
/script load irssi_bridge.pl
```

Recommended `irssi` settings for logs and DCC:
```text
/set autolog ON
/set autolog_path ~/irclogs/$tag/$0.log
/set dcc_port 59000 59020
/set dcc_own_ip YOUR_PUBLIC_IP
/save
```

---

## Domain & Reverse Proxy (Optional)

You do **not** need a dedicated domain:
- **Subdomain + HTTPS (e.g. `irc.example.com`):** point an `A` record to your server, obtain an SSL cert (Let's Encrypt / `certbot` / `acme.sh`), and proxy to `http://127.0.0.1:8787/` using `backend/apache-vhost.example.conf` or `backend/nginx-vhost.example.conf` (make sure WebSocket upgrade is enabled).
- **VPN only (Tailscale / WireGuard):** no public domain or exposed ports required.

---

## Installing the Android App

Download the latest APK from [GitHub Releases](https://github.com/pajretX/IrssiDroid/releases/latest) (`IrssiDroid.apk`), install it on your Android device (8.0+ / API 26+), and enter:
- **Server URL:** e.g. `https://irc.example.com`
- **Token:** the `IRSSI_BRIDGE_TOKEN` generated in `/opt/irssi-bridge/.env`

---

## License

MIT — see [LICENSE](LICENSE).
