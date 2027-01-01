# IrssiDroid

[English](README.md) | **Polski**

Natywna aplikacja na **Androida** (Kotlin + Jetpack Compose + Material 3) połączona **na żywo z Twoją istniejącą sesją `irssi` w `tmux`** — bez rozłączania sesji, bez duplikowania połączeń IRC, z pełną historią w SQLite i opcjonalnymi powiadomieniami push.

Po wyjściu z aplikacji sesja `irssi` w `tmux` dalej działa. W dowolnym momencie możesz wrócić do telefonu **albo** zrobić `tmux a` przez SSH i zobaczyć dokładnie ten sam stan.

---

## Architektura

```mermaid
flowchart LR
    IRC["Sieci IRC"] <--> IRSSI["irssi (w tmux)"]
    IRSSI <-->|"Unix socket (NDJSON)"| BRIDGE["irssi_bridge.pl (Perl)"]
    BRIDGE <--> API["Backend FastAPI + SQLite + WebSocket"]
    API <-->|"HTTPS / WSS (Bearer token)"| APP["IrssiDroid (Android)"]
    API -.->|"Opcjonalnie (JSON POST)"| NTFY["Serwer Ntfy"]
    NTFY -.->|"Push + Deep Link"| PHONE["Apka Ntfy"]
```

- **`irssi/irssi_bridge.pl`** — lekki skrypt Perlowy ładowany do działającego `irssi` (sam wznawia połączenie z backendem przez lokalny Unix socket).
- **`backend/app.py`** — FastAPI + WebSocket + SQLite (tryb WAL): historia, moderacja, DCC (wysyłanie i odbieranie), bezpieczne proxy miniatur (ochrona SSRF), logi, katalog skryptów oraz opcjonalne powiadomienia Ntfy.
- **`android/`** — natywna aplikacja Android (Kotlin, Jetpack Compose, Material 3, OkHttp).

---

## Najważniejsze funkcje (v2.0.0)

- **Przełącznik języka (Polski / English / Systemowy)** w ustawieniach — natychmiastowa zmiana bez restartu aplikacji, wraz z tłumaczeniem w locie historycznych zdarzeń z SQLite!
- **Pełna historia kanałów i PM** w SQLite z paginacją *Załaduj starsze wiadomości*, kotwiczeniem scrolla (ekran nie skacze!), linią podziału w kolorze motywu i pigułką **`↓ Nowe (N)` / `↓ Na dół`**.
- **Nawigacja po nieprzeczytanych wzmiankach:** pigułka **`↑ Wzmianka (N)`** w lewym dolnym rogu — kliknięcie skacze kolejno po highlightach, long-press otwiera listę z nickiem, godziną, skokiem do wiadomości i opcją **Wyczyść**.
- **Sortowanie kanałów i PM + grupy:** tryby **Ostatnio aktywne**, **Alfabetycznie (A → Z)** i **Własna kolejność (Custom)** dostępne pod ikonką **`⇅`** w nagłówku bocznego panelu; **`Przesuń w górę / w dół`** w menu long-press (bez mieszania sekcji: Przypięte / PM / Kanały) z cienkimi liniami rozdzielającymi.
- **Wskaźnik kanałów offline:** kanały, na których aktualnie nie jesteś w `irssi`, są wyszarzone (`offline`) z banerem **`Dołącz`** w oknie czatu.
- **Podgląd miniatur obrazków (przez proxy na VPS):** obsługuje bezpośrednie linki (`image/*`) oraz strony typu `ibb.co`, `imgur.com`, `postimg.cc`, `prnt.sc` (`og:image` / `twitter:image`), z cache na dysku, limitem 5 MB, ochroną SSRF i **przełącznikiem globalnym / per kanał / per PM**. IP telefonu nigdy nie wycieka do obcych hostów.
- **DCC SEND i DCC GET:** wysyłanie plików z telefonu przez serwer oraz odbieranie przychodzących ofert (baner **Akceptuj / Odrzuć**) i zarządzanie w **⚙️ → Pliki DCC** (pobieranie / usuwanie).
- **Dynamiczne podpowiedzi `/komend`** łączące wbudowane komendy z **komendami wykrytymi z załadowanych skryptów `irssi`** (`/ppl`, `/autoop_*`, `/hostname`, `/keepnick` itd.) oraz autouzupełnianie nicka (`$nick: `).
- **Moderacja i tryby RFC:** lista użytkowników z **wyszukiwarką** (super na kanały 500+ osób), `+v/+h/+o`, `Whois` (IRCop, TLS/SSL, cloaked host, modes, idle, signon, klikalne kanały ze statusami), `CTCP`, `Kick`, `Ban` / `Kick+Ban`, tryby kanału (`+n/+t/+m/+i/+s/+p/+c/+M/+R/+z/+k/+l`, `+b/+e/+I`).
- **Filtry wyświetlania (globalne i per kanał):** *Tylko rozmowy*, `JOIN`, `PART`, `QUIT`, `NICK`, `MODE`, `TOPIC`, `KICK / BAN` w menu **⚙️** oraz w zakładce **Filtry** w ustawieniach kanału.
- **Kolory i alerty per nick:** paleta 16 kolorów + własny `#HEX` z auto-kontrastem, notatki, alerty Ntfy (`msg`, `join`, `part/quit`, `nick`) oraz przeglądarka oznaczonych nicków z potwierdzanym *Usuń wszystkie*.
- **Szczegółowa haptyka / wibracje:** główny przełącznik + osobne przełączniki dla **wzmianek**, **nowych PM** (plus override per PM), **long-press**, **wysłania**, **przycisków** i **przełączania kanału**.
- **Opcjonalne powiadomienia push Ntfy** (globalne, per kanał, per nick, słowa kluczowe, tłumienie przy aktywnym `tmux a`, deep link otwierający konkretny kanał/PM).
- **OTR (`irssi-plugin-otr`), Autoop (`autooper.pl`), katalog skryptów `scripts.irssi.org` (sprawdzanie zależności Perla + pytanie o `load`/`autorun`) i zarządzanie logami `irssi`** (włącz/wyłącz, `.log.gz`, pobieranie, szukanie, usuwanie).
- **6 motywów ze spójnym tintem kolorystycznym:** Ciemny, AMOLED, **Amber CRT** (monospace), **Terminal** (monospace), Nord, Jasny — plus pinch-to-zoom i dedykowany **widok poziomy**.
- **O aplikacji + sprawdzanie aktualizacji** z GitHub Releases.

---

## Wymagania

### Obowiązkowe (na serwerze z `irssi`)
- **Dowolna współczesna dystrybucja Linuksa** (Debian, Ubuntu, Fedora, RHEL/Alma/Rocky, Arch, openSUSE, Alpine itd.)
- **`irssi`** (najlepiej w **`tmux`** lub `screen`)
- **`perl`** ze standardowymi modułami: `JSON::PP`, `IO::Socket::UNIX`, `IO::Select`, `Encode`, `Time::HiRes`
- **`python3` (>= 3.10)** z obsługą `venv`

### Opcjonalne (nie są wymagane do działania czatu!)
- **Serwer Ntfy + aplikacja Ntfy** — tylko do powiadomień push (`NTFY_ENABLED=0` działa bez problemu bez Ntfy).
- **Własna domena + reverse proxy (Apache/Nginx) + SSL** — zalecane przy dostępie z internetu, albo **Tailscale / WireGuard** bez publicznej domeny.
- **`irssi-plugin-otr`** — do szyfrowania OTR.
- **`autooper.pl`** — do zarządzania `~/.irssi/autoop` z poziomu apki.

---

## Szybka instalacja

Pobierz repo i uruchom interaktywny instalator (automatycznie wykrywa `apt`, `dnf`/`yum`, `pacman`, `zypper` i `apk`):

```bash
git clone https://github.com/pajretX/IrssiDroid.git
cd IrssiDroid
bash install.pl.sh
```

> Wersja angielska instalatora: `bash install.sh`

Skrypt:
1. Sprawdzi brakujące pakiety systemowe i **poprosi o hasło `sudo`/roota dopiero gdy będzie to potrzebne**.
2. Opcjonalnie skonfiguruje Ntfy (bezpiecznie można pominąć wpisując `N`).
3. Zainstaluje backend w `/opt/irssi-bridge` z losowym tokenem Bearer w `.env` (`chmod 600`).
4. Skopiuje `irssi/irssi_bridge.pl` do `~/.irssi/scripts/` (i opcjonalnie doda symlink do `autorun/`).
5. Opcjonalnie zainstaluje i uruchomi usługę `systemd` `irssi-bridge.service`.

Następnie w `irssi` (w `tmux`) wpisz:
```text
/script load irssi_bridge.pl
```

Zalecane ustawienia `irssi` dla logów i DCC:
```text
/set autolog ON
/set autolog_path ~/irclogs/$tag/$0.log
/set dcc_port 59000 59020
/set dcc_own_ip TWOJE_PUBLICZNE_IP
/save
```

---

## Domena i reverse proxy (opcjonalne)

Osobna domena **nie jest obowiązkowa**:
- **Subdomena + HTTPS (np. `irc.twojadomena.pl`):** rekord `A` → IP serwera, certyfikat SSL (Let's Encrypt / `certbot` / `acme.sh`) i reverse proxy do `http://127.0.0.1:8787/` (przykłady: `backend/apache-vhost.example.conf` i `backend/nginx-vhost.example.conf`, z włączonym upgrade WebSocket).
- **Samo VPN (Tailscale / WireGuard):** bez publicznej domeny i bez otwierania portów.

---

## Instalacja aplikacji Android

Pobierz najnowszy plik APK z [GitHub Releases](https://github.com/pajretX/IrssiDroid/releases/latest) (`IrssiDroid.apk`), zainstaluj na telefonie (Android 8.0+ / API 26+) i wpisz:
- **URL serwera:** np. `https://irc.twojadomena.pl`
- **Token:** wartość `IRSSI_BRIDGE_TOKEN` z `/opt/irssi-bridge/.env`

---

## Licencja

MIT — zobacz [LICENSE](LICENSE).
