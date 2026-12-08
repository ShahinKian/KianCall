from pathlib import Path
import shutil

def apply(ROOT, TARGET, replace, replace_region):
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
