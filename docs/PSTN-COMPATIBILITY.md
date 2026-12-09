# PSTN audio compatibility
This change adds read-only API discovery and corrects network-only helper status. It does not implement a new legacy audio backend.

The existing helper requires the Android 13 call interception API pair. Reflection detects whether both APIs and the eligibility query exist, and the platform must report interception support. The Android 13 gate is intentionally retained until another backend is validated. Even a candidate needs a real call, route activation and remote-party microphone/playback tests.

For Android 8–12, authorized USB ADB, Shizuku (where supported), or root may be used for diagnostics, not as evidence that modem injection works. For Android 6–7, the independent Legacy sender currently has no privileged audio helper. Device-specific HAL or external HFP bridge research requires a specific test handset and consent; no generic APK-only two-way route is known.

Record API level, model, method, eligibility reason, real downlink and real uplink results. Never include phone numbers, audio recordings or pairing tokens in public reports.
