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
# Keep the already applied branding and security modifications in actual source.
for name in ("android", "legacy", "ios", "testflight"):
    path = root / ".github/workflows" / (name + ".yml")
    raw = path.read_text()
    raw = raw.replace("          submodules: recursive\n", "")
    raw = re.sub(r"      - name: (?:Materialize reviewed candidate|Prepare source)\n        run: python3 tools/prepare.py\n", "", raw)
    raw = raw.replace("      - run: python3 tools/prepare.py\n", "")
    raw = raw.replace("        working-directory: build/kian\n", "")
    raw = raw.replace("build/kian/", "")
    for entry in ("tools/prepare.py", ".gitmodules", "upstream"):
        raw = raw.replace("      - '" + entry + "'\n", "")
    if name != "testflight":
        raw = raw.replace("      - 'android/**'\n", "      - 'tests/**'\n      - 'android/**'\n")
    path.write_text(raw)
sign = root / "tools/testflight.sh"
sign.write_text(sign.read_text().replace("build/kian/", ""))
subprocess.run(["git", "rm", "-f", "upstream"], cwd=root, check=True)
for path in (root / ".gitmodules", root / "tools/prepare.py", root / ".github/workflows/standalone-source.yml"):
    path.unlink(missing_ok=True)
(root / "README.md").write_text("""# KianCall
Independent source snapshot derived from MIT-licensed EZcall. See LICENSE and THIRD_PARTY.md.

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
