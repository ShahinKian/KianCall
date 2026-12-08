# KianCall
Independent source snapshot derived from MIT-licensed EZcall. See LICENSE and THIRD_PARTY.md.
Migration candidate: existing CI still uses the pinned baseline until workflows are updated separately.

- android/: Android Studio Gradle project, modern Sender app and shared code.
- legacy/: Android 6/7 module, included by android/settings.gradle.kts.
- ios/: Xcode Receiver project.
- tests/: shared protocol fixtures.
- branding/: original icon, already applied in source.

Open android/ in Android Studio (JDK 21, SDK 36) or ios/ezcall.xcodeproj in Xcode.
Run from android/: ./gradlew :app:assembleDebug :legacy:assembleDebug :app:testDebugUnitTest :legacy:testDebugUnitTest

The source is a migration candidate. Review the diff and run all three workflows before merging. Physical-device audio, networking, signing and security validation remain required.
