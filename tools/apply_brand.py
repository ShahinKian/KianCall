#!/usr/bin/env python3
"""Install an approved opaque 1024px PNG without external Python dependencies."""
from pathlib import Path
import json
import shutil
import struct
import sys
import xml.etree.ElementTree as ET

target, icon = map(Path, sys.argv[1:])
header = icon.read_bytes()[:33]
if header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
    raise ValueError("Expected PNG")
width, height, depth, color = struct.unpack(">IIBB", header[16:26])
if (width, height, depth, color) != (1024, 1024, 8, 2):
    raise ValueError("Expected 1024x1024 opaque RGB PNG")
for role in ("app", "legacy"):
    base = target / "android" / role / "src/main"
    dest = base / "res/drawable-nodpi/kiancall_icon.png"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(icon, dest)
    manifest = base / "AndroidManifest.xml"
    raw = manifest.read_text(encoding="utf-8")
    import re
    match = re.search(r"<application\b[^>]*>", raw, re.S)
    if not match:
        raise ValueError("Missing application")
    tag = re.sub(r'\s+android:(?:icon|roundIcon)="[^"]*"', "", match.group())
    tag = tag.replace("<application", '<application android:icon="@drawable/kiancall_icon"', 1)
    raw = raw[:match.start()] + tag + raw[match.end():]
    ET.fromstring(raw)
    manifest.write_text(raw, encoding="utf-8")
# Use a uniquely named asset catalog entry, avoiding ambiguity with upstream .icon files.
assets = [target / "ios/ezcall/Assets.xcassets"]
if not assets[0].is_dir():
    raise ValueError("Expected pinned EZcall main asset catalog")
dest = assets[0] / "KianCallAppIcon.appiconset"
dest.mkdir(exist_ok=True)
shutil.copyfile(icon, dest / "AppIcon.png")
(dest / "Contents.json").write_text(json.dumps({"images":[{"filename":"AppIcon.png","idiom":"universal","platform":"ios","size":"1024x1024"}],"info":{"author":"xcode","version":1}}, indent=2))
project = target / "ios/ezcall.xcodeproj/project.pbxproj"
raw = project.read_text()
old = "ASSETCATALOG_COMPILER_APPICON_NAME = EzcallAppIcon;"
if raw.count(old) != 2:
    raise ValueError("Unexpected app icon settings")
project.write_text(raw.replace(old, "ASSETCATALOG_COMPILER_APPICON_NAME = KianCallAppIcon;"))
