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
- On the tested TCL G09 firmware, enabling a key-filtering accessibility helper broke held-volume repeats. Disabling the helper restored native volume handling; merely turning its filtering flag off was not sufficient in the real-remote check.
- A real-remote trace showed a 1.9-second Volume Down hold changing only one volume level. The helper received the Settings key (`KEYCODE_NOTIFICATION`, 83), but **no volume key callbacks**. Moving the helper to another process or adding a repeat timer inside it cannot repair events it never receives.
- **Unfiltered baseline:** Removing the experimental key helper restored volume. The top-bar Settings or Wi-Fi icon opens OG Control Center without any helper. Disable experimental key-remapping helpers through Accessibility settings; do not clear unrelated accessibility services that someone needs.
- After removing the helper, a real-remote capture showed five volume levels during a 0.89-second hold and three during a 0.60-second hold. Smooth volume was also confirmed by the person using the remote.
- The physical Settings key invokes `android.app.action.TOGGLE_NOTIFICATION_HANDLER_PANEL`, handled by `com.google.android.apps.tv.launcherx/.dashboard.DashboardHandler`. Disabling the Google TV package also disables this panel.
- Re-enabling that package restored its panel, but this firmware resolved Home to Google's higher-priority activity even after `cmd package set-home-activity` saved OG as preferred. Disabling only Google's Home component was refused by the TV. No protection was bypassed.
- **Combined approach:** CleanYourTV documents `stock_home_redirect` with `key_filter: false` in [its troubleshooting guide](https://github.com/Gathin23/cleanyourtv/blob/main/docs/TROUBLESHOOTING.md#a-key-helper-is-bound-and-a-held-remote-button-stopped-repeating) and [Sony VU3 example](https://github.com/Gathin23/cleanyourtv/blob/main/examples/sony-bravia-vu3/README.md). OG's `StockHomeRedirectService` adapts this as a window-only observer with **no key-filtering capability at all** (`capabilities=0`). Google TV stays enabled; only its Home activities redirect to OG. Its native dashboard remains available, while OG's on-screen icons retain OG Control Center.
- No `WRITE_SECURE_SETTINGS` permission is requested. Google remains the system Home handler, so a brief Google Home flash is possible. The service is opt-in through Accessibility, does not read screen contents and does not intercept volume, app buttons or Settings.
- **Verified on this G09 after reboot:** Live TV/HDMI opened at boot; the real Home button returned to OG; the real Settings button opened the original dashboard; held volume remained smooth. The observer stayed bound with `capabilities=0` and `InputFilterEnabled: false`. The post-reboot capture recorded five volume levels in 0.84 seconds and four in 0.74 seconds. This is one TV/session, not a guarantee for other firmware.

To return to Google Home later, disable **OG Home Redirect (no key filtering)** in Accessibility. If the stock package had previously been disabled, keep a working launcher installed and restore it:

```bash
adb -s <tv-ip>:5555 shell pm enable --user 0 com.google.android.apps.tv.launcherx
adb -s <tv-ip>:5555 shell cmd package set-home-activity --user 0 com.google.android.apps.tv.launcherx/.home.HomeActivity
adb -s <tv-ip>:5555 shell input keyevent HOME
```

### C. Boot & Wake Directly to Live TV / HDMI (Set-Top Box)
- When replacing the stock launcher, the TV boots to your Home launcher by default instead of your HDMI set-top box (`com.tcl.tv`).
- **Fix:** Track `Settings.Global.BOOT_COUNT` in `SharedPreferences` and launch `live_tv_package` (`com.tcl.tv`) once on the first `onResume()` of each new boot — plus handle `ACTION_SCREEN_OFF` → `ACTION_SCREEN_ON` wake-from-standby. Pressing the remote's **Home** button always returns to and stays on OG Launcher.

### D. 60 FPS Smoothness on 2 GB RAM TVs
- Avoid calling `MediaPlayer.stop()` / `release()` / `prepare()` synchronously on the UI thread during tab switches — offload all video lifecycle work to a single-thread `ExecutorService` with a 320 ms debounce.
- Pre-decode static tab posters (`RGB_565`, 1280×720) into an `LruCache` off the UI thread so tab switches crossfade instantly before video playback begins.
- Keep heavy scroll views (`APPS` grid) on static backgrounds with zero active video decoders.
- Disable `RecyclerView` item animators (`setItemAnimator(null)`) and use `ViewOutlineProvider` for hardware-accelerated rounded corners.
