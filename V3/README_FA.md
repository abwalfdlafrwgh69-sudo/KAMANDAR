# KAMANDAR V3.0.0 — Session Intelligence

V3 upgrades KAMANDAR from a screen-bound monitor to a local session analytics tool, while keeping Kotlin and Android Views.

## User-selected architecture
- Monitoring modes: In-App (samples only while KAMANDAR is visible) and Foreground Monitor (user-started visible foreground service with an ongoing notification and stop action).
- Analytics: local session history, time-series charts, last-two-session comparison, CSV text export.
- Architecture: Kotlin + Android Views, separated packages for data, monitoring, and UI components.

## V3 features
- Animated abstract Combat HUD with radar rings, scan sweep, angular accents and energy traces.
- Motion presets: COMBAT, STANDARD and REDUCED.
- Session database using SQLiteOpenHelper: sessions, metric samples and events.
- Foreground monitoring service with a persistent notification and a stop action.
- Device snapshots: system CPU load where /proc/stat is accessible, available system RAM, battery temperature, Android Thermal Status, Thermal Headroom forecast index, display refresh rate and network transport.
- Thermal Headroom sampled no faster than the session interval. This is a forecast index, not CPU/GPU temperature.
- Network test: seven manual TCP connection probes to 1.1.1.1:443, reporting min, median, p95, max, jitter and failures.
- Session charts for CPU, battery temperature and thermal forecast index.
- Compare the two latest sessions and export a session CSV as shareable text.
- Free Fire normal edition launcher selection; Free Fire MAX is excluded from automatic selection.

## Important limits
- A refresh rate in Hz is not in-game FPS.
- The TCP test is not a Free Fire game-server ping.
- System CPU load is not the game's process CPU usage.
- Battery temperature is not CPU or GPU temperature.
- GPU clocks and in-game FPS are not fabricated when there is no supported data source.
- In-App mode deliberately pauses sampling while KAMANDAR is not visible; the timeline therefore has gaps.
- Foreground mode is started only from a visible activity and keeps an ongoing notification with a stop control.
- The app does not alter game files, game memory, process state, protected settings, or Anti-Cheat. No macros, automated input, injection, or overlays are included.
- Session data is stored locally. No analytics backend or telemetry endpoint is configured.

## Android Foreground Service policy
V3 uses the specialUse foreground-service type because this session monitor is not a data-sync, media, location, camera, microphone, or connected-device task. Android 14+ requires the type permission and a manifest subtype explanation. Google Play reviews special-use declarations. A successful APK build does not imply Play approval. For distribution through Play, the use case must be reviewed against current Play Console policy before submission.

## Build
- applicationId: com.kamandar.app
- versionName: 3.0.0
- versionCode: 3
- minSdk: 26
- compileSdk / targetSdk: 35
- Android Gradle Plugin: 8.7.3
- Kotlin plugin: 2.0.21
- JDK: 17
- Gradle: 8.9
- Debug package suffix: .debug

## Performance design
- In-App mode samples at 2.5–5 seconds, depending on profile.
- Foreground service samples at the same profile interval on its worker thread.
- HUD animation stops when detached and can be set to REDUCED.
- SQLite writes occur in the foreground service worker for Foreground mode. No cloud synchronization is enabled.
