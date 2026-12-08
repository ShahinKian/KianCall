#!/usr/bin/env python3
"""Check release inputs and signed archive identity without printing credentials."""
import argparse
import os
import plistlib
import struct
import subprocess
from pathlib import Path

EXPECTED = "com.kiancall.receiver"

def verify_icon(path):
    raw = path.read_bytes()
    if len(raw) < 33 or raw[:8] != b"\x89PNG\r\n\x1a\n" or raw[12:16] != b"IHDR":
        raise ValueError("Approved icon must be a PNG")
    if struct.unpack(">IIBB", raw[16:26]) != (1024, 1024, 8, 2):
        raise ValueError("Approved icon must be opaque RGB 1024x1024")
    if b"tRNS" in raw:
        # Inspect actual chunk types rather than interpreting compressed payload bytes.
        offset = 8
        while offset + 12 <= len(raw):
            length, kind = struct.unpack(">I4s", raw[offset:offset+8])
            if kind == b"tRNS":
                raise ValueError("Icon must not contain transparency")
            offset += 12 + length

def read_plist(path):
    with path.open("rb") as stream:
        return plistlib.load(stream)

def verify_archive(archive, team, version):
    app = archive / "Products/Applications/ezcall.app"
    for target, bundle in [(app, EXPECTED),
                           (app / "PlugIns/ezcallWidgets.appex", EXPECTED + ".widgets"),
                           (app / "PlugIns/ezcallAutoFill.appex", EXPECTED + ".autofill")]:
        info = read_plist(target / "Info.plist")
        if info.get("CFBundleIdentifier") != bundle:
            raise ValueError("Unexpected archived bundle identity: " + bundle)
        if str(info.get("CFBundleVersion")) != version:
            raise ValueError("Archived build number mismatch: " + bundle)
        subprocess.run(["codesign", "--verify", "--strict", str(target)], check=True)
        ent = subprocess.check_output(["codesign", "-d", "--entitlements", ":-", str(target)], stderr=subprocess.DEVNULL)
        value = plistlib.loads(ent)
        if value.get("com.apple.developer.team-identifier") != team:
            raise ValueError("Unexpected signing team: " + bundle)
        if value.get("application-identifier") != team + "." + bundle:
            raise ValueError("Unexpected signed application identifier: " + bundle)
        if any(value.get(k) for k in ("com.apple.developer.calling-app", "com.apple.developer.messaging-app", "aps-environment")):
            raise ValueError("Unexpected calling, messaging or push entitlement: " + bundle)
    print("Archive identity, build numbers and signatures verified.")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--icon", type=Path)
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--version")
    args = parser.parse_args()
    if args.icon:
        verify_icon(args.icon)
        print("Icon input format verified.")
    if args.archive:
        verify_archive(args.archive, os.environ["APPLE_TEAM_ID"], args.version)
