# KianCall
Independent source derived from MIT-licensed [EZcall](https://github.com/ehsatn/EZcall) at e9e8751e325a8162c970346e4ebc64f74db143c1. See LICENSE and THIRD_PARTY.md.

- `android/`: Android Studio Gradle project, modern Sender (API 26+) and shared code.
- `legacy/`: Android 6/7 module (API 23–25), included by android/settings.gradle.kts.
- `ios/`: Xcode Receiver project (iOS 16+).
- `tests/`: shared protocol fixtures.
- `branding/`: approved icon applied to all three apps.

No submodule or source generation required. Open android/ in Android Studio (JDK 21, SDK 36) or ios/ezcall.xcodeproj in Xcode.
Run from android/: `./gradlew :app:assembleDebug :legacy:assembleDebug :app:testDebugUnitTest :legacy:testDebugUnitTest`. On Windows use gradlew.bat.

This is a release candidate, not a validated production release. Physical-device audio, networking, signing and security validation remain required. Legacy call audio stays on Android; automatic hotspot is unavailable on Legacy. Modern audio needs compatible hardware and authorized setup. iOS disconnected push wake is not configured. See docs/LEGACY.md and docs/TESTFLIGHT.md.
