#!/usr/bin/env python3
"""One-time migration on an isolated branch; never rewrite main."""
from pathlib import Path
import shutil
import subprocess
import re

root = Path(__file__).resolve().parents[1]
generated = root / "build/kian"
assert (generated / "android/gradlew").is_file()
assert (generated / "ios/ezcall.xcodeproj/project.pbxproj").is_file()
assert (generated / "android/legacy/src/main/AndroidManifest.xml").is_file()
for name in ("android", "ios", "legacy", "tests"):
    source = generated / ("android/legacy" if name == "legacy" else name)
    dest = root / name
    if dest.exists():
        shutil.rmtree(dest)
    shutil.copytree(source, dest)
shutil.rmtree(root / "android/legacy")
settings = root / "android/settings.gradle.kts"
settings.write_text(settings.read_text() + '\nproject(":legacy").projectDir = file("../legacy")\n')
for name in ("LICENSE", "THIRD_PARTY.md"):
    source = generated / name
    if source.is_file():
        shutil.copy2(source, root / name)
# Preserve workflow files byte-for-byte: the Actions token cannot change them.
# Keep the pinned baseline and migration scripts until direct-build CI is adopted.
# The connector can update workflows in a separate reviewed commit.
(root / "README.md").write_text("""# KianCall
Independent source snapshot derived from MIT-licensed EZcall. See LICENSE and THIRD_PARTY.md.\nMigration candidate: existing CI still uses the pinned baseline until workflows are updated separately.

- android/: Android Studio Gradle project, modern Sender app and shared code.
- legacy/: Android 6/7 module, included by android/settings.gradle.kts.
- ios/: Xcode Receiver project.
- tests/: shared protocol fixtures.
- branding/: original icon, already applied in source.

Open android/ in Android Studio (JDK 21, SDK 36) or ios/ezcall.xcodeproj in Xcode.
Run from android/: ./gradlew :app:assembleDebug :legacy:assembleDebug :app:testDebugUnitTest :legacy:testDebugUnitTest

The source is a migration candidate. Review the diff and run all three workflows before merging. Physical-device audio, networking, signing and security validation remain required.
""")
print("Standalone projects materialized.")
