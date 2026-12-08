# Physical-device acceptance checklist

This is a release candidate, not an assertion that the following tests have passed.

## Install
- Download the debug APK artifacts from the successful Android Sender and Legacy workflows. Verify SHA256SUMS.
- Use modern Sender on Android 8+; Legacy only on API 23–25. Do not install an unsigned IPA on iPhone; use a signed development build or internal TestFlight.
- Keep Android SIM and carrier service active. Pair only owner-controlled devices; grant permissions and configure the optional audio/network helper explicitly.

## Acceptance matrix
Record device model, OS, commit, result and reproduction steps without phone numbers, message contents or QR secrets.
- Pair and authenticate; reject incorrect QR and unpaired commands. Stop/revoke; verify no further commands succeed.
- Outgoing call from in-app iPhone keypad; verify Android SIM and call state. Incoming call, answer, decline, hang up; verify Android local controls remain available. Never use emergency numbers for tests.
- Modern two-way audio: verify both directions, mute, route changes, disconnect, reconnect and fallback. Require compatible hardware and authorized helper. Legacy: handset audio only; do not mark two-way audio as passed.
- Send/receive SMS, multipart and non-Latin text, reconnect history, duplicate command, failure without automatic retry.
- Modern network: opt in, configure helper, enable/disable hotspot and mobile data, verify iPhone actual Internet separately; revoke and check that controls stop. Legacy uses manual hotspot.
- Screen lock, background, Bluetooth interruption, Android process stop, iPhone force quit/reopen. Local-only builds do not provide disconnected push wake.
- Verify app icon, Persian/English layout, large text, permissions and privacy of notifications.
- Only publish after documented device results, signing checks and security review.
