# KAMANDAR V3 — QA checklist

## Build and static checks
- [ ] Gradle 8.9 / JDK 17 / Android SDK 35 build.
- [ ] Unit-test task and assembleDebug pass.
- [ ] Manifest contains specialUse service declaration and matching permission.
- [ ] No QUERY_ALL_PACKAGES, accessibility, overlay, root or game-process permissions.

## Session lifecycle
- [ ] In-App mode samples only while the Activity is visible.
- [ ] In-App mode records pause/resume events and leaves timeline gaps.
- [ ] Foreground mode starts only from the visible Activity.
- [ ] Foreground service shows an ongoing notification with a working stop action.
- [ ] Notification stop completes the session and updates the Activity.
- [ ] Unexpected service termination marks the session INTERRUPTED.
- [ ] App restart does not silently restart a foreground monitor.

## Data correctness
- [ ] CPU shows N/A when /proc/stat is inaccessible or not yet sampled twice.
- [ ] RAM is labelled system-available RAM.
- [ ] Battery temperature is not labelled CPU/GPU temperature.
- [ ] Thermal Headroom is labelled as an index, not degrees or exact throttling prediction.
- [ ] Display refresh rate is explicitly distinguished from game FPS.
- [ ] Seven-probe TCP test reports min/median/p95/max/jitter/failures.
- [ ] Network test is not described as Free Fire server ping.
- [ ] Missing metrics remain null/N/A, not zero.

## Analytics and privacy
- [ ] SQLite saves sessions, samples and events.
- [ ] Charts render CPU, battery temperature and thermal index.
- [ ] Last-two-session comparison is deterministic.
- [ ] CSV export contains only session telemetry and timestamps.
- [ ] Clear-all action deletes local data only after confirmation.
- [ ] No remote analytics endpoint or game modification is present.

## UI and device
- [ ] Combat HUD animation stops when detached.
- [ ] COMBAT / STANDARD / REDUCED modes work.
- [ ] Bottom navigation and RTL layouts work on 360dp+ widths.
- [ ] Android 8–15 compatibility checked.
- [ ] Foreground notification permission denial blocks Foreground mode but leaves In-App mode available.
- [ ] Physical-device acceptance on Galaxy S24 Ultra completed before calling the release final.

## Store distribution caveat
- [ ] Special-use FGS justification reviewed in Play Console before Play distribution.
