# OG TV Launcher

A minimalist, ad-free, 60 FPS cinematic Android TV / Google TV launcher built in plain Java (~340 KB release APK, zero `INTERNET` permission, zero telemetry).

Designed and verified on a **TCL Smart TV Pro (G09, Android 12, 2 GB RAM)** alongside [CleanYourTV](https://github.com/Gathin23/cleanyourtv).

---

## Screenshots

### Home Screen (Custom Looping Backdrop + Dark-Noir App Cards)
![OG TV Launcher Home](docs/screenshots/home.png)

### Alternate Scene, Cinema, Apps & Long-Press Options
| Alternate Home Scene (Hot-Swappable) | Cinema Tab (Streaming + Media Players) |
|---|---|
| ![Alternate Home](docs/screenshots/home-noir.png) | ![Cinema](docs/screenshots/cinema.png) |

| Apps Library (Frosted Sidebar + 4-Col Grid) | Long-Press App Options Modal |
|---|---|
| ![Apps](docs/screenshots/apps.png) | ![Long Press Options](docs/screenshots/longpress-options.png) |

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
- **Boot & Wake to Live TV / HDMI**: Automatically opens your configured Live TV / HDMI input app (`live_tv_package` in `strings.xml`) once per cold boot (`BOOT_COUNT`) and on wake from standby, while pressing **Home** always returns to OG Launcher.
- **Offline & Private**: No `INTERNET` permission, ads or analytics. The optional Home redirect observes Google TV window changes only; it does not poll or intercept keys.

---

## Quick Start

### 1. Prerequisites
- **JDK 17**
- **Android SDK** (Platform 34, Build-Tools 34.0.0)
- **ADB** (`android-platform-tools`) and USB/Network debugging enabled on your TV

### 2. Configure Your Live TV / HDMI Package (Optional)
Edit `app/src/main/res/values/strings.xml`:

```xml
<string name="cta_live_tv">▶  LIVE TV / HDMI</string>
<string name="live_tv_package">com.tcl.tv</string>
<bool name="boot_to_live_tv">true</bool>
```

### 3. Build & Install
```bash
./gradlew --no-daemon assembleRelease

adb connect <tv-ip>:5555
adb -s <tv-ip>:5555 install -r app/build/outputs/apk/release/app-release.apk
adb -s <tv-ip>:5555 shell cmd package set-home-activity com.dinesh.oglauncher/.MainActivity
```

> **Safety tip:** Before disabling your stock Google TV / Android TV launcher, verify OG Launcher opens cleanly with the remote's **Home** button. Keep a fallback launcher installed or follow the safety rules in [docs/TCL-G09-DEBLOAT-NOTES.md](docs/TCL-G09-DEBLOAT-NOTES.md).

### 4. Keep the Original Remote Settings Menu (Optional)

On Google TV, disabling the stock launcher can also disable its remote Settings menu. To keep that menu and still land on OG when pressing Home:

1. Keep `com.google.android.apps.tv.launcherx` enabled, or restore it with:
   ```bash
   adb -s <tv-ip>:5555 shell pm enable --user 0 com.google.android.apps.tv.launcherx
   ```
2. In TV Settings > Accessibility, enable **OG Home Redirect (no key filtering)**. Leave experimental key-remapping helpers off; do not disable accessibility features someone needs.
3. Press Home, then the remote Settings button. Home should land on OG, while Settings opens Google's native dashboard. The on-screen OG Settings/Wi-Fi icons still open OG Control Center.

Google remains Android's system Home handler in this mode, and its Home screen may flash briefly before OG appears. The observer redirects only Google's Home activities, not its dashboard, other apps or HDMI. It also performs one invisible window refresh near boot so it can detect Home if it appeared before the service started.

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
| `StockHomeRedirectService.java` | Optional Google Home window observer; no key filtering or screen-content access |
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
- Released under the [MIT License](LICENSE).
