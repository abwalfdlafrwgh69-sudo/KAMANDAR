# KAMANDAR V4 QA Checklist

- [ ] Install on Android 8+ and confirm portrait orientation.
- [ ] Confirm every visible UI string is English.
- [ ] Confirm dashboard metrics use N/A when a value is unavailable.
- [ ] Confirm display refresh is not labelled as game FPS.
- [ ] Confirm network results are labelled Cloudflare TCP probe, not game-server ping.
- [ ] With Magisk available, grant root only when checking/applying density.
- [ ] Apply a display density between 300 and 1000 and verify the UI remains usable.
- [ ] Restore captured density and verify the prior override/default is restored.
- [ ] Deny root and verify the app remains usable.
- [ ] Start a monitoring session and verify the persistent notification contains a stop action.
- [ ] Stop the session from the notification and verify local history updates.
- [ ] Verify Focus Mode does not force-stop or alter other apps.
- [ ] Verify no CPU/GPU governor, thermal, routing, game-file, or anti-cheat settings are changed.
- [ ] Verify session history and sample metrics survive app restart.
- [ ] Run on the target Galaxy device and inspect thermal, permission and background-service behavior.
