<p align="center">
  <img src="docs/images/tv-home.jpg" alt="Foyer home screen on a TV" width="860">
</p>

<h1 align="center">Foyer</h1>

<p align="center">
  <b>A calm, ad-free home screen for Android TV, and a phone app to set it up from the couch.</b><br>
  No ads. No account. No cloud. Everything stays in your home network.
</p>

<p align="center">
  <a href="../../releases/latest">Download</a> ·
  <a href="#install">Install</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="docs/PROTOCOL.md">Protocol</a>
</p>

---

## Why Foyer?

The stock Google TV home screen is a shop window: banners, sponsored rows, things you never asked for.
Foyer replaces it with what you actually use: your apps, a beautiful wallpaper and, if you like, "continue watching".
It is built for the NVIDIA SHIELD TV and should run on any Android TV 11+ device.

## Features

**On the TV**

- **Minimal home screen**: your favorite apps as large tiles over a full-screen wallpaper, a clock, nothing else.
- **Rows you control**: favorites, your own categories, all apps, and "continue watching" from apps that publish preview channels.
- **Wallpapers**: a color gradient, your own photo, rotating photos from Wikimedia Commons, or the top images of any subreddit.
- **Home button takeover**: pressing Home opens Foyer instead of the stock launcher.
- **Own key bindings**: give any remote button (for example the Netflix button) a new job: open an app on a single, double or long press.
- **Hide apps** you never use; everything else stays one click away.
- **English or German**: follows the device language, or pick one in Settings → Appearance.
- **Optional Stremio integration**: a "continue watching" row with posters, from Stremio's local history or your Stremio account. Hidden when Stremio is not installed.

**On the phone (companion app)**

- **Pair by QR code**: scan, done. The connection is encrypted and pinned to your TV.
- **Remote control**: D-pad, touchpad, keyboard input, volume and media keys.
- **Arrange the launcher** with drag and drop, pick the wallpaper, change the look.
- **Send files** to the TV, including APKs to install.
- **Share to TV**: share an IMDb or Stremio link from any phone app and it opens on the TV.
- **Update the TV from the phone**: the companion carries the matching TV app. When the TV runs an older Foyer, one tap sends the update over your home network and starts the installer on the TV.

<p align="center">
  <img src="docs/images/phone-remote.jpg" alt="Remote control on the phone" height="420">
  &nbsp;
  <img src="docs/images/phone-launcher.jpg" alt="Arranging rows on the phone" height="240">
</p>

<p align="center">
  <img src="docs/images/tv-keys.jpg" alt="Key bindings in the TV settings" width="700">
</p>

<a id="privacy"></a>
## Privacy

Foyer is local first. The TV and the phone talk directly inside your home network, over mutually authenticated TLS 1.3.
The TV refuses connections from non-private addresses. There are no analytics, no crash reporting and no ads.

Foyer only goes online for features you switch on:

| Feature | Talks to | When |
|---|---|---|
| Wikimedia wallpaper | `commons.wikimedia.org`, `*.wikimedia.org` (images) | Wallpaper set to "Wikimedia" |
| Reddit wallpaper | `reddit.com`, `*.redd.it` (images) | Wallpaper set to "Reddit" with your own app ID |
| Posters for content rows | HTTPS image hosts of the apps | "Load preview images from the internet" on (can be switched off) |
| Stremio row with account | `api.strem.io` | Only after you log in to Stremio in Foyer |

The Reddit app ID field is empty by default. Foyer ships no keys, tokens or accounts.

<a id="install"></a>
## Install

You need two APKs from the [latest release](../../releases/latest):

| File | Device |
|---|---|
| `foyer-tv.apk` | Android TV / SHIELD |
| `foyer-companion.apk` | Android phone (Android 10+) |

**1. Install the TV app.** Turn on network debugging on the TV (Settings → Device Preferences → About → press "Build" 7 times → Developer options), then from a computer:

```bash
adb connect <tv-ip>:5555
adb install foyer-tv.apk
```

**2. Start Foyer** on the TV and follow the setup: it asks you to switch on the accessibility service "Foyer" (needed for the Home button, key bindings and the phone remote).

**3. Install the companion app** on your phone, open it and scan the QR code from Foyer's settings (Settings → Phone → Pair).

### Updates

Update the **companion app** on your phone, for example automatically with [Obtainium](https://github.com/ImranR98/Obtainium) (add this repository, filter APKs by `foyer-companion`).
Then open the companion's **TV** tab: if the TV runs an older Foyer, tap **Update TV** and confirm the installer on the TV.
The TV needs the permission "Install unknown apps" for Foyer once; it asks the first time.

Foyer does not remove or disable the stock launcher. Uninstall Foyer and everything is as before.

### Reddit wallpaper (optional)

Reddit requires an app ID for API access. Create your own, it is free:

1. Go to <https://www.reddit.com/prefs/apps> and create an app of type **installed app**.
2. Copy the ID shown under the app name.
3. In Foyer: Settings → Background → Change → Reddit, paste the ID and pick a subreddit.

Without an ID, Foyer falls back to Wikimedia photos.

## Build from source

Requirements: JDK 17+, Android SDK (compile SDK 37).

```bash
./gradlew test :tv:app:assembleRelease :phone:assembleRelease
```

Release builds are signed with the key from `keystore.properties` (not in the repository). Without that file, the debug key is used, which is fine for your own devices.

| Module | Purpose |
|---|---|
| `protocol` | Shared data model and the TV ↔ phone link protocol ([spec](docs/PROTOCOL.md)) |
| `tv:app` | TV application shell |
| `tv:home` | Home screen, settings, wallpapers |
| `tv:system` | Accessibility service: Home button, key bindings, remote input |
| `tv:channels` | Preview channels / "continue watching" |
| `tv:stremio` | Optional Stremio integration |
| `tv:link` | Pairing and the encrypted link server |
| `phone` | Companion app |

Foyer uses only AndroidX, Jetpack Compose, kotlinx libraries and the Android platform: no third-party SDKs.

## Status

Foyer 1.0 is in daily use on an NVIDIA SHIELD TV. The UI is available in English and German.

## Built with AI

Foyer was built with the help of [Claude Code](https://claude.com/claude-code). Commits made with it say so.

## License

[MIT](LICENSE)
