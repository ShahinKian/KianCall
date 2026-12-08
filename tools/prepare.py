#!/usr/bin/env python3
"""Materialize the pinned MIT baseline and apply a small, auditable local-first overlay."""
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = ROOT / "upstream"
TARGET = ROOT / "build" / "kian"
PIN = "e9e8751e325a8162c970346e4ebc64f74db143c1"

def replace(path, old, new):
    p = TARGET / path
    content = p.read_text(encoding="utf-8")
    if content.count(old) != 1:
        raise RuntimeError(f"Unexpected baseline in {path}")
    p.write_text(content.replace(old, new, 1), encoding="utf-8")

def replace_region(path, start, end, new):
    p = TARGET / path
    content = p.read_text(encoding="utf-8")
    if content.count(start) != 1:
        raise RuntimeError(f"Unexpected baseline in {path}")
    a = content.index(start)
    b = content.index(end, a + len(start))
    p.write_text(content[:a] + new + content[b:], encoding="utf-8")

def main():
    actual = subprocess.check_output(["git", "-C", str(UPSTREAM), "rev-parse", "HEAD"], text=True).strip()
    if actual != PIN:
        raise RuntimeError(f"Expected {PIN}; got {actual}")
    if subprocess.check_output(["git", "-C", str(UPSTREAM), "status", "--porcelain"], text=True).strip():
        raise RuntimeError("Upstream must be clean")
    if TARGET.exists():
        raise RuntimeError("Remove build/kian explicitly before regenerating; it may contain edits.")
    shutil.copytree(UPSTREAM, TARGET, ignore=shutil.ignore_patterns(".git", ".github", ".gradle", "build"))
    import runpy
    for platform in ("android", "ios"):
        overlay = runpy.run_path(str(ROOT / platform / "overlay.py"))
        overlay["apply"](ROOT, TARGET, replace, replace_region)
    # Optional approved production icon; do not silently substitute concept art.
    icon = ROOT / "branding" / "app-icon.png"
    if icon.is_file():
        subprocess.check_call(["python3", str(ROOT / "tools/apply_brand.py"), str(TARGET), str(icon)])
    test_dir = TARGET / "android/app/src/test/java/app/ezcall/android"
    test_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(ROOT / "android/overlays/KianSecurityTest.kt", test_dir / "KianSecurityTest.kt")
    print(f"Prepared candidate: {TARGET}. Do not distribute before release gates.")

if __name__ == "__main__":
    main()
