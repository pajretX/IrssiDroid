#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# IrssiDroid — bezpieczny, interaktywny instalator (wiele dystrybucji Linuksa)
# Obsługuje: Debian/Ubuntu (apt), Fedora/RHEL (dnf/yum), Arch (pacman),
#            openSUSE (zypper), Alpine (apk)
# - Instaluje backend Python (FastAPI + WebSocket + SQLite) w /opt/irssi-bridge
# - Instaluje skrypt Perla irssi_bridge.pl w ~/.irssi/scripts/
# - Wyraźnie informuje, kiedy potrzebne będzie hasło sudo / roota
# - Nie modyfikuje automatycznie firewalla ani konfiguracji Apache/Nginx
# ==============================================================================

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR="/opt/irssi-bridge"
IRSSI_USER="${SUDO_USER:-$(whoami)}"
USER_HOME="$(eval echo "~${IRSSI_USER}")"
SCRIPTS_DIR="${USER_HOME}/.irssi/scripts"
AUTORUN_DIR="${SCRIPTS_DIR}/autorun"
LOGS_DIR="${USER_HOME}/irclogs"

echo "=============================================="
echo "  IrssiDroid — instalator backendu i skryptu"
echo "=============================================="
echo "Użytkownik irssi : ${IRSSI_USER}"
echo "Katalog domowy   : ${USER_HOME}"
echo "Katalog backendu : ${APP_DIR}"
echo ""

# Wykrycie menedżera pakietów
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

# 1. Sprawdzenie podstawowych zależności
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
  echo "[!] Brakuje standardowych modułów Perla (JSON::PP / IO::Socket::UNIX / IO::Select / Encode / Time::HiRes)."
  case "${PKG_MGR}" in
    apt)     MISSING_PKGS+=("perl-modules") ;;
    dnf|yum) MISSING_PKGS+=("perl-JSON-PP" "perl-Encode" "perl-Time-HiRes" "perl-IO-Socket-IP") ;;
    pacman)  MISSING_PKGS+=("perl") ;;
    apk)     MISSING_PKGS+=("perl" "perl-utils") ;;
    *)       MISSING_PKGS+=("perl") ;;
  esac
fi

if [ "${#MISSING_PKGS[@]}" -gt 0 ]; then
  echo "[i] Wykryto brakujące pakiety systemowe: ${MISSING_PKGS[*]}"
  if [ -z "${PKG_MGR}" ]; then
    echo "[!] Nie wykryto menedżera pakietów. Zainstaluj powyższe pakiety ręcznie i uruchom skrypt ponownie."
    exit 1
  fi
  echo "[!] DO TEGO KROKU WYMAGANE JEST HASŁO ROOTA (sudo)."
  read -r -p "Zainstalować brakujące pakiety przez ${PKG_MGR}? [t/N]: " INSTALL_OK
  if [[ "${INSTALL_OK}" =~ ^[tTyY]$ ]]; then
    case "${PKG_MGR}" in
      apt)    sudo apt-get update && sudo apt-get install -y "${MISSING_PKGS[@]}" ;;
      dnf)    sudo dnf install -y "${MISSING_PKGS[@]}" ;;
      yum)    sudo yum install -y "${MISSING_PKGS[@]}" ;;
      pacman) sudo pacman -Sy --noconfirm "${MISSING_PKGS[@]}" ;;
      zypper) sudo zypper install -y "${MISSING_PKGS[@]}" ;;
      apk)    sudo apk add "${MISSING_PKGS[@]}" ;;
    esac
  else
    echo "[!] Pominięto instalację pakietów. Zainstaluj je ręcznie i uruchom ponownie."
    exit 1
  fi
fi

# 2. Konfiguracja Ntfy (opcjonalna)
echo ""
echo "--- Konfiguracja powiadomień push (Ntfy) — OPCJONALNE ---"
echo "Możesz używać IrssiDroid całkowicie bez Ntfy (wszystko działa normalnie, tylko bez powiadomień)."
read -r -p "Włączyć powiadomienia Ntfy? [t/N]: " USE_NTFY
NTFY_ENABLED="0"
NTFY_URL="https://ntfy.sh"
NTFY_TOPIC="IRC"
NTFY_TOKEN=""

if [[ "${USE_NTFY}" =~ ^[tTyY]$ ]]; then
  NTFY_ENABLED="1"
  read -r -p "Adres serwera Ntfy [https://ntfy.sh lub http://127.0.0.1:8084]: " IN_URL
  NTFY_URL="${IN_URL:-https://ntfy.sh}"
  read -r -p "Nazwa topicu Ntfy [domyślnie: IRC]: " IN_TOPIC
  NTFY_TOPIC="${IN_TOPIC:-IRC}"
  read -r -p "Token Bearer Ntfy (zostaw puste jeśli brak autoryzacji): " NTFY_TOKEN
fi

# 3. Katalog backendu i .env
echo ""
echo "[!] Tworzenie katalogu ${APP_DIR} i usługi systemd wymaga uprawnień ROOTA (sudo)."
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
  echo "[OK] Utworzono ${APP_DIR}/.env z losowym tokenem Bearer."
else
  TOKEN="$(sudo grep '^IRSSI_BRIDGE_TOKEN=' "${APP_DIR}/.env" | cut -d= -f2- || true)"
  echo "[i] Plik ${APP_DIR}/.env już istnieje — zachowano dotychczasowe ustawienia."
fi

sudo chown -R "${IRSSI_USER}:${IRSSI_USER}" "${APP_DIR}"

# 4. Python virtualenv
echo ""
echo "[i] Konfiguruję środowisko Python (.venv) w ${APP_DIR}/.venv..."
if [ ! -d "${APP_DIR}/.venv" ]; then
  sudo -u "${IRSSI_USER}" python3 -m venv "${APP_DIR}/.venv"
fi
sudo -u "${IRSSI_USER}" "${APP_DIR}/.venv/bin/pip" install --quiet --upgrade pip
sudo -u "${IRSSI_USER}" "${APP_DIR}/.venv/bin/pip" install --quiet -r "${APP_DIR}/requirements.txt"
echo "[OK] Zależności Python zainstalowane."

# 5. Instalacja irssi_bridge.pl
echo ""
echo "[i] Instaluję skrypt irssi_bridge.pl w ${SCRIPTS_DIR}..."
sudo -u "${IRSSI_USER}" mkdir -p "${SCRIPTS_DIR}" "${AUTORUN_DIR}" "${LOGS_DIR}"
sudo -u "${IRSSI_USER}" cp "${REPO_DIR}/irssi/irssi_bridge.pl" "${SCRIPTS_DIR}/irssi_bridge.pl"

read -r -p "Dodać irssi_bridge.pl do autostartu irssi (autorun)? [T/n]: " ADD_AUTORUN
if [[ ! "${ADD_AUTORUN}" =~ ^[nN]$ ]]; then
  sudo -u "${IRSSI_USER}" ln -sf "../irssi_bridge.pl" "${AUTORUN_DIR}/irssi_bridge.pl"
  echo "[OK] Dodano symlink w ${AUTORUN_DIR}/irssi_bridge.pl"
fi

# 6. Usługa systemd (jeśli dostępny)
if command -v systemctl >/dev/null 2>&1; then
  echo ""
  read -r -p "Zainstalować i uruchomić usługę systemd (irssi-bridge.service)? [T/n]: " INSTALL_SVC
  if [[ ! "${INSTALL_SVC}" =~ ^[nN]$ ]]; then
    sed "s/YOUR_LINUX_USER/${IRSSI_USER}/g" "${REPO_DIR}/backend/irssi-bridge.service" \
      | sudo tee /etc/systemd/system/irssi-bridge.service >/dev/null
    sudo systemctl daemon-reload
    sudo systemctl enable --now irssi-bridge.service
    sleep 1
    echo "[OK] Status usługi: $(sudo systemctl is-active irssi-bridge.service)"
  fi
fi

echo ""
echo "=============================================="
echo "  INSTALACJA ZAKOŃCZONA!"
echo "=============================================="
echo "1. W swoim oknie irssi (np. w tmux) wpisz:"
echo "     /script load irssi_bridge.pl"
echo "   Opcjonalnie (dla logów i DCC):"
echo "     /set autolog ON"
echo "     /set autolog_path ~/irclogs/\$tag/\$0.log"
echo "     /set dcc_port 59000 59020"
echo "     /set dcc_own_ip TWOJE_PUBLICZNE_IP"
echo "     /save"
echo ""
echo "2. Sprawdź działanie lokalne:"
echo "     curl http://127.0.0.1:8787/api/health"
echo ""
echo "3. Twój token dostępu (Bearer) do wpisania w aplikacji Android:"
echo "     ${TOKEN}"
echo ""
echo "4. Pobierz plik APK aplikacji Android:"
echo "     https://github.com/pajretX/IrssiDroid/releases/latest"
echo ""
echo "5. Aby łączyć się przez HTTPS spoza sieci lokalnej, skonfiguruj Apache/Nginx"
echo "   (przykłady w backend/*-vhost.example.conf) albo użyj Tailscale / WireGuard."
echo "=============================================="
