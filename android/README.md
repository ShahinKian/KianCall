# Android Sender
Android 8+ (API 26). This directory holds the Android-specific overlay and tests. The pinned EZcall Android source is under `upstream/android`; the complete KianCall Android project is generated with `python3 tools/prepare.py` into `build/kian/android`. Run `./gradlew :app:assembleDebug :app:testDebugUnitTest` there. Do not edit generated files; place changes in this overlay.
