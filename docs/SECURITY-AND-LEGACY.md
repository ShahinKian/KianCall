# Security and compatibility gates

## Baseline and scope
Upstream: EZcall MIT, e9e8751e325a8162c970346e4ebc64f74db143c1. The source is referenced by a pinned Git submodule. Run python3 tools/prepare.py to materialize the KianCall candidate under build/kian. Preserve upstream LICENSE and THIRD_PARTY.md. No production signing or public release yet. Independent iOS bundle ID is configured; signing and entitlements still need validation. Android Receiver is not a product target.

## Threat model and reviewed evidence
Only use on devices you own or administer with explicit informed consent of the SIM owner and receiver. Keep the foreground relay visible; require per-category sharing, authenticated pairing, and revocation. No hidden relay or bypass of Android permission prompts.
- Wire.kt uses ephemeral P-256 ECDH, QR-derived secret, HMAC proof, AES-GCM with directional keys and counters, and separate authenticated audio frames. PairKey.kt protects pairing secrets using Android Keystore. This is a limited source review, not a penetration test.
- QR exposure can compromise enrollment; verify physical presence, rotate credentials, revoke lost devices. Test wrong secrets, tampered packets, replay, disconnect, revocation and concurrent receiver access.
- SMS and cellular calls are NOT end-to-end encrypted from the remote correspondent: encryption covers the Sender/Receiver hop. Carrier and endpoints remain trust boundaries. OTPs and notifications are sensitive; minimize previews and local history, require device lock and test cache erasure.
- Upstream VoIP wakeup, diagnostic upload and release policy use upstream endpoints. Candidate disables the inspected automatic wakeup and report-upload functions, and upstream update lookups. Independent push requires a controlled service and user opt-in; iOS disconnected incoming-call wakeup is unavailable until configured. Audit all external links, endpoints, logs, backups, dependencies, and identities before release. Do not send SMS, contact or call content to a remote server.
- Upstream wireless debugging / Shizuku audio bridge has elevated privilege. Keep optional, visible and explicitly authorized; no root requirement. Audit loopback authentication, lifecycle and actual microphone/cellular audio support on devices. Do not distribute until audited.
- Require phone-side approval for sharing and internet; disallow unauthorized peers, retain only necessary data, use WPA2/WPA3 and strong unique hotspot passwords, stop sharing when no longer needed. No open proxy. Carrier tethering restrictions apply.

## Internet
Upstream already contains SenderNetworkControl, SenderWifiControl, and receiver network tools. Candidate adds a Sender settings entry opening the system wireless/tethering settings for owner-approved Wi-Fi hotspot fallback. User enables hotspot, Receiver joins through OS Wi-Fi settings; actual internet requires active data, permitted tethering and a reachable internet upstream. BLE handles control, not general internet data. Automatic privileged hotspot controls are not a release guarantee. Test connected receiver browsing, upstream loss, hotspot disabled, screen lock and unauthorized connection rejection. Do not circumvent device or carrier restrictions.

## Android 6/7 Sender (API 23/24/25)
Keep upstream Sender minSdk 26 and iOS Receiver deployment target 16 until validation; do not lower minSdk blindly. A separate legacy Sender module/flavor is planned. BLE peripheral advertising is available from API 21 on capable hardware. Android Keystore AES-GCM and runtime permissions are API 23; test actual providers. Android 6/7 lack API 26 notification channels/startForegroundService, java.util.Base64 and TelecomManager.answerRingingCall; newer dependencies may impose higher floors. Wireless debugging setup is API 30+ and upstream relayed SIM audio requires API 33+ supported hardware. Do not emulate unsupported privileged APIs or weaken cryptography. Implement API guards and compatible dependencies, permission handling, foreground notification and manual hotspot; test real devices for SMS, caller alerts, outgoing calls and contacts. Answer/reject only through a supported user-selected dialer API; no promise of relayed call audio. Disable unsupported functions and explain why. Unsupported or unpatched OS increases risk; no sensitive data until validation.

## Release gates
1. Android build, JVM tests and lint review; dependency audit.
2. API 23, 24, 25 compatibility design, emulator install and hardware BLE/SIM tests.
3. Modern Android Sender and physical iPhone pairing, consent, revocation and call/SMS transport test.
4. Hotspot/internet test with WPA2/WPA3, explicit owner consent, cost awareness.
5. Independent app IDs, iOS entitlements, branding, update/signing keys, privacy notices, endpoint inventory, security review. No upstream auto-update or push route.

## CI repair and role scope
Android SDK setup uses the pinned upstream setup-android action instead of assuming sdkmanager is on PATH. Only :app is included. iOS has a separate unsigned physical-device build workflow. Signing, provisioning and real-device validation are outstanding.
