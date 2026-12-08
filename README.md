# KianCall
Owner-authorized local SIM relay derived from MIT-licensed [EZcall](https://github.com/ehsatn/EZcall). Only two product roles: **Android Sender** and **iOS Receiver**. Android Receiver is removed from the generated build. Upstream is pinned in a submodule; the overlay generates a candidate, not an approved release.

## Repository layout
- `android/`: modern Sender overlay and tests.
- `ios/`: Receiver overlay.
- `legacy/`: complete native Legacy module.
- `upstream/`: pinned shared EZcall baseline (MIT).
- `tools/`: materialization, branding and signing.

## Build
```sh
git clone --recurse-submodules https://github.com/ShahinKian/KianCall.git
cd KianCall
python3 tools/prepare.py
cd build/kian/android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```
JDK 21 and Android SDK 36. Windows: `py -3 tools/prepare.py` and `gradlew.bat`. On macOS open `build/kian/ios/ezcall.xcodeproj`. iOS uses independent bundle ID `com.kiancall.receiver` and derived widget/autofill IDs. The iOS CI artifact is unsigned and needs Apple signing/provisioning before installation. Internal upstream names, URLs and branding still need audit.

Separate GitHub Actions produce a debug Sender APK and an unsigned Receiver IPA after tests. Modern Sender minimum SDK is 26; separate Legacy module supports API 23–25 experimentally. iOS minimum 16. Independent push wake-up is not configured; inspected upstream reporting, update polling and push routes are disabled. The owner must explicitly consent to categories and hotspot use. See [security and legacy plan](docs/SECURITY-AND-LEGACY.md). Do not use for sensitive content until physical-device and security testing pass.

## Android 6/7 Sender Legacy
Separate experimental module `legacy`, API 23 minimum. Build with `:legacy:assembleDebug :legacy:testDebugUnitTest`. See [Legacy features and limits](docs/LEGACY.md). The same iOS Receiver is the intended peer. No server is required for local relay or manual hotspot; disconnected iOS push wake requires separate infrastructure. Physical-device compatibility has not been validated.
