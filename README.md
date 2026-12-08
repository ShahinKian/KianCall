# KianCall
Privacy-first, owner-authorized SIM relay based on MIT-licensed [EZcall](https://github.com/ehsatn/EZcall). Android Sender, Android and iOS Receiver. The pinned upstream source is a Git submodule; KianCall's auditable overlay materializes an independent candidate under build/kian. No validated release yet.

```sh
git clone --recurse-submodules https://github.com/ShahinKian/KianCall.git
cd KianCall
python3 tools/prepare.py
cd build/kian/android
./gradlew :app:assembleDebug :receiver:assembleDebug :app:testDebugUnitTest :receiver:testDebugUnitTest
```

JDK 21, Android SDK 36. Windows: use `py -3 tools/prepare.py` and `gradlew.bat`. The source and notices remain in upstream; changes are generated, not applied to the submodule. The candidate disables reviewed upstream reporting, call wake-up and release polling, adds manual hotspot settings, uses distinct Android application IDs and includes security tests. This is not a full independent rebrand, penetration test or physical-device validation. iOS push wakeup is disabled until an independent service exists. Android 6/7 support is a planned legacy target; minimum SDK is unchanged pending dependency and hardware tests. See [security and legacy plan](docs/SECURITY-AND-LEGACY.md). Do not use for sensitive content or distribute until validation.
