# FindHub Guard v1.5.3-Mimo

## Release build (non-debuggable) to avoid Play Protect "App blocked"
- CI now builds `assembleRelease` instead of `assembleDebug`: the APK is no longer debuggable, is signed with the release key (`signingConfigs.stable`) and is the proper APK for installing/updating.
- Features are identical to v1.5.2 (Paw to Paw bridge, exact last location time, Open in Find Hub, mirrored Find Hub notifications, redesign).
- If Samsung Auto Blocker or Google Play Protect still shows "App blocked" for any sideloaded APK: allow install from this source / Auto Blocker off momentarily or Play Protect "Install anyway"; see app instructions.

---

# FindHub Guard v1.5.2-Mimo

## New: Open in Find Hub
- New button **Open in Find Hub** on the main screen opens the Google Find Hub app on the same phone and Google account (falls back to the Find Hub web page if the app is not installed). Also available in Paw to Paw on the FindHub Guard card.

## New: Mirror Find Hub notifications to Paw to Paw
- Optional **Find Hub notifications** section on the Paw to Paw screen of FindHub Guard: open notification access settings and enable FindHub Guard.
- Alerts posted by the Google Find Hub app (for example, a tag left behind or seen) are read with a NotificationListenerService, queued offline, and shown in Paw to Paw on the FindHub Guard card as "Find Hub notifications".
- Only notification title and text are forwarded (never location data from the notification); locations still come directly from the Google network through the bridge.

---

# FindHub Guard v1.5.1-Mimo

## Fixed: "Check now" gave no feedback when Google returned no location
- Clicking **Check now** now keeps the last location/time visible, disables the button, shows "Checking… (up to 45 s)" in the Last check line and reports the real result via toast and the Last check line:
  - Google has no newer location for this tag yet (network hasn't seen it / refresh rate-limited),
  - tag not found on the Google account,
  - Google returned only an approximate place without coordinates,
  - Google query / sign-in error (message shown, sign in again in Account).
- Tracker lookup now also falls back to the stored device id (`canonic_id`) when the Google device list is temporarily unavailable.
- Locate timeout increased to 45 s (wake lock 180 s for background cycles).
- If only a cached location is available, the screen shows the exact last real update time and explains that Google has no newer location yet.

---

# FindHub Guard v1.5.0-Mimo

## New: Direct Paw to Paw connection
- New **Paw to Paw** screen: enter the pairing code from Paw to Paw (Tracking → Connect FindHub Guard) and FindHub Guard links directly to your household — no more manual share links or OsmAnd URLs.
- The app sends the list of all Find Hub tags on the Google account to Paw to Paw; you choose in Paw to Paw which tags belong to which dog, and only those tags are located and forwarded in the background.
- Persistent offline queue + automatic retry: fresh locations are queued and sent when the internet is available; duplicate reports are skipped.
- Bridge token is stored only in the app's private storage; Google account tokens and decryption keys never leave the device.

## Exact last real location update
- The main screen always shows **Location last updated: exact date and time (with seconds)** and the relative age (e.g. "2 h 15 min ago"), taken from the real Google report time — it is never replaced by "locating", "loading" or "trying to connect" messages.
- The last check time is shown separately; background Guard updates refresh the location and age automatically while the app is open (checked every 15 seconds) and even when it was in the background.
- If Google has no newer report yet, the previous real update time stays visible until a newer location actually arrives.

## Redesigned UI
- New Material 3 look: cleaner toolbar with subtitle, rounded search bar, elevated control sheet, prominent tracker card with exact update time, refreshed buttons and cards, new palette tuning and shapes.
- Version footer is tappable and opens the latest GitHub release; every push to `main` now publishes `FindHubGuard-latest.apk` on the **latest** release (plus a build artifact) so updating is one download away.

---

# FindHub Guard v1.4.6-Mimo

## Fixed: Crash when selecting tracker
- `JSONException: No value for lat` crash when selecting a tracker that has polygon zones (which don't have `lat`/`lon` fields)
- Now safely handles both circle zones (`lat`/`lon`) and polygon zones (`poly` array)

## New: Loading Indicators
- All async operations now show descriptive loading text so the user knows the app is working:
  - "Loading trackers…" when the tracker list is being fetched
  - "Loading timeline…" when timeline data is being fetched
  - "Loading overview…" / "Loading event log…" on the Log screen
- Loading indicators appear in both English and Croatian

---

# FindHub Guard v1.4.5-Mimo

## Fixed: Icon Picker Grid
- Icon cells are now 72dp (were 120 raw pixels — invisible on high-density screens)
- Reduced padding from 16dp to 8dp so icons fill the cell
- Changed grid from 4 columns to 3 columns for better visibility

## Fixed: Custom Icon Crop Crash
- Crop result now reads from the temp file (not `result.data.data` which was null)
- Added null-safety to `cropToSquare` — handles zero-size bitmaps gracefully
- Temp file is deleted after successful crop

## Fixed: Sound Finder Detection (3 root causes)
- **Cross-correlation now compares matching signals**: `corrWindow` stores bandpass-filtered audio (was storing pre-filter AGC signal, making template comparison fail)
- **Two-pass cross-correlation**: coarse scan (n/16 step) finds approximate region, then fine scan (step=1) refines to sample-accurate alignment — dramatically improves detection reliability
- **Energy normalization fixed**: `energyFactor` now normalizes to `rollingMax` (was using hardcoded `envelope/100` which always saturated at 1.0)

## New: Timeline Custom Date Range
- Added "Custom range…" option to the timeline period spinner
- Shows start date picker, then end date picker (DatePickerDialog)
- Custom range persists until changed

## Improved: Timeline Pagination
- Replaced hardcoded 200-entry cap with paginated rendering (100 per page)
- "Load more…" button loads the next page of entries
- No data is hidden — all entries are accessible

## Improved: Log History Limit
- Increased event log from 200 to 5000 entries

## New: API Reference
- Added `API_REFERENCE.md` with complete Google Find Hub API documentation
- Covers official FMDN spec, reverse-engineered Nova/Spot APIs, data capabilities, and limitations

---

# FindHub Guard v1.4.4-Mimo

## New: Tracker Icons
- Assign a custom icon to each tracker for quick visual identification
- 12 built-in icons: default, camera, wallet, backpack, bag, dog, cat, car, bicycle, laptop, keys, tag
- Upload your own photo with built-in crop & zoom (square crop, 256×256 output)
- Icons appear in the tracker list, spinner dropdown, and sound finder screen
- Choose icons from Settings → "Change icon" button

## Improved: Sound Finder Sensitivity
- Shifted bandpass filter center from 3000 Hz to **1500 Hz** (matching actual tracker beep frequency ~1–2 kHz)
- Narrowed bandwidth from 3000 Hz to **1000 Hz** for better ambient noise rejection
- Added **automatic gain control (AGC)** to normalize quiet environments — boosts weak signals
- Increased energy multiplier from 3000× to **8000×** for better distant-beep detection
- Slower rolling baseline decay (0.998 vs 0.993) for improved far-field sensitivity
- Lowered baseline floor from 20.0 to **5.0** to allow detection of quieter sounds
- Larger cross-correlation window: **500ms** (8000 samples) vs 250ms for better pattern matching
- Finer cross-correlation step: **n/16** vs n/8 for more precise alignment
- Sample recording now uses bandpass filter to isolate the beep before pattern extraction

## Updated: Help Screen
- New **BLE proximity** section explaining how Bluetooth scanning works and what the permissions do
- New **Tracker Icons** section
- Updated Sound Finder documentation with AGC and filter details
- Updated Settings section to mention tracker icons

## Updated: Documentation
- Full English README (replaced Croatian)
- Comprehensive English release notes covering v1.4.0–v1.4.4

---

# FindHub Guard v1.4.3-Mimo

## Fixed
- Restored missing `kotlin.math.sin`/`cos` imports in SoundFinderActivity that caused build failure

---

# FindHub Guard v1.4.2-Mimo

## Fixed
- **Timeline crash**: NullPointerException when `map.repository` was null before layout
- **Polygon zone save**: button now correctly calls `finishDrawZone()` instead of `cancelDrawZone()`
- **Polygon zone load**: handles missing `radius_m` field with `optDouble` fallback

## New
- **Polygon zone type picker dialog**: choose between Circle (radius) and Polygon (draw on map)
- Long-press the "Add zone" button to cancel polygon drawing

---

# FindHub Guard v1.4.1-Mimo

## New: Sound-based Tag Finder
- Opens a screen where the tracker beeps and the phone microphone listens
- Bandpass filter (1.5–4.5 kHz) isolates the beep from ambient noise
- Large circular progress meter shows warmer/colder as you approach
- **Record sample**: tap while the tracker beeps to record the pattern; the app uses Shazam-like cross-correlation for better accuracy
- GPS distance to tracker displayed

## Improved: Compact Action Buttons
- Icon-over-label layout for Ring, Navigate, Sound, Live, Guard buttons
- Labels shortened to prevent ugly text wrapping
- Buttons fit neatly in one row each

## New: BLE Proximity Scanning
- Detects nearby Google Find My tags via Bluetooth (Eddystone UUID 0xFEAA + Google manufacturer data 0x0157)
- Shows RSSI signal strength as percentage and approximate distance
- Note: detection is limited due to Google's rotating Bluetooth addresses

## New: Polygon Zone Drawing
- Draw custom polygon shapes on the map for geofencing
- Tap to add points, tap "Done" to save, long-press to cancel
- Works alongside circular radius zones

## New: Help Screen
- Detailed help explaining every button and feature
- Accessed via ? button in the toolbar
- Covers: Check now, Ring, Navigate, Sound, Live, Guard, Zones, Interval, Save, Timeline, Log, Settings, Limitations

## Also
- New microphone permission (only requested when entering the sound finder screen)
- Bluetooth permissions added for BLE scanning (Android 12+)
