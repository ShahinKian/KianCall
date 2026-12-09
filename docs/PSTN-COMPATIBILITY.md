# PSTN audio compatibility
This change adds read-only API discovery and corrects network-only helper status. It does not implement a new legacy audio backend.

The existing helper requires the Android 13 call interception API pair. Reflection detects whether both APIs and the eligibility query exist, and the platform must report interception support. The Android 13 gate is intentionally retained until another backend is validated. Even a candidate needs a real call, route activation and remote-party microphone/playback tests.

For Android 8–12, authorized USB ADB, Shizuku (where supported), or root may be used for diagnostics, not as evidence that modem injection works. For Android 6–7, the independent Legacy sender currently has no privileged audio helper. Device-specific HAL or external HFP bridge research requires a specific test handset and consent; no generic APK-only two-way route is known.

Record API level, model, method, eligibility reason, real downlink and real uplink results. Never include phone numbers, audio recordings or pairing tokens in public reports.

## Experimental direct modem backend (API 26–32)
The new LegacyTelephonyAudio class opens VOICE_DOWNLINK and a PCM AudioTrack with explicit modem endpoints, probes with silence, rejects unknown or non-modem actual routes, and releases both streams on failure. It is intentionally not connected to the production relay, because preferred routing cannot guarantee modem injection and a route can change between checks. No change to production behavior or Legacy API 23–25. The first target handset must be tested with owner consent and a consenting remote party; validate actual speech in both directions, routing loss, mute, hangup and cleanup before activation. Do not copy external project code or alter ALSA mixer settings generically.

Research references (reported results, not KianCall verification):
- https://github.com/sparkcyf/android-voice-sip-agent — some Android 12 devices reportedly support direct telephony with authorized helper; vendor-dependent.
- https://github.com/OriginStackHQ/GSM2SIP — device-specific HAL/DSP paths, current APK API 31+.
- https://github.com/UserJoo9/Trrn — external ESP32 HFP + USB path reportedly works on a tested handset; no universal guarantee, separate hardware project.

## Local route probe
On Android 8–12, restart the authorized helper (bridge protocol 47) from Audio > Setup methods. Establish a non-emergency test call with a consenting participant on the handset, then choose Experimental modem route test and confirm the warning. The helper uses only a 16 kHz silence prime, never reads PCM, never returns call data, releases both streams, and rejects an active media relay. The OS may briefly interrupt handset audio. A candidate result only indicates both routes were reported active; audible uplink and downlink still need separate device validation. The production relay and API 23–25 remain unchanged. No remote command triggers the probe.

## Experimental live Direct Telephony (bridge 48)
API 30–32 only. The local modem probe now uses the existing 48 kHz Opus/PCM rate on these versions. After a successful probe with the relay stopped, the owner can explicitly arm a process-local experimental session. End the probe call, then start the relay and place a separate non-emergency test call from the paired iPhone with a consenting participant. The authenticated loopback helper uses an explicit direct-start command and transfers validated modem streams to the existing encrypted audio pipeline. No automatic redirection, handset mute or route retry is enabled for this path. Stop the relay to disarm; the opt-in is not persisted. Strict actual modem route checks apply before transmitting each frame. If a route fails, existing handset fallback remains. Real device speech is unverified. A 48 kHz rejection remains unsupported until resampling is implemented and tested. API 26–29 remain probe-only, API 23–25 unchanged. The previous standalone PCM prototype was not merged: the existing relay already handles packet framing, queues, and encryption.

## Multi-rate direct relay (bridge 49)
For API 30–32 the local probe and each explicitly armed live direct attempt select a supported modem format in order 48, 16, 8 kHz. Each unsuccessful format releases both streams. Permission denial and interruption are not retried. The transport remains mono 48 kHz PCM/Opus; stateful FIR conversion is local to each direct direction and resets on discontinuity. Capture timing uses the actual AudioRecord rate. Existing route guards remain required. Native interception is unchanged except capture timing now follows the actual stream rate. Real handset and peer speech validation remain mandatory; API 26–29 remain probe-only. No automatic opt-in is added.
