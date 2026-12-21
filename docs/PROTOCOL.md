# Foyer Link Protocol v1

Binding contract between `:tv:link` (server) and `:phone` (client). Code lives in `:protocol`.

## 1. Transport

| Item | Value |
|---|---|
| Discovery | Android NSD (mDNS), service type `_foyer._tcp`, TXT: `v=1`, `fp=<tv fingerprint, first 16 chars>` |
| Port | `47555` TCP (fallback: next free port, announced via NSD and QR) |
| Security | TLS 1.3 only, mutual authentication, self-signed EC P-256 certificates on both sides |
| Pinning | Fingerprint = base64url (no padding) of SHA-256 over the DER `SubjectPublicKeyInfo` |
| Allowed peers | TV rejects connections from non-private addresses before the handshake |
| Keys | Generated on first start, private key stays in app-private storage (AndroidKeyStore if usable for TLS, else PKCS12 in `noBackupFilesDir`) |

The TV accepts unknown client certificates **only** while a pairing window is open, and then only for `pair.request`. All other connections must present a paired client fingerprint, otherwise the TV closes the socket after the handshake.

## 2. Pairing

### 2.1 QR (primary)

TV opens a pairing window (120 s) and shows a QR code with:

```
foyer://pair?v=1&n=<tv name, urlencoded>&h=<ip>&p=<port>&fp=<tv fingerprint>&s=<secret>
```

- `s` = 16 random bytes, base64url. Single use.
- Phone pins `fp`, connects with its client certificate and sends `pair.request` with
  `proof = HMAC-SHA256(key = s, msg = "foyer-pair-v1|" + tvFp + "|" + phoneFp)` (base64url).
- TV verifies with the fingerprints it saw in the handshake, stores `phoneFp` + name, answers `pair.result`.

- A phone the TV already knows may pair again under the same rules; its entry is replaced.

### 2.1.1 Setup over adb

The companion can install Foyer over the TV's network debugging port and then pair without a camera. It sends the broadcast
`app.foyer.tv.setup.PAIR` with extra `phone` = `phoneFp` to `app.foyer.tv/.SetupReceiver` (requires `android.permission.DUMP`:
the adb shell holds it, installed apps do not). The TV opens a pairing window that accepts only that fingerprint and returns the
link from 2.1 as result data. From there on it is the normal QR pairing.

### 2.2 Code (fallback)

- TV shows a 6-digit code. Phone finds TV via NSD or manual IP, connects **without** pinning (trust on first use, only for this connection).
- Phone sends `pair.request` with `proof = HMAC-SHA256(key = UTF-8 code, msg = same as above)` and `method = "code"`.
- Both devices show `checkCode = first 6 decimal digits of SHA-256("foyer-check-v1|" + tvFp + "|" + phoneFp)`. TV asks the user to confirm "Code on phone: 123 456?". Only after confirmation the TV stores the phone. Phone then pins `tvFp`.
- Max 5 wrong proofs per window, then a new code.

## 3. Framing

Every frame on the TLS stream:

```
uint32 big-endian  length of (type + payload)
uint8              type: 0 = JSON message, 1 = binary chunk
bytes              payload
```

- JSON frame max 1 MiB, UTF-8. Binary frame payload = `uint32 transferId` + data, max 64 KiB data.
- Unknown JSON `type` → reply `error` with code `unsupported`, keep connection.

## 4. Messages

Every JSON message is an envelope `{ "id": Long, "type": String, "body": {...} }`.
Requests carry a fresh `id` from the sender; the response uses the same `id` and type `<request>.ok` or `error`.
Events (TV → phone, unsolicited) use `id = 0`.

Kotlin types: `app.foyer.protocol.Messages.kt` (kotlinx-serialization, class discriminator `type`).

| Type | Direction | Body | Response body |
|---|---|---|---|
| `hello` | P→T | `protocolVersion, deviceName, appVersion` | `hello.ok`: `protocolVersion, tvName, appVersion, capabilities[]` |
| `pair.request` | P→T | `deviceName, method ("qr"/"code"), proof` | `pair.ok`: `tvName` / `error` |
| `ping` | both | – | `ping.ok` |
| `config.get` | P→T | – | `config.ok`: `LauncherConfig` |
| `config.set` | P→T | `config: LauncherConfig` (with `revision` = base revision) | `config.ok` (new config) / `error conflict` |
| `apps.list` | P→T | – | `apps.ok`: `AppInfo[]` |
| `apps.icon` | P→T | `packageName, kind ("banner"/"icon")` | `apps.icon.ok`: `transferId, size` + binary frames (PNG) |
| `apps.launch` | P→T | `packageName` | `ok` |
| `input.text` | P→T | `text, action ("set"/"submit")` | `ok` |
| `input.key` | P→T | `key: RemoteKey` | `ok` |
| `input.pointer` | P→T | `dx, dy` (float px), fire-and-forget, `id = 0` allowed | – |
| `input.tap` | P→T | `long: Boolean` | `ok` |
| `input.scroll` | P→T | `dx, dy` (float px). Mouse-wheel sense: positive `dy` reveals content further down, positive `dx` further right. The phone maps a two-finger drag upward to positive `dy`. | – |
| `file.offer` | P→T | `name, size, mime, sha256, target ("inbox"/"wallpaper")` | `file.accept`: `transferId` / `error` |
| binary chunks | P→T | `transferId` + data | – |
| `file.done` | P→T | `transferId` | `file.stored`: `ReceivedFile` / `error checksum` |
| `file.list` | P→T | – | `file.list.ok`: `ReceivedFile[]` |
| `file.delete` / `file.open` | P→T | `name` | `ok` / `error` |
| `file.install` | P→T | `name, whenVisible` (optional, default `false`; `true` = the TV asks once Foyer is on screen) | `ok` / `error` (`denied` = permission missing on the TV, it opens the setting). Since 1.2 a newer Foyer becomes an offer on the TV (now / later) that stays until it is installed; `false` opens Android's dialog at once. `InstallStatus.cancelled` marks a "no" on the TV |
| `content.feeds` | P→T | – (since 1.1) | `content.feeds.ok`: `AppFeed[]` (`packageName, key, appLabel, title, count`) |
| `system.info` | P→T | – | `system.info.ok`: `model, androidVersion, freeBytes, accessibilityEnabled, canInstallApks` |
| `stremio.status` | P→T | – | `stremio.status.ok`: `StremioInfo` |
| `stremio.login` | P→T | `email, password` (TV keeps only the auth key) | `stremio.status.ok` / `error denied` |
| `stremio.logout` | P→T | – | `stremio.status.ok` |
| `stremio.open` | P→T | `target` (stremio:// link, IMDb id/URL, web.stremio.com link) | `ok` / `error not_found` |
| `event.input.focus` | T→P | `editable, text, hint, inputType` | – |
| `event.config.changed` | T→P | `revision` | – |
| `event.install.status` | T→P | `name, status ("pending"/"success"/"failure"), message` | – |

Error body: `{ "code": "unsupported"|"conflict"|"not_found"|"checksum"|"denied"|"busy"|"internal", "message": String }`.

## 5. Shared data model

Defined in `app.foyer.protocol.model` (see code). `LauncherConfig` is the single source of truth on the TV; the phone always edits a copy and sends it back with the base `revision`.

### Rows (`LauncherConfig.rows`)

A `CONTENT` row with the id `feed:<package>/<key>` shows exactly one list of one app. `key` is `@continue` ("continue watching") or the title of the channel the app published. Any other `CONTENT` row shows the lists of all apps without a row of their own. The reference is part of the id so that older clients return it unchanged. `STREMIO` exists only in configs from Foyer 1.0; the TV converts it to a feed row.

### Wallpaper (`LauncherConfig.wallpaper`)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `kind` | `GRADIENT` / `IMAGE` / `COMMONS` | `GRADIENT` | Source of the home background. `COMMONS` = rotating landscape photos from Wikimedia Commons. |
| `gradientPreset` | string | `dusk` | Preset for `GRADIENT`, also the fallback when `COMMONS` has no photo (offline). |
| `imageName` | string? | null | File name for `IMAGE`. |
| `dim`, `blur` | float, bool | 0.35, false | Apply to `IMAGE` and `COMMONS`. |
| `themes` | string[] | `["Landschaft","Berge","Nordlicht"]` | Used only for `COMMONS`. Free search terms, max. 10, each 1-60 chars of letters, digits, space or hyphen. The TV ignores invalid terms. |
| `rotateMinutes` | int | 60 | Minutes between photo changes for `COMMONS` (min. 5). |

All new fields have defaults, so configs without them still parse. An unknown `kind` reads as `GRADIENT`. `config.set` keeps the TV value for every key the phone leaves out (objects merge key by key; lists and plain values from the phone win), so an older phone app cannot erase fields it does not know, e.g. `wallpaper.redditClientId`. Internet rules for `COMMONS` and `REDDIT`: docs/MVP.md §1.1.
