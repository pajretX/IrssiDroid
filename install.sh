#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# IrssiDroid — Safe, interactive installer (multi-distro Linux)
# Supports: Debian/Ubuntu (apt), Fedora/RHEL (dnf/yum), Arch (pacman),
#           openSUSE (zypper), Alpine (apk)
# - Installs Python backend (FastAPI + WebSocket + SQLite) in /opt/irssi-bridge
# - Installs Perl script irssi_bridge.pl in ~/.irssi/scripts/
# - Explicitly notifies before any step requiring sudo / root password
# - Never modifies your firewall or Apache/Nginx config automatically
# ==============================================================================

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR="/opt/irssi-bridge"
IRSSI_USER="${SUDO_USER:-$(whoami)}"
USER_HOME="$(eval echo "~${IRSSI_USER}")"
SCRIPTS_DIR="${USER_HOME}/.irssi/scripts"
AUTORUN_DIR="${SCRIPTS_DIR}/autorun"
LOGS_DIR="${USER_HOME}/irclogs"

echo "=============================================="
echo "  IrssiDroid — Backend & Script Installer"
echo "=============================================="
echo "irssi user       : ${IRSSI_USER}"
echo "Home directory   : ${USER_HOME}"
echo "Backend directory: ${APP_DIR}"
echo ""

# Detect package manager
PKG_MGR=""
if command -v apt-get >/dev/null 2>&1; then
  PKG_MGR="apt"
elif command -v dnf >/dev/null 2>&1; then
  PKG_MGR="dnf"
elif command -v yum >/dev/null 2>&1; then
  PKG_MGR="yum"
elif command -v pacman >/dev/null 2>&1; then
  PKG_MGR="pacman"
elif command -v zypper >/dev/null 2>&1; then
  PKG_MGR="zypper"
elif command -v apk >/dev/null 2>&1; then
  PKG_MGR="apk"
fi

# 1. Check required dependencies
MISSING_PKGS=()
command -v irssi >/dev/null 2>&1   || MISSING_PKGS+=("irssi")
command -v perl >/dev/null 2>&1    || MISSING_PKGS+=("perl")
command -v python3 >/dev/null 2>&1 || MISSING_PKGS+=("python3")

if ! python3 -m venv --help >/dev/null 2>&1; then
  if [ "${PKG_MGR}" = "apt" ]; then
    PY_VER="$(python3 -c 'import sys; print(f"{sys.version_info.major}.{sys.version_info.minor}")' 2>/dev/null || echo '3')"
    MISSING_PKGS+=("python${PY_VER}-venv")
  elif [ "${PKG_MGR}" = "apk" ]; then
    MISSING_PKGS+=("py3-virtualenv")
  fi
fi

if ! perl -MJSON::PP -MIO::Socket::UNIX -MIO::Select -MEncode -MTime::HiRes -e '1' >/dev/null 2>&1; then
  echo "[!] Missing standard Perl modules (JSON::PP / IO::Socket::UNIX / IO::Select / Encode / Time::HiRes)."
  case "${PKG_MGR}" in
    apt)    MISSING_PKGS+=("perl-modules") ;;
    dnf|yum) MISSING_PKGS+=("perl-JSON-PP" "perl-Encode" "perl-Time-HiRes" "perl-IO-Socket-IP") ;;
    pacman) MISSING_PKGS+=("perl") ;;
    apk)    MISSING_PKGS+=("perl" "perl-utils") ;;
    *)      MISSING_PKGS+=("perl") ;;
  esac
fi

if [ "${#MISSING_PKGS[@]}" -gt 0 ]; then
  echo "[i] Missing system packages: ${MISSING_PKGS[*]}"
  if [ -z "${PKG_MGR}" ]; then
    echo "[!] Could not detect package manager. Please install them manually and re-run."
    exit 1
  fi
  echo "[!] ROOT / SUDO PASSWORD IS REQUIRED for this step."
  read -r -p "Install missing packages using ${PKG_MGR}? [y/N]: " INSTALL_OK
  if [[ "${INSTALL_OK}" =~ ^[yYtT]$ ]]; then
    case "${PKG_MGR}" in
      apt)    sudo apt-get update && sudo apt-get install -y "${MISSING_PKGS[@]}" ;;
      dnf)    sudo dnf install -y "${MISSING_PKGS[@]}" ;;
      yum)    sudo yum install -y "${MISSING_PKGS[@]}" ;;
      pacman) sudo pacman -Sy --noconfirm "${MISSING_PKGS[@]}" ;;
      zypper) sudo zypper install -y "${MISSING_PKGS[@]}" ;;
      apk)    sudo apk add "${MISSING_PKGS[@]}" ;;
    esac
  else
    echo "[!] Package installation skipped. Install dependencies manually and re-run."
    exit 1
  fi
fi

# 2. Optional Ntfy configuration
echo ""
echo "--- Push Notifications (Ntfy) — OPTIONAL ---"
echo "You can run IrssiDroid without Ntfy (everything works normally, just without push alerts)."
read -r -p "Enable Ntfy push notifications? [y/N]: " USE_NTFY
NTFY_ENABLED="0"
NTFY_URL="https://ntfy.sh"
NTFY_TOPIC="IRC"
NTFY_TOKEN=""

if [[ "${USE_NTFY}" =~ ^[yYtT]$ ]]; then
  NTFY_ENABLED="1"
  read -r -p "Ntfy server URL [https://ntfy.sh or http://127.0.0.1:8084]: " IN_URL
  NTFY_URL="${IN_URL:-https://ntfy.sh}"
  read -r -p "Ntfy topic name [default: IRC]: " IN_TOPIC
  NTFY_TOPIC="${IN_TOPIC:-IRC}"
  read -r -p "Ntfy Bearer token (leave empty if unauthenticated): " NTFY_TOKEN
fi

# 3. Backend directory & .env
echo ""
echo "[!] Creating ${APP_DIR} and systemd service requires ROOT / SUDO privileges."
sudo mkdir -p "${APP_DIR}/data/preview_cache" "${APP_DIR}/dcc_tmp/received"
sudo cp "${REPO_DIR}/backend/app.py" "${APP_DIR}/app.py"
sudo cp "${REPO_DIR}/backend/requirements.txt" "${APP_DIR}/requirements.txt"

TOKEN=""
if [ ! -f "${APP_DIR}/.env" ]; then
  TOKEN="$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')"
  sudo tee "${APP_DIR}/.env" >/dev/null <<EOF
IRSSI_BRIDGE_SOCK=/run/irssi-bridge/irssi.sock
IRSSI_BRIDGE_DB=${APP_DIR}/data/history.db
IRSSI_DCC_DIR=${APP_DIR}/dcc_tmp
MAX_DCC_BYTES=52428800
IRSSI_APK_PATH=${APP_DIR}/IrssiDroid.apk
IRSSI_BRIDGE_TOKEN=${TOKEN}
MAX_MESSAGES_PER_CHANNEL=2500
NTFY_ENABLED=${NTFY_ENABLED}
NTFY_URL=${NTFY_URL}
NTFY_TOPIC=${NTFY_TOPIC}
NTFY_TOKEN=${NTFY_TOKEN}
NTFY_NOTIFY_WHEN_ACTIVE=0
EOF
  sudo chmod 600 "${APP_DIR}/.env"
  echo "[OK] Created ${APP_DIR}/.env with a random Bearer token."
else
  TOKEN="$(sudo grep '^IRSSI_BRIDGE_TOKEN=' "${APP_DIR}/.env" | cut -d= -f2- || true)"
  echo "[i] ${APP_DIR}/.env already exists — keeping existing settings."
fi

sudo chown -R "${IRSSI_USER}:${IRSSI_USER}" "${APP_DIR}"

# 4. Python virtualenv
echo ""
echo "[i] Setting up Python virtualenv in ${APP_DIR}/.venv..."
if [ ! -d "${APP_DIR}/.venv" ]; then
  sudo -u "${IRSSI_USER}" python3 -m venv "${APP_DIR}/.venv"
fi
sudo -u "${IRSSI_USER}" "${APP_DIR}/.venv/bin/pip" install --quiet --upgrade pip
sudo -u "${IRSSI_USER}" "${APP_DIR}/.venv/bin/pip" install --quiet -r "${APP_DIR}/requirements.txt"
echo "[OK] Python dependencies installed."

# 5. Install irssi_bridge.pl
echo ""
echo "[i] Installing irssi_bridge.pl into ${SCRIPTS_DIR}..."
sudo -u "${IRSSI_USER}" mkdir -p "${SCRIPTS_DIR}" "${AUTORUN_DIR}" "${LOGS_DIR}"
sudo -u "${IRSSI_USER}" cp "${REPO_DIR}/irssi/irssi_bridge.pl" "${SCRIPTS_DIR}/irssi_bridge.pl"

read -r -p "Add irssi_bridge.pl to irssi autorun? [Y/n]: " ADD_AUTORUN
if [[ ! "${ADD_AUTORUN}" =~ ^[nN]$ ]]; then
  sudo -u "${IRSSI_USER}" ln -sf "../irssi_bridge.pl" "${AUTORUN_DIR}/irssi_bridge.pl"
  echo "[OK] Added symlink ${AUTORUN_DIR}/irssi_bridge.pl"
fi

# 6. systemd service (if systemd is available)
if command -v systemctl >/dev/null 2>&1; then
  echo ""
  read -r -p "Install and start systemd service (irssi-bridge.service)? [Y/n]: " INSTALL_SVC
  if [[ ! "${INSTALL_SVC}" =~ ^[nN]$ ]]; then
    sed "s/YOUR_LINUX_USER/${IRSSI_USER}/g" "${REPO_DIR}/backend/irssi-bridge.service" \
      | sudo tee /etc/systemd/system/irssi-bridge.service >/dev/null
    sudo systemctl daemon-reload
    sudo systemctl enable --now irssi-bridge.service
    sleep 1
    echo "[OK] Service status: $(sudo systemctl is-active irssi-bridge.service)"
  fi
fi

echo ""
echo "=============================================="
echo "  INSTALLATION COMPLETE!"
echo "=============================================="
echo "1. Inside your irssi window (e.g. in tmux), run:"
echo "     /script load irssi_bridge.pl"
echo "   Optional (for logs & DCC):"
echo "     /set autolog ON"
echo "     /set autolog_path ~/irclogs/\$tag/\$0.log"
echo "     /set dcc_port 59000 59020"
echo "     /set dcc_own_ip YOUR_PUBLIC_IP"
echo "     /save"
echo ""
echo "2. Check local health:"
echo "     curl http://127.0.0.1:8787/api/health"
echo ""
echo "3. Bearer token for the Android app:"
echo "     ${TOKEN}"
echo ""
echo "4. Download the Android APK from:"
echo "     https://github.com/pajretX/IrssiDroid/releases/latest"
echo ""
echo "5. For HTTPS access from outside your LAN, configure Apache/Nginx"
echo "   (examples in backend/*-vhost.example.conf) or use Tailscale / WireGuard."
echo "=============================================="
