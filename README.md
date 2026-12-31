# IrssiDroid

Natywna aplikacja na **Androida** (Kotlin + Jetpack Compose) połączona **na żywo z Twoją istniejącą sesją `irssi` w `tmux`** — bez rozłączania sesji, bez duplikowania połączeń IRC i z pełną historią wiadomości zapisywaną w SQLite.

Po wyjściu z aplikacji sesja `irssi` w `tmux` dalej sobie działa. W dowolnym momencie możesz wrócić do telefonu **albo** zrobić `tmux a` przez SSH i zobaczyć dokładnie ten sam stan.

---

## Jak to działa (architektura)

```mermaid
flowchart LR
    IRC["Serwery IRC"] <--> IRSSI["irssi (w tmux)"]
    IRSSI <-->|"Unix socket (NDJSON)"| BRIDGE["irssi_bridge.pl (Perl)"]
    BRIDGE <--> API["Backend FastAPI + SQLite + WebSocket"]
    API <-->|"HTTPS / WSS (Bearer token)"| APP["Aplikacja IrssiDroid (Android)"]
    API -.->|"Opcjonalnie (JSON POST)"| NTFY["Serwer Ntfy"]
    NTFY -.->|"Push + Deep Link"| PHONE["Apka Ntfy na telefonie"]
```

- **`irssi/irssi_bridge.pl`** — lekki plugin Perlowy ładowany do działającego `irssi` (automatycznie łączy się z backendem po lokalnym gnieździe Unix socket).
- **`backend/app.py`** — lekki serwer FastAPI + WebSocket + SQLite (tryb WAL) buforujący historię, obsługujący moderację, DCC, logi, katalog skryptów oraz **opcjonalne** powiadomienia push Ntfy.
- **`android/`** — natywna aplikacja Android (Material 3, Compose, OkHttp).

---

## Najważniejsze funkcje

- Przełączanie kanałów i rozmów prywatnych (PM), pełna historia z SQLite (paginacja „Załaduj starsze wiadomości”).
- Wszystkie zdarzenia jak w `irssi`: `msg`, `action` (`/me`), `notice`, `join`, `part`, `quit`, `kick`, `nick`, `mode`, `topic`, `invite`.
- **Konfigurowalne powiadomienia Ntfy** (globalnie, per kanał, per nick, słowa kluczowe, tłumienie przy aktywnym `tmux a`) + **deep link** otwierający konkretny kanał/PM po kliknięciu powiadomienia.
- **Lista użytkowników + moderacja:** klik → natychmiastowe PM, przytrzymanie lub klik `<nick>` w czacie → `+v/-v`, `+h/-h`, `+o/-o`, `Whois` (w tym `IRCop`, `TLS/SSL`, `cloaked/real host`, `modes`, `away`, `idle`, `signon` + klikalne kanały), `CTCP PING` / własny `CTCP`, `Kick` z opcjonalnym powodem, `Ban` / `Kick + Ban` z wyborem maski.
- **Ustawienia kanału (RFC + rozszerzenia):** `+n`, `+t`, `+m`, `+i`, `+s`, `+p`, `+c`, `+M`, `+R`, `+z`, `+k`, `+l`, edycja tematu, listy `+b`/`+e`/`+I` oraz własny `/mode`.
- **Kolory i alerty per nick** (paleta 16 kolorów + własny `#HEX` + automatyczny strażnik kontrastu + notatki + alerty `msg`/`join`/`part`/`quit`/`nick` + przeglądarka oznaczonych nicków z potwierdzanym „Usuń wszystkie”).
- **Podpowiedzi `/komend`** (sortowane wg popularności, osobno dla kanałów i PM) oraz **autouzupełnianie nicka** (`$nick: `).
- **DCC SEND przez serwer** z systemowym menedżerem plików Androida (z menu PM lub po wpisaniu `/dcc send [nick]`).
- **Integracja OTR (`irssi-plugin-otr`)** — ikona otwartej/zamkniętej kłódki w PM, `/otr start/finish/auth/trust/distrust/contexts`, opcja nie zapisywania rozmów OTR w SQLite.
- **Panel `Autoop`** (dla `autooper.pl`, domyślna maska `*!ident@host.com`, ostrzeżenie przy wpisie globalnym, automatyczne `/autoop_load`).
- **Panel `Skrypty` + „sklep” z oficjalnego `scripts.irssi.org`** (wyszukiwarka, live sprawdzanie zależności Perla, świadome pytanie o `load` i `autorun` po pobraniu).
- **Panel `Logi`** (`~/irclogs/`): włącz/wyłącz per kanał/PM, archiwizacja `.log.gz`, pobieranie, usuwanie, wyszukiwarka.
- **6 motywów kolorystycznych:** Ciemny (Domyślny), AMOLED (Czerń + fiolet), **Amber CRT (Bursztyn, monospace)**, **Terminal (Retro Green, monospace)**, Nord, Jasny.
- **Klikalne linki** (`http://`, `https://`, `www.`).

---

## Wymagania i zależności

### Obowiązkowe (na serwerze z `irssi`)
- Linux (Debian 12/13, Ubuntu 22.04/24.04)
- **`irssi`** (najlepiej uruchomione w **`tmux`** lub `screen`)
- **`perl`** z wbudowanymi modułami: `JSON::PP`, `IO::Socket::UNIX`, `IO::Select`, `Encode`, `Time::HiRes` *(zazwyczaj już są w systemie)*
- **`python3` (>= 3.10)** oraz pakiet **`python3-venv`** (do instalacji `fastapi`, `uvicorn`, `httpx`, `python-dotenv`, `pydantic`, `python-multipart`, `PyYAML`)

### Opcjonalne (nie są wymagane do działania czatu!)
- **Serwer Ntfy + aplikacja Ntfy na telefonie** — tylko jeśli chcesz dostawać powiadomienia push. Bez Ntfy (`NTFY_ENABLED=0`) cała reszta apki i skryptu działa w 100% normalnie.
- **Własna domena + reverse proxy (Apache/Nginx) + SSL** — zalecane przy dostępie z internetu (patrz sekcja poniżej).
- **`irssi-plugin-otr`** — tylko jeśli chcesz używać szyfrowania OTR (`sudo apt install irssi-plugin-otr`).
- **`autooper.pl`** — tylko jeśli chcesz zarządzać listą `~/.irssi/autoop` z poziomu apki.

---

## Czy osobna domena (np. `irc.twojadomena.pl`) jest niezbędna?

**Nie, osobna domena nie jest obowiązkowa.** Masz 3 możliwości:

1. **Osobna subdomena + HTTPS (np. `irc.twojadomena.pl`) — najwygodniejsza na co dzień:**
   - W panelu DNS swojej domeny dodajesz rekord **`A`**: `irc` → `IP_TWOJEGO_SERWERA`.
   - Generujesz darmowy certyfikat SSL (np. Let's Encrypt / `certbot` / `acme.sh`).
   - Ustawiasz Apache lub Nginx jako reverse proxy do `http://127.0.0.1:8787/` (gotowe pliki: `backend/apache-vhost.example.conf` i `backend/nginx-vhost.example.conf`).
   - W apce wpisujesz po prostu `https://irc.twojadomena.pl`.

2. **Bez publicznej domeny — przez VPN (Tailscale / WireGuard) — najbezpieczniejsza!**
   - Nie wystawiasz żadnego portu w internet i nie potrzebujesz domeny.
   - Zamiast `127.0.0.1` nasłuchujesz na adresie IP z sieci Tailscale/WireGuard albo łączysz się przez HTTPS na prywatny adres.
   - Uwaga: aplikacja Android ma domyślnie `android:usesCleartextTraffic="false"` (wymusza HTTPS/WSS dla bezpieczeństwa). Jeśli używasz czystego `http://` wewnątrz prywatnego VPN, musisz ustawić własny lokalny certyfikat HTTPS albo włączyć cleartext w `AndroidManifest.xml` i przekompilować APK.

3. **Lokalny tunel / istniejąca domena:**
   - Możesz wystawić backend na dowolnej subdomenie (lub za Cloudflare Tunnel).

---

## Powiadomienia Ntfy (opcjonalne)

> **Ważne:** Jeśli nie potrzebujesz powiadomień push, ustaw w `.env`:
> ```env
> NTFY_ENABLED=0
> ```
> Backend i skrypt `irssi_bridge.pl` nadal będą działać całkowicie poprawnie — po prostu nie będą wysyłać powiadomień.

Jeśli chcesz powiadomienia push na Androida (z kliknięciem otwierającym konkretny kanał/PM!):

### Krok 1: Wybierz serwer Ntfy
- **Opcja A (najprostsza — publiczny `ntfy.sh`):**
  1. Wymyśl trudną do zgadnięcia nazwę topicu, np. `moj_irssi_8x92kd7q`.
  2. W `.env` ustaw:
     ```env
     NTFY_ENABLED=1
     NTFY_URL=https://ntfy.sh
     NTFY_TOPIC=moj_irssi_8x92kd7q
     NTFY_TOKEN=
     ```
  *(Uwaga: na publicznym `ntfy.sh` każdy, kto zgadnie nazwę topicu, może ją odczytać — dlatego użyj długiej losowej nazwy albo postaw własny serwer poniżej.)*

- **Opcja B (zalecana — własny serwer Ntfy w Dockerze):**
  Przykładowy `docker-compose.yml`:
  ```yaml
  services:
    ntfy:
      image: binwiederhier/ntfy:latest
      container_name: ntfy
      restart: always
      command: serve
      environment:
        - TZ=Europe/Warsaw
        - NTFY_BASE_URL=https://push.twojadomena.pl
        - NTFY_CACHE_FILE=/var/cache/ntfy/cache.db
        - NTFY_AUTH_FILE=/var/cache/ntfy/user.db
        - NTFY_AUTH_DEFAULT_ACCESS=deny-all
        - NTFY_BEHIND_PROXY=true
        - NTFY_ENABLE_LOGIN=true
      volumes:
        - ./cache:/var/cache/ntfy
      ports:
        - 127.0.0.1:8084:80
  ```
  Po uruchomieniu utwórz użytkownika i token w kontenerze:
  ```bash
  docker exec -it ntfy ntfy user add --role=admin mojuser
  docker exec -it ntfy ntfy token add mojuser
  ```
  Wpisz wygenerowany token (`tk_...`) do `/opt/irssi-bridge/.env`:
  ```env
  NTFY_ENABLED=1
  NTFY_URL=http://127.0.0.1:8084
  NTFY_TOPIC=IRC
  NTFY_TOKEN=tk_TWOJ_TOKEN
  ```

### Krok 2: Aplikacja Ntfy na telefonie
1. Zainstaluj **ntfy** (Google Play lub F-Droid).
2. Jeśli masz własny serwer: w ustawieniach aplikacji dodaj `https://push.twojadomena.pl` i zaloguj się swoim użytkownikiem.
3. Kliknij **`+`** i zasubskrybuj **dokładnie taką samą nazwę topicu**, jak w `NTFY_TOPIC` (uwaga na wielkość liter, np. `IRC` ≠ `irc`!).
4. W **IrssiDroid** wejdź w **Dzwonek w menu kanałów → „Wyślij testowe powiadomienie”** — powiadomienie powinno natychmiast wyskoczyć na telefonie, a jego kliknięcie otworzy kanał w IrssiDroid.

---

## Instalacja serwera (backend + `irssi_bridge.pl`)

### Sposób A — automatyczny skrypt instalacyjny (zalecany)

```bash
git clone <URL_TWOJEGO_REPO> irssi-bridge
cd irssi-bridge
chmod +x install.sh
./install.sh
```

Skrypt:
- sprawdzi obecność `irssi`, `perl`, `python3`, `python3-venv` i modułów Perla,
- **wyraźnie poinformuje, kiedy poprosi o hasło `sudo` / roota** (do doinstalowania brakujących pakietów, utworzenia `/opt/irssi-bridge` i opcjonalnej usługi `systemd`),
- zapyta interaktywnie o konfigurację Ntfy (możesz wyłączyć jednym klawiszem),
- wygeneruje silny losowy token dostępu (`Bearer`) w `/opt/irssi-bridge/.env` (`chmod 600`),
- skopiuje `irssi_bridge.pl` do `~/.irssi/scripts/` i opcjonalnie doda symlink do `autorun/`,
- uruchomi usługę `irssi-bridge.service` na `127.0.0.1:8787`.

### Sposób B — instalacja ręczna

1. Zainstaluj zależności:
   ```bash
   sudo apt update && sudo apt install -y irssi perl python3 python3-venv
   ```
2. Przygotuj katalog backendu:
   ```bash
   sudo mkdir -p /opt/irssi-bridge/data /opt/irssi-bridge/dcc_tmp
   sudo chown -R "$USER:$USER" /opt/irssi-bridge
   cp backend/app.py backend/requirements.txt /opt/irssi-bridge/
   cp .env.example /opt/irssi-bridge/.env
   chmod 600 /opt/irssi-bridge/.env
   # Wygeneruj token i wklej do IRSSI_BRIDGE_TOKEN w .env:
   python3 -c "import secrets; print(secrets.token_urlsafe(32))"
   ```
3. Zainstaluj pakiety Pythona:
   ```bash
   python3 -m venv /opt/irssi-bridge/.venv
   /opt/irssi-bridge/.venv/bin/pip install -r /opt/irssi-bridge/requirements.txt
   ```
4. Zainstaluj skrypt `irssi`:
   ```bash
   mkdir -p ~/.irssi/scripts/autorun ~/irclogs
   cp irssi/irssi_bridge.pl ~/.irssi/scripts/
   ln -sf ../irssi_bridge.pl ~/.irssi/scripts/autorun/irssi_bridge.pl
   ```
5. Skonfiguruj i uruchom usługę `systemd`:
   ```bash
   sed "s/YOUR_LINUX_USER/$USER/g" backend/irssi-bridge.service \
     | sudo tee /etc/systemd/system/irssi-bridge.service
   sudo systemctl daemon-reload
   sudo systemctl enable --now irssi-bridge.service
   ```

---

## Uruchomienie w `irssi`

Wejdź do swojej sesji `irssi` (np. `tmux a`) i wpisz:

```text
/script load irssi_bridge.pl
```

Opcjonalnie włącz logowanie rozmów i zakres portów DCC:

```text
/set autolog ON
/set autolog_path ~/irclogs/$tag/$0.log
/set dcc_port 59000 59020
/set dcc_own_ip TWOJE_PUBLICZNE_IP
/save
```

*(Jeśli używasz DCC przez internet i masz firewall UFW, otwórz wybrany zakres: `sudo ufw allow 59000:59020/tcp`.)*

Sprawdź działanie:
```bash
curl http://127.0.0.1:8787/api/health
# Oczekiwane: {"status":"ok","irssi_connected":true}
```

---

## Konfiguracja Reverse Proxy (HTTPS + WebSocket)

Przykłady znajdują się w katalogu `backend/`:
- **Apache 2.4 (>= 2.4.47):** `backend/apache-vhost.example.conf`
- **Nginx:** `backend/nginx-vhost.example.conf`

W obu przypadkach kluczowe jest przekazanie nagłówków **WebSocket upgrade** oraz ustawienie długich timeoutów (np. `86400`).

---

## Kompilacja aplikacji Android (`.apk`)

Wymagane: **JDK 17/21**, **Android SDK (API 35, `build-tools;34.0.0`)**, **Gradle 8.10.2** (lub otwarcie katalogu `android/` w **Android Studio**).

Z linii poleceń:
```bash
cd android
echo "sdk.dir=/sciezka/do/android-sdk" > local.properties
gradle assembleDebug --no-daemon
```

Gotowy plik znajdziesz w:
```text
android/app/build/outputs/apk/debug/app-debug.apk
```

Po zainstalowaniu na telefonie wpisz:
- **Adres serwera:** `https://irc.twojadomena.pl`
- **Token dostępu (Bearer):** wartość `IRSSI_BRIDGE_TOKEN` z pliku `/opt/irssi-bridge/.env`.

*(Wskazówka: możesz skopiować `app-debug.apk` do `/opt/irssi-bridge/IrssiDroid.apk` — wtedy każdą aktualizację pobierzesz prosto na telefon pod adresem `https://irc.twojadomena.pl/api/apk?token=TWOJ_TOKEN`.)*

---

## Bezpieczeństwo

- Nigdy nie commituj pliku `.env`, bazy `history.db`, kluczy `.keystore` ani skompilowanego `.apk` do publicznego repozytorium (są zablokowane w `.gitignore`).
- Jeśli korzystasz z **OTR**, pamiętaj, że kryptografia OTR kończy się w Twoim `irssi` na serwerze, a odcinek serwer ↔ telefon chroni HTTPS/WSS. Domyślnie włączona opcja **„Nie zapisuj rozmów OTR w SQLite”** sprawia, że odszyfrowane wiadomości OTR nie są zapisywane w bazie na dysku.
- Backend używa stałoczasowego porównania tokenu (`hmac.compare_digest`) i domyślnie nasłuchuje wyłącznie lokalnie na `127.0.0.1:8787`.

---

## Licencja

[MIT](LICENSE)
