# KAMANDAR V4

A portrait-first, English-only Android system telemetry and gaming-session companion.

## Included modules
1. Display Density Controller (300–1000 UI density range; root required; saved-state restore).
2. Safe Gaming Performance Profile (tunes KAMANDAR's own sampling cadence only).
3. Modern black/red interface with lightweight entrance and press animations.
4. Portrait-first layout.
5. FPS / display panel (reports game FPS as unavailable unless a trustworthy source exists; display refresh is shown separately).
6. Game Focus Mode (reduces KAMANDAR's own work; never force-stops other apps).
7. Ultimate Gaming Session launcher with a visible foreground monitor notification.
8. Thermal Guard using Android thermal APIs and battery telemetry.
9. Network Diagnostics using seven TCP connection probes to Cloudflare 1.1.1.1:443 (not the Free Fire server).
10. Benchmark summary based on actual recorded session samples.
11. Balanced, Performance and Battery Saver profiles.
12. Restore Center for captured display-density state and session stop.
13. Local session history, stored on-device.

## Safety and platform limits
- No CPU/GPU overclocking, governor writes, thermal-limit bypass, kernel tuning, game-process inspection, game-file modification, macros, input automation, or anti-cheat bypass.
- Android controls thermal safeguards and background scheduling. The app does not force-stop other apps or critical services.
- Public Android APIs do not provide a reliable general-purpose way for this app to read another app's true rendered FPS. The UI therefore labels game FPS as unavailable and shows display refresh separately.
- The network probe measures a public endpoint, not Free Fire server ping. It is a connectivity diagnostic, not a promise of lower latency.
- Root is used only for the fixed `wm density` command. No arbitrary shell command entry exists. The original density override is saved before the first change.

## Build
GitHub Actions workflow: `.github/workflows/build-v4.yml`.
The workflow applies V3's monitoring/storage foundation and the V4 portrait UI, then runs unit tests and creates a Debug APK plus source archive.

## Device validation
The APK is a debug build. Install and validate on the target device before relying on it. Root behavior, Android 15 compatibility, foreground-service policy, thermal readings and device-specific telemetry require real-device acceptance testing.
