# KAMANDAR V2 — QA Checklist

## Build checks
- [ ] Gradle 8.9 configuration succeeds.
- [ ] Android SDK Platform 35 and Build Tools 34.0.0 installed.
- [ ] testDebugUnitTest succeeds (or explicitly report no unit tests configured).
- [ ] assembleDebug succeeds and APK artifact is uploaded.

## Device checks
- [ ] App launches on Android 8.0+.
- [ ] UI displays in RTL and all five bottom navigation items work.
- [ ] Home metrics update and show N/A when data is unavailable.
- [ ] Device tab displays the same metric values as Home.
- [ ] LOW LOAD / BALANCED / LIVE selection persists after relaunch.
- [ ] Network test performs five attempts and reports min/median/max/failures.
- [ ] Network page clearly says this is not Free Fire server ping.
- [ ] Game selection excludes Free Fire MAX and launches the chosen app.
- [ ] Touch Lab counts taps and simultaneous contacts; reset works.
- [ ] Session start/stop and latest local report work.
- [ ] Closing the app mid-session creates an interrupted-session report.
- [ ] Clear report removes the locally saved report.
- [ ] App works without Root; no elevated permission request is required.

## Safety and privacy
- [ ] No game files, process memory, or protected game settings are changed.
- [ ] No macro, automation, injection, anti-cheat bypass, or overlay is introduced.
- [ ] No FPS/GPU value is fabricated.
- [ ] No telemetry or third-party analytics endpoint is contacted.
- [ ] Manual network test is the only feature using Internet access.
