# TCL Smart TV Pro (G09, Android 12) — Debloat & Launcher Engineering Notes

A concise record of the setup, safe debloat workflow, and real-world Android 12 TV lessons learned while tuning a **TCL Smart TV Pro (`G09`, `G09_4K_GB`, Android 12 / SDK 31, firmware `STT2.230203.001.AS24`)** using [CleanYourTV](https://github.com/Gathin23/cleanyourtv) and **OG TV Launcher**.

---

## 1. Golden Safety Rules

1. **Always disable, never uninstall**: Use `pm disable-user --user 0 <pkg>` (fully reversible via `pm enable <pkg>`). Never run `pm uninstall`, never root, never flash.
2. **Back up before changing anything**: Save installed packages (`pm list packages`), disabled packages (`pm list packages -d`), `getprop`, and settings before disabling a single package.
3. **Never disable Android core or TV essentials**:
   - Keep `com.tcl.tv` (Live TV / HDMI input switcher), remote/Bluetooth pairing, on-screen keyboard, Play Store, Play Services, `com.android.tv.settings`, `com.android.systemui`, permission controller, package installer, and core providers enabled.
4. **Home guard**: Never disable `com.google.android.apps.tv.launcherx` until your replacement launcher is installed, set as Home (`cmd package set-home-activity`), and confirmed focused. On Google TV, check `dumpsys wifi | grep -o 'cname=[^ ]*'` before disabling `com.google.android.tungsten.setupwraith` so you don't drop saved Wi-Fi.
5. **Close ADB afterwards**: Port `5555` is plaintext on your LAN. Once setup is complete, turn off **USB debugging** and **Network debugging**, revoke ADB authorizations, reboot, and confirm port `5555` is closed.

---

## 2. Key Technical Lessons Learned

### A. Android 12 Scoped Storage & Reboot Persistence
- Storing custom backdrops/cards in `/sdcard/OGLauncher/` worked immediately after `adb push` during a live session, **but failed after a cold reboot** because Android 12 Scoped Storage restricts cross-UID reads on arbitrary `/sdcard/` directories at early boot.
- **Fix:** Store all custom assets in **app-scoped external storage** (`/sdcard/Android/data/com.dinesh.oglauncher/files/`), which requires zero runtime permissions and is always readable on cold boot. Also add a self-healing check in `MainActivity.onResume()` if external storage mounts slightly after `onCreate()`.

### B. TCL G09 Volume Auto-Repeat vs. Accessibility Key Helpers
- On TCL G09 Android 12, **any bound Accessibility Service with `CAPABILITY_CAN_FILTER_KEY_EVENTS` (`capabilities=8`)** (such as `InputKeyService` for remapping dedicated Netflix/YouTube/Prime remote buttons) causes Android's input dispatcher to drop held volume key repeats — holding Volume Up/Down moves only one step per press.
- **Resolution:**
  - For **100% native smooth hold-to-ramp volume**, keep `enabled_accessibility_services` empty (`accessibility_enabled 0`):
    ```bash
    adb shell "settings put secure enabled_accessibility_services ''; settings put secure accessibility_enabled 0"
    ```
  - Trade-off: Dedicated vendor shortcut buttons (Netflix/YouTube/Prime) on the physical remote won't fire while stock `launcherx` is disabled and no key-filtering service is bound, so keep your favorite apps pinned to the Home dock.

### C. Boot & Wake Directly to Live TV / HDMI (Set-Top Box)
- When replacing the stock launcher, the TV boots to your Home launcher by default instead of your HDMI set-top box (`com.tcl.tv`).
- **Fix:** Track `Settings.Global.BOOT_COUNT` in `SharedPreferences` and launch `live_tv_package` (`com.tcl.tv`) once on the first `onResume()` of each new boot — plus handle `ACTION_SCREEN_OFF` → `ACTION_SCREEN_ON` wake-from-standby. Pressing the remote's **Home** button always returns to and stays on OG Launcher.

### D. 60 FPS Smoothness on 2 GB RAM TVs
- Avoid calling `MediaPlayer.stop()` / `release()` / `prepare()` synchronously on the UI thread during tab switches — offload all video lifecycle work to a single-thread `ExecutorService` with a 320 ms debounce.
- Pre-decode static tab posters (`RGB_565`, 1280×720) into an `LruCache` off the UI thread so tab switches crossfade instantly before video playback begins.
- Keep heavy scroll views (`APPS` grid) on static backgrounds with zero active video decoders.
- Disable `RecyclerView` item animators (`setItemAnimator(null)`) and use `ViewOutlineProvider` for hardware-accelerated rounded corners.
