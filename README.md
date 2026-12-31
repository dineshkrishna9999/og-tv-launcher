![OG TV Launcher: a cinematic home screen for your Android TV](docs/cover.jpg)

# OG TV Launcher

A home screen for Android TV and Google TV. It shows your apps, the movies you were watching and your HDMI inputs, and nothing else. No ads, no suggestions, no tracking.

**Made for** people whose TV home screen is slow or full of ads. It is plain Java, under 1 MB, and has no `INTERNET` permission.

Tested on a **TCL Smart TV Pro (G09, Android 12, 2 GB RAM)** together with [CleanYourTV](https://github.com/Gathin23/cleanyourtv).

[Features](#features) · [Install](#quick-start) · [Use your own pictures](#customizing-backdrops-app-cards--music)

## Screenshots

All of these are from the real TV. The background changes with the app you select. The Continue Watching row is hidden here.

| Home | YouTube selected |
|---|---|
| ![Home with JioHotstar selected](docs/screenshots/home.jpg) | ![Home with YouTube selected](docs/screenshots/home-youtube.jpg) |
| **Prime Video selected** | **Cinema** |
| ![Home with Prime Video selected](docs/screenshots/home-prime.jpg) | ![Cinema tab with streaming apps and media players](docs/screenshots/cinema.jpg) |
| **All apps** | **Control Center** |
| ![Apps tab with categories](docs/screenshots/apps.jpg) | ![Control Center with volume, sleep timer and night mode](docs/screenshots/control-center.jpg) |
| **Hold OK on an app** | **Screensaver** |
| ![Options for one app](docs/screenshots/app-options.jpg) | ![Screensaver with a large clock](docs/screenshots/screensaver.jpg) |

The pictures on the app cards are added by you. See [Build the OG Scenes](#build-the-og-scenes).

---

## Features

- **Ultra-Clean 3-Tab Console**: `HOME` (cinematic dock + Live TV pill), `CINEMA` (Streaming + Media Players), and `APPS` (frosted-glass category sidebar + 4-column grid).
- **60 FPS Smoothness on Low-RAM TVs**:
  - Background-threaded `MediaPlayer` lifecycle with 320 ms debounce on tab switches so D-pad navigation never stalls.
  - Pre-cached dual-layer `ImageView` poster crossfades + GPU-layered directional slide-fade tab transitions.
  - Strictly releases hardware video decoders on `onPause()` and uses static artwork on the `APPS` tab while scrolling.
  - Measured at **4.5% jank** via `dumpsys gfxinfo` during rapid tab switching on Android 12 TV.
- **Hot-Reloadable Custom Artwork & Video Backdrops (No APK Rebuild)**:
  - Drop custom `640×360` app cards (`cards/<packageName>.jpg`), per-app dynamic hero backdrops (`heroes/<packageName>.mp4` or `.jpg`), tab loops (`home.mp4`, `cinema.mp4`/`dragon.mp4`), static posters (`home.jpg`, `katana.jpg`), and ambient background music (`bgm.mp3`) into app-scoped storage (`/sdcard/Android/data/com.dinesh.oglauncher/files/`).
  - Scoped-storage native on Android 12+ — survives reboots with zero permission loss.
- **Long-Press App Options Modal**: Press and hold `OK` / `Select` on any card to Open, Pin/Unpin to Home Dock, open Android App Info, or hot-refresh custom artwork.
- **On-Screen Control Center**: Select the top-bar Settings or Wi-Fi icon for network status, volume, storage, memory and system-settings shortcuts.
- **Optional Native Remote Settings + OG Home**: Keep Google TV enabled and turn on the event-only OG Home Redirect service. Home redirects to OG, while the remote Settings key opens Google's original dashboard. The service has no key-filtering or screen-content-reading capability and needs no secure-settings grant.
- **Power on to one input**: Every cold boot and every wake shows the OG intro, then opens the input named in `power_on_input`, whichever app or input was used last. Pressing **Home** always returns to OG Launcher. Off by default.
- **A volume for each app**: OG and Live TV start at a set level. Every other app comes back at the level you left it. Louder is a short glide. Headphones and mute are left alone. Off by default (`per_app_volume`).
- **Sleep Timer & Night Mode**: In the Control Center. Night mode puts a warm dark layer over every app, always or from 10 PM.
- **Continue Watching**: A row on Home from Android's own Watch Next list. Only apps that share their progress appear.
- **OG Screensaver**: Slow scenes with a large clock. It dims at night.
- **Offline & Private**: No `INTERNET` permission, ads or analytics. The optional OG Home Redirect service sees which app is in front, for Home, volume and power-on. It does not read the screen or intercept keys.

---

## Quick Start

### Install the APK (no build)

You need ADB, and a TV with Android 8 or later and network debugging on. Download the APK from the
[latest release](https://github.com/dineshkrishna9999/og-tv-launcher/releases/latest), then run:

```bash
adb connect <tv-ip>:5555
adb -s <tv-ip>:5555 install og-tv-launcher-v1.0.apk
adb -s <tv-ip>:5555 shell am start -n com.dinesh.oglauncher/.MainActivity
```

To open OG with the **Home** button on Google TV, do [step 4](#4-keep-the-original-remote-settings-menu-optional).
The redirect does not support the older Android TV home screen (`com.google.android.tvlauncher`). On those TVs, open OG from its tile.

To change the settings for your TV, build the app with the steps below.

### 1. Prerequisites
- **JDK 17**
- **Android SDK** (Platform 34, Build-Tools 34.0.0)
- **ADB** (`android-platform-tools`) and USB/Network debugging enabled on your TV

### 2. Settings for Your TV (Optional)
The defaults are in `app/src/main/res/values/strings.xml` and `volume.xml`. To change one, put it in `app/src/release/res/values/my-tv.xml`. Git ignores that file.

```xml
<resources>
    <string name="live_tv_package">com.tcl.tv</string>
    <string name="power_on_input" translatable="false">com.tcl.tvinput/.TvPassThroughService/HW16</string>
    <bool name="per_app_volume">true</bool>
    <integer name="og_volume">20</integer>
    <integer name="live_tv_volume">60</integer>
</resources>
```

On the TCL G09, `HW15`, `HW16` and `HW17` are HDMI 1, 2 and 3. `adb shell dumpsys tv_input` lists the input ids of your TV. `boot_to_live_tv` opens the last used input instead of a fixed one. Power-on input, volume, sleep timer and night mode need the **OG Home Redirect** service from step 4.

### 3. Build & Install
```bash
./gradlew --no-daemon assembleRelease

adb connect <tv-ip>:5555
adb -s <tv-ip>:5555 install -r app/build/outputs/apk/release/app-release.apk
adb -s <tv-ip>:5555 shell cmd package set-home-activity com.dinesh.oglauncher/.MainActivity
```

Or run `./install-tv.sh <tv-ip>`. It also pushes your media, allows the Continue Watching row and sets the OG screensaver.

> **Safety tip:** Before disabling your stock Google TV / Android TV launcher, verify OG Launcher opens cleanly with the remote's **Home** button. Keep a fallback launcher installed or follow the safety rules in [docs/TCL-G09-DEBLOAT-NOTES.md](docs/TCL-G09-DEBLOAT-NOTES.md).

### 4. Keep the Original Remote Settings Menu (Optional)

On Google TV, disabling the stock launcher can also disable its remote Settings menu. To keep that menu and still land on OG when pressing Home:

1. Keep `com.google.android.apps.tv.launcherx` enabled, or restore it with:
   ```bash
   adb -s <tv-ip>:5555 shell pm enable --user 0 com.google.android.apps.tv.launcherx
   ```
2. In TV Settings > Accessibility, enable **OG Home Redirect (no key filtering)**. Leave experimental key-remapping helpers off; do not disable accessibility features someone needs.
3. Press Home, then the remote Settings button. Home should land on OG, while Settings opens Google's native dashboard. The on-screen OG Settings/Wi-Fi icons still open OG Control Center.

Google remains Android's system Home handler in this mode, and its Home screen may flash briefly before OG appears. The observer redirects only Google's Home activities, not its dashboard, voice results, other apps or HDMI. It also performs one invisible window refresh near boot so it can detect Home if it appeared before the service started.

Disable **OG Home Redirect** in Accessibility to return to Google Home. Force-stopping OG also disables the observer; open OG and re-enable the service in Accessibility if needed. No `WRITE_SECURE_SETTINGS` grant is required.

---

## Customizing Backdrops, App Cards & Music

All custom media lives in **app-scoped external storage** on the TV:
```text
/sdcard/Android/data/com.dinesh.oglauncher/files/
├── home.mp4          # Looping HOME backdrop (720p H.264, muted)
├── home.jpg          # Instant frame-1 poster for HOME
├── dragon.mp4        # Looping CINEMA backdrop (or cinema.mp4)
├── dragon.jpg        # Instant poster for CINEMA (or cinema.jpg)
├── katana.jpg        # Static APPS backdrop (or apps.jpg)
├── bgm.mp3           # Optional ambient BGM (auto-pauses when leaving Home)
├── cards/
│   ├── com.netflix.ninja.jpg
│   ├── com.google.android.youtube.tv.jpg
│   └── in.startv.hotstar.jpg
└── heroes/
    └── <packageName>.{mp4,jpg,png}   # Dynamic per-app hero backdrop on focus
```

### Convert Any GIF to a TV-Friendly 720p H.264 Loop
```bash
ffmpeg -y -i input.gif \
  -vf "scale=1280:720:force_original_aspect_ratio=increase,crop=1280:720,fps=24" \
  -c:v libx264 -profile:v main -level 3.1 -pix_fmt yuv420p -crf 23 -an -movflags +faststart \
  media/home.mp4

ffmpeg -y -i media/home.mp4 -frames:v 1 -q:v 3 media/home.jpg
```

### Push Media to the TV
```bash
./push-media.sh <tv-ip> ./media
```

Then long-press any app card on the TV and choose **Refresh Custom Artwork** (no APK rebuild required).

### Build the OG Scenes
`art/` has the original stills. `python3 build_media.py` turns them into looping videos, posters and app cards in `media/`. App logos are trademarks, so they are not in this repo. Put your own in `media/logos/`, or the cards show the app name.

---

## Architecture

| Class | Responsibility |
|---|---|
| `MainActivity.java` | 3-tab UI (`HOME`, `CINEMA`, `APPS`), directional slide-fade transitions, Long-Press modal, `BOOT_COUNT` / wake-to-Live-TV logic |
| `VideoBackdropView.java` | Dual-layer pre-cached poster crossfade + debounced background-thread `MediaPlayer` looping MP4 with strict `onPause()` release |
| `OgAssetStore.java` | LRU-cached asset discovery from app-scoped storage (`cards/`, `heroes/`, tab backdrops) with async preloading |
| `OgAudioEngine.java` | `SoundPool` UI SFX + optional looping `bgm.mp3` (auto-pauses when leaving Home) |
| `AppRepository.java` | Leanback + standard app discovery, curated dock priority, Pin/Unpin, Recent apps tracking |
| `AppCardAdapter.java` | Hardware-clipped 12 dp rounded 16:9 cards with 110 ms GPU-layered focus scale |
| `CategoryAdapter.java` | Glass sidebar category selector for `APPS` |
| `LaunchTransition.java`, `PowerOnIntro.java` | Card-to-app opening animation and the power-on logo |
| `ContinueWatching.java`, `ContinueAdapter.java` | Reads and shows Android's Watch Next list |
| `ControlCenter.java` | Slide-in panel: network, volume, sleep timer, night mode, storage and memory |
| `OgDreamService.java` | Screensaver |
| `StockHomeRedirectService.java` | Optional observer of the app in front; no key filtering or screen-content access. Hosts the four classes below |
| `AppVolume.java`, `PowerOnWatcher.java`, `SleepTimer.java`, `NightShade.java` | Volume for each app, power-on input, standby timer, night layer |
| `HomeProbeActivity.java` | Invisible, one-time boot window refresh for the Home observer |

---

## TCL G09 Debloat & Tuning Notes

See [docs/TCL-G09-DEBLOAT-NOTES.md](docs/TCL-G09-DEBLOAT-NOTES.md) for everything learned while debloating a TCL Smart TV Pro (G09, Android 12), including:
- Safe reversible debloating (`pm disable-user`, never `pm uninstall`)
- Why Android 12 Scoped Storage requires app-specific external storage
- The TCL G09 `InputKeyService` vs. native hold-to-ramp volume trade-off
- Closing ADB port 5555 afterwards for security

---

## Credits & License

- Debloating safety methodology and TCL G09 hardware notes informed by [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv).
- The scenes in `art/` were made with an AI image generator for this project.
- The [Outfit](https://github.com/Outfitio/Outfit-Fonts) font is under the [SIL Open Font License](FONT-LICENSE-OFL.txt).
- See also [Cheppandi](https://github.com/dineshkrishna9999/cheppandi), a Telugu voice helper for the TV.
- App names and logos in the screenshots belong to their owners. This is a fan-made project, not connected to them.
- Released under the [MIT License](LICENSE).
