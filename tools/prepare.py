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
    shared = "android/shared/src/main/java/app/ezcall/android/"
    sender = "android/app/src/main/java/app/ezcall/android/"
    # Never submit the pairing-derived routing token or technical reports to upstream.
    p = TARGET / (sender + "VoipPush.kt")
    p.write_text("""package app.ezcall.android

internal object VoipPush {
    @Suppress("UNUSED_PARAMETER")
    fun ring(id: String, pairings: List<Pair<PairedReceivers.Record, ByteArray>>, connected: Set<String>) = Unit
}
""", encoding="utf-8")
    replace_region(shared + "ConnectionCheck.kt",
                   "internal fun uploadDiagnosticReport(report: ByteArray): Boolean {",
                   "\n}", "@Suppress(\"UNUSED_PARAMETER\")\ninternal fun uploadDiagnosticReport(report: ByteArray): Boolean {\n    return false")
    replace_region(shared + "ReleaseUpdate.kt", "    fun latest(role: UpdateRole, current: String): ReleaseUpdate? =",
                   "    fun select(", "    @Suppress(\"UNUSED_PARAMETER\")\n    fun latest(role: UpdateRole, current: String): ReleaseUpdate? =\n        throw UpdateProblem(UpdateMessage.UNAVAILABLE)\n\n")
    # iOS local-only candidate: no registration, telemetry or upstream update polling.
    ios = "ios/ezcall/RelayController.swift"
    replace_region(ios, "    func uploadDiagnosticReport(_ data: Data) async -> Bool {",
                   "    private var callTrafficHasPriority", "    func uploadDiagnosticReport(_ data: Data) async -> Bool { false }\n\n")
    replace_region(ios, "    private func postPushRoute(_ route: String, token: String, revoke: Bool) async -> Bool {",
                   "    private func validatedPushCall", "    private func postPushRoute(_ route: String, token: String, revoke: Bool) async -> Bool { false }\n\n")
    replace_region("ios/ezcall/IOSUpdatePolicy.swift", "    private static func fetchMinimumSupportedBuild() async -> Int? {",
                   "\n}", "    private static func fetchMinimumSupportedBuild() async -> Int? { nil }\n")
    # Explicit manual OS hotspot fallback. No silent enabling of tethering or data.
    replace(sender + "MainActivity.kt",
            "        content.addView(settingsGroup(guide, audio), space(top = 8))",
            """        val internet = settingsRow(R.drawable.ic_settings, getString(R.string.kian_hotspot_title),
            getString(R.string.kian_hotspot_detail)) {
            val tether = android.content.Intent("android.settings.TETHER_SETTINGS")
            runCatching { startActivity(tether) }.onFailure {
                runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) }
            }
        }
        content.addView(settingsGroup(guide, audio, internet), space(top = 8))""")
    for lang, title, detail in [
        ("values", "Internet sharing", "Open system hotspot settings and connect your receiver over Wi-Fi."),
        ("values-fa", "اشتراک اینترنت", "تنظیمات نقطه اتصال گوشی را باز کنید و گیرنده را از طریق وای‌فای متصل کنید."),
    ]:
        dest = TARGET / "android/app/src/main/res" / lang / "kian_internet.xml"
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(f'<resources>\n    <string name="kian_hotspot_title">{title}</string>\n    <string name="kian_hotspot_detail">{detail}</string>\n</resources>\n', encoding="utf-8")
    # Independent debug Android install identities; retain upstream code namespaces.
    replace("android/app/build.gradle.kts", 'applicationId = "app.ezcall.android"', 'applicationId = "com.kiancall.sender"')
    # KianCall has only an Android Sender and an iOS Receiver.
    replace("android/settings.gradle.kts", 'include(":app", ":receiver")', 'include(":app", ":legacy")')
    shutil.rmtree(TARGET / "android/receiver")
    shutil.copytree(ROOT / "legacy", TARGET / "android/legacy")
    legacy_wire = TARGET / "android/legacy/src/main/java/app/ezcall/android"
    legacy_wire.mkdir(parents=True, exist_ok=True)
    shutil.copy2(TARGET / (shared + "Wire.kt"), legacy_wire / "Wire.kt")
    manifest = "android/app/src/main/AndroidManifest.xml"
    replace(manifest, "    <application\n", "    <application\n        android:usesCleartextTraffic=\"false\"\n")
    replace(manifest, "@string/s_sender_name", "KianCall Sender")
    # Change all inherited Xcode bundle identifier defaults together; extension
    # identifiers and App Group are derived from this setting.
    project = TARGET / "ios/ezcall.xcodeproj/project.pbxproj"
    project_text = project.read_text(encoding="utf-8")
    old_id = "EZCALL_BUNDLE_IDENTIFIER = app.xcall.relay;"
    if project_text.count(old_id) != 2:
        raise RuntimeError("Unexpected iOS bundle identifier defaults")
    project.write_text(project_text.replace(old_id, "EZCALL_BUNDLE_IDENTIFIER = com.kiancall.receiver;"), encoding="utf-8")
    for plist in ["ios/ezcall/Info.plist", "ios/ezcallWidgets/Info.plist", "ios/ezcallAutoFill/Info.plist"]:
        replace(plist, "<key>CFBundleDisplayName</key>\n    <string>EasyCall</string>",
                "<key>CFBundleDisplayName</key>\n    <string>KianCall</string>")
    # Optional approved production icon; do not silently substitute concept art.
    icon = ROOT / "branding" / "app-icon.png"
    if icon.is_file():
        subprocess.check_call(["python3", str(ROOT / "tools/apply_brand.py"), str(TARGET), str(icon)])
    test_dir = TARGET / "android/app/src/test/java/app/ezcall/android"
    test_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(ROOT / "overlays/KianSecurityTest.kt", test_dir / "KianSecurityTest.kt")
    print(f"Prepared candidate: {TARGET}. Do not distribute before release gates.")

if __name__ == "__main__":
    main()
