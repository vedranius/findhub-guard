# FindHub Guard

A standalone Android app that tracks your **Google Find Hub** tags, geofences them (radius on a map), and sends notifications when a tag leaves or enters a zone — **without a Raspberry Pi or Termux**. The engine (GoogleFindMyTools) runs *inside* the app via [Chaquopy](https://chaquo.com/chaquopy/) (Python on Android).

> **Direct Paw to Paw bridge:** open **Paw to Paw** in the app, enter the pairing code from Paw to Paw (Tracking → Connect FindHub Guard), and all tags on your Google account are listed; in Paw to Paw you assign the tags to your dogs. FindHub Guard keeps running in the background and sends fresh locations for the selected tags only — no manual links.
>
> **Latest APK:** [FindHubGuard-latest.apk](https://github.com/vedranius/findhub-guard/releases/latest) (automatically built from `main`).

## Features

- **Location tracking**: Query Google's Find My Device network for your tag's GPS position
- **Sound-based finder**: Ring the tag and use your phone's microphone with a bandpass filter (1–2 kHz) + AGC to find it by sound. Record a sample for Shazam-like cross-correlation matching
- **Geofencing**: Define safe and no-go zones (circle or polygon). Get notified when a tag leaves or enters a zone
- **Background Guard**: Foreground service monitors geofences at your chosen interval (1–360 min)
- **Live mode**: Auto-refresh tracker location every 45 seconds
- **BLE proximity**: Detect nearby Google tags via Bluetooth (Eddystone UUID + Google manufacturer data)
- **Tracker icons**: Assign built-in or custom icons to each tracker for quick visual identification
- **Timeline**: View movement history on a map with period filtering
- **Leash alarm**: Alert when a tag is farther than X meters from your phone
- **Bilingual**: Croatian and English (switchable in-app)
- **Dark mode**: Full Material 3 dark theme support

## Honest Limitations

> **Read this before investing time:**

- **No direction arrow (like Apple)**: Google tags have no UWB chip, so a directional indicator is impossible. The app uses sound intensity and BLE RSSI as rough proximity hints.
- **Rate-limited location refresh**: Google heavily limits how often you can get a fresh location — often only every few hours per tag. The app's interval is an upper bound, not a guarantee.
- **Battery level not exposed**: Google's API does not provide tag battery information.
- **Unofficial protocols**: This app uses reverse-engineered Google protocols that may break when Google changes them (requiring a GoogleFindMyTools update).
- **BLE proximity is limited**: Google tags rotate their Bluetooth addresses for privacy, so your specific tag cannot be reliably distinguished from other BLE devices nearby.
- **Works only with your own tags** on your own Google account.

## Build (GitHub Actions)

1. Put the entire `findhub-guard-app/` directory in a GitHub repo (branch `main`).
2. The workflow `.github/workflows/android.yml` runs automatically (or manually via *Actions → Build APK → Run workflow*). It:
   - clones GoogleFindMyTools into `app/src/main/python/GoogleFindMyTools`,
   - patches `undetected-chromedriver` import to be optional (not needed on-device),
   - builds `assembleDebug` and publishes the APK as an artifact.
3. Download the APK from *Actions → (run) → Artifacts → findhub-guard-debug-apk* and install it (allow "install from unknown sources").

### If a build fails on a Python package
Most often `cryptography` or `pycryptodomex` — Chaquopy requires a version available in its repository. Open <https://chaquo.com/pypi-13.1/>, find the available version, and pin it in `app/build.gradle`, e.g. `install "cryptography==42.0.5"`. If you need help, share the CI log error.

## Usage

1. Open the app → sign in with your Google account (two WebView steps).
2. On the map, select a tag, set the **radius** and **interval**, then tap **Save** (schedules background monitoring).
3. **Check now** queries the network immediately. When a tag leaves a zone, you get an Android notification with location, distance, and a map link.
4. Use **Ring** to make the tag beep, **Sound** to find it by microphone, **Navigate** to open Google Maps directions, **Live** for real-time tracking.
5. Enable **Guard** for continuous background geofence monitoring.

## How Login Works (Technical)

- **Step 1 — `oauth_token`**: WebView opens `accounts.google.com/EmbeddedSetup`; after login, the `oauth_token` cookie is exchanged (via `gpsoauth`) for an AAS master token.
- **Step 2 — E2EE key**: WebView opens Google's *security-domain* page; a native `window.mm` bridge (`addJavascriptInterface`) captures the vault shared key when the page calls `setVaultSharedKeys(...)`.

Tokens and keys are stored in the app's private `secrets.json` file.

## Reliability

Android kills background processes. For stable monitoring, disable battery optimization for the app. WorkManager minimum is 15 min (which matches Google's rate limit anyway). Most reliable: an old phone left plugged in.

## Project Structure

```
app/src/main/python/          # Python running inside the app
  app_bridge.py               #   Kotlin bridge (init/login/list/run_check)
  findhub_guard/              #   geofence, store, finder, notifier
  GoogleFindMyTools/          #   (cloned by CI)
app/src/main/java/com/findhubguard/
  App.kt                      #   Application class
  LoginActivity.kt            #   2-step Google WebView login
  MainActivity.kt             #   Map, zones, tracker management
  SoundFinderActivity.kt      #   Microphone-based tag finder
  TimelineActivity.kt         #   Movement history on map
  LogActivity.kt              #   Event log + overview
  TrackerSettingsActivity.kt  #   Per-tracker settings + icon picker
  HelpActivity.kt             #   Help screen
  AccountActivity.kt          #   Account info
  BleScanner.kt               #   BLE proximity scanner
  MonitorService.kt           #   Foreground geofence service
  CheckWorker.kt              #   WorkManager backup
  TrackerIconHelper.kt        #   Icon loading utility
  Prefs.kt                    #   SharedPreferences wrapper
  Notifications.kt            #   Notification channels + events
  Loc.kt                      #   GPS location helper
  CrashLog.kt                 #   Error logging
.github/workflows/android.yml # CI/CD pipeline
```

## License

This project uses GoogleFindMyTools (unofficial) and is not affiliated with Google.
