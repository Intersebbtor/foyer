<p align="center">
  <img src="docs/images/tv-home.jpg" alt="Foyer home screen: six favorite apps over a mountain lake, nothing else" width="860">
</p>

<h1 align="center">Foyer</h1>

<p align="center">
  <b>A calm, ad-free home screen for Android TV, set up from your Android phone or right on the TV.</b><br>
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

**As calm as above, or as full as you like.** Give Netflix, YouTube, Spotify, Stremio and others a row of their own, in your order:

<p align="center">
  <img src="docs/images/tv-rows.jpg" alt="Foyer with a row each for Stremio, Netflix, YouTube and Spotify" width="860">
</p>

## Features

**On the TV**

- **Minimal home screen**: your favorite apps as large tiles over a full-screen wallpaper, a clock, nothing else.
- **Rows you control**: favorites, your own categories and all apps, in any order.
- **A row for any video or music app**: "continue watching", watchlist or recommendations from Netflix, Disney+, Prime Video, Spotify and others, each as its own row. [How it works](#app-rows)
- **Wallpapers**: a color gradient, your own photo, rotating photos from Wikimedia Commons, or the top images of any subreddit.
- **Home button takeover**: pressing Home opens Foyer instead of the stock launcher.
- **Weather**: current temperature next to the clock, for a place you pick. No account, no location access.
- **Remap your remote**: give any button (for example the Netflix button) a new job: open an app on a single, double or long press.
- **Updates without searching**: a new version announces itself, from your phone or, without a phone, from GitHub. "Later" is always fine.
- **Hide apps** you never use; everything else stays one click away.
- **English or German**: follows the device language, or pick one in Settings → Appearance.

**On the phone (companion app)**

- **Sets up the TV for you**: finds the TV, installs Foyer on it, switches on what Foyer needs and pairs. No computer.
- **Pair again by QR code** any time. The connection is encrypted and pinned to your TV.
- **Remote control**: D-pad, touchpad, keyboard input, Home, Back and Play.
- **Arrange the launcher** with drag and drop, pick the wallpaper, change the look.
- **Send files** to the TV, including APKs to install.
- **Share to TV**: share a link from any phone app, for example a YouTube video, and it opens in the matching app on the TV. IMDb links open in Stremio.
- **Update the TV from the phone**: the companion carries the matching TV app. When it connects to a TV with an older Foyer, it sends the update over your home network by itself. On the TV you choose "Update now" or "Later".

<p align="center">
  <img src="docs/images/phone-remote.jpg" alt="Remote control on the phone" width="250">
  &nbsp;
  <img src="docs/images/phone-launcher.jpg" alt="Arranging apps and rows on the phone" width="250">
  &nbsp;
  <img src="docs/images/phone-look.jpg" alt="Choosing wallpaper, accent color and tile size on the phone" width="250">
</p>

<p align="center">
  <img src="docs/images/tv-buttons.jpg" alt="TV settings: the Music and Guide buttons open other apps" width="700">
</p>

<a id="app-rows"></a>
## Rows from your apps

Many Android TV apps publish lists for the home screen: "continue watching", your watchlist, recommendations, playlists. Foyer can show each of these lists as a row of its own.

- **On the TV:** Settings → Rows → **Create a row for one app**
- **On the phone:** Launcher → **Add row for one app**

Both show what your installed apps offer right now. You can rename, move and hide these rows like any other. Apps without a row of their own share the "continue watching" rows, which you can switch per app.

What appears is up to each app. Seen so far: Netflix, Disney+, Prime Video, Spotify, YouTube, ARTE, ARD, ZDF, RTL+, Joyn, KiKA, Stremio and GeForce NOW. If an app is missing, open it once on the TV. If it publishes nothing, Foyer has nothing to show.

There is nothing to sign in to in Foyer. You are signed in to the apps themselves, they hand their lists to Android TV, and Foyer reads them there.

<a id="privacy"></a>
## Privacy

Foyer is local first. The TV and the phone talk directly inside your home network, over mutually authenticated TLS 1.3.
The TV refuses connections from non-private addresses. There are no analytics, no crash reporting and no ads.

Foyer only goes online for these features, and each one can be switched off:

| Feature | Talks to | When |
|---|---|---|
| Wikimedia wallpaper | `commons.wikimedia.org`, `*.wikimedia.org` (images) | Wallpaper set to "Wikimedia" |
| Reddit wallpaper | `reddit.com`, `*.redd.it` (images) | Wallpaper set to "Reddit" with an app ID you entered |
| Posters for content rows | HTTPS image hosts of the apps, `images.metahub.space` (wide images for titles with an IMDb ID) | "Load preview images from the internet" on (can be switched off) |
| Weather next to the clock | `api.open-meteo.com`, `geocoding-api.open-meteo.com` (place search) | Settings → Appearance → "Show weather" on (off by default), every 30 minutes |
| Update check without a phone | `api.github.com`, `github.com`, `*.githubusercontent.com` (download) | Once a day while no phone is paired (can be switched off) |

The Reddit app ID field is empty by default. Foyer ships no keys, tokens or accounts.

During setup, the phone looks for TVs in your home network only: it listens for announcements and checks which devices accept network debugging.

<a id="install"></a>
## Install

You need an Android TV or TV box with **Android 11 or newer**. Pick one way:

| You have | Way |
|---|---|
| an Android phone (Android 10+) | [A. From the phone](#from-phone), no computer, about 3 minutes |
| an iPhone, or no phone at hand | [B. On the TV](#on-tv), Foyer works completely without the phone app |

> **Switch off other launchers and button remappers first.** Projectivy, for example, can block the question whether the TV allows debugging, and apps such as Button Mapper can catch button presses before Foyer sees them. On the TV: Settings → Device Preferences → Accessibility, then turn off their services.

<a id="from-phone"></a>
### A. From your Android phone

1. Get the app with [Obtainium](https://github.com/ImranR98/Obtainium), a free app that installs and updates apps straight from GitHub:
   1. Install Obtainium from its [releases page](https://github.com/ImranR98/Obtainium/releases/latest).
   2. Tap **Add app** and paste this address as **App source URL**:

      ```
      https://github.com/Intersebbtor/foyer
      ```

   3. Under the additional options, set **Filter links by regex** to `foyer-companion`. Without it, Obtainium may offer the TV app.
   4. Tap **Add**, then **Install**, and allow Obtainium to install apps when Android asks.

   Without Obtainium: download `foyer-companion.apk` from the [latest release](../../releases/latest) and open it.
2. Open Foyer on the phone. The setup finds your TV and shows how to switch on **network debugging** there: Settings → Device Preferences → About → press "Build" 7 times → Developer options.
3. Tap **Set up now** and choose **Allow** on the TV. The phone installs Foyer on the TV, switches on the accessibility service and permissions, and pairs itself.
4. Switch network debugging off again. Foyer no longer needs it.

<p align="center">
  <img src="docs/images/phone-setup-1.jpg" alt="Setup on the phone: start" height="400">
  &nbsp;
  <img src="docs/images/phone-setup-2.jpg" alt="Setup on the phone: confirm on the TV" height="400">
</p>

TVs that only offer "Wireless debugging" with a pairing code are not supported by this way yet. Use way B there.

<a id="on-tv"></a>
### B. On the TV, without the phone app

1. On the TV, install a downloader app from the Play Store, for example [Downloader by AFTVnews](https://play.google.com/store/apps/details?id=com.esaba.downloader).
2. Enter this address in it and allow it to install apps when the TV asks:

   ```
   github.com/Intersebbtor/foyer/releases/latest/download/foyer-tv.apk
   ```

3. Open Foyer. It guides you to the accessibility service "Foyer" (needed for the Home button and your own buttons). Android shows a general warning there, as for every accessibility service. Skip the phone step.

Everything is set on the TV: rows, wallpaper, look, buttons and language. Only sending files or your own photo and using the phone as a remote need the companion app, which is for Android.

With a computer, `adb connect <tv-ip>:5555` and `adb install foyer-tv.apk` work as well.

### Pair a phone again

New phone, or the phone lost its TV? On the TV open Foyer's settings → Phone → **Pair with phone** and scan the QR code with the phone's camera.

### Updates

- **With the companion app:** Obtainium updates the app on the phone, and that app brings the matching version for the TV. The next time the phone connects, it sends the update over by itself. The TV does not contact GitHub.
- **Without it:** the TV asks GitHub once a day and loads a new version by itself. Switch: Settings → About Foyer → **Find updates by itself**. Foyer 1.0 and 1.1 cannot do this yet: repeat step 2 of way B once, your settings stay.

Either way Foyer asks on its home screen, never in the middle of a film:

- **Update now**: Android asks once more and has "Cancel" preselected, so move to the other button. Then Foyer restarts with the new version. The first time, Android wants you to allow Foyer to install apps.
- **Later**: Foyer asks again the next time you switch on the TV. Until then, **Update to …** is at the top of Foyer's settings. That entry only exists while an update is waiting.

A release can be marked as required if older versions would stop working. Then there is no "Later", unless the update fails.

Foyer does not remove or disable the stock launcher. Uninstall Foyer and everything is as before.

### Reddit wallpaper (optional)

Reddit only answers apps that send an app ID. You enter one in Foyer yourself.

**If you already have a Reddit app** ([list of your apps](https://old.reddit.com/prefs/apps), type "installed app"), use its ID. Reports say Reddit no longer lets most people create new ones.

**Otherwise, with [RedReader](https://github.com/QuantumBadger/RedReader)**, a free open-source Reddit app:

1. Install RedReader on your phone, for example from [Google Play](https://play.google.com/store/apps/details?id=org.quantumbadger.redreader).
2. Sign in there with your Reddit account and tap **Allow**.
3. Reddit sends you an email that you authorized a new app. Copy the ID from the line `App ID: …`. No email? Check the spam folder and that your Reddit account has a confirmed address.
4. In Foyer: Settings → Background → Change → Reddit. Paste the ID and pick a subreddit. This is easier in the companion app.

Please note: this ID belongs to RedReader, not to you or Foyer. Neither Reddit nor RedReader has approved using it elsewhere. It can stop working at any time, and Reddit could object. RedReader has free access because people rely on it for accessibility, so do not post the ID publicly. Using it is your decision.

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
| `tv:system` | Accessibility service: Home button, remapped buttons, remote input |
| `tv:channels` | Rows from other apps (preview channels, "continue watching") |
| `tv:stremio` | Opens IMDb and Stremio links shared from the phone in Stremio |
| `tv:link` | Pairing and the encrypted link server |
| `phone` | Companion app |

Foyer uses only AndroidX, Jetpack Compose, kotlinx libraries and the Android platform: no third-party SDKs.

## Status

Foyer is in daily use on an NVIDIA SHIELD TV. The UI is available in English and German.

## Built with AI

Foyer was built with the help of [Claude Code](https://claude.com/claude-code). Commits made with it say so.

## License

[MIT](LICENSE)

### Screenshots

The rows show sample content, not what these services offer. Names and logos belong to their owners; Foyer is not affiliated with them.

- Films: [Blender Studio](https://studio.blender.org/films/) open movies "Big Buck Bunny", "Sintel", "Tears of Steel" ([CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)), "Cosmos Laundromat", "Caminandes: Llamigos", "Spring", "Sprite Fright" ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)), cropped. © Blender Foundation. Other posters and all paintings: public domain.
- Space: NASA and partners (ESA, CSA, STScI). Wallpaper: Johannes Plenio (CC0).
