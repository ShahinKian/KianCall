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

    # A compact home dashboard using the existing Material theme and permission model.
    main = sender + "MainActivity.kt"
    replace(main, "            panel.addView(connectedCard(state), space())",
            """            panel.addView(connectedCard(state), space())
            if (!inGuide) panel.addView(kianSharingSummary(), space(top = 12))""")
    replace(main, "    private fun connectedCard(state: RelayState): View {", """    private fun kianSharingSummary(): View {
        val group = stack().apply {
            setPaddingRelative(dp(8), dp(12), dp(8), dp(8))
            addView(sectionTitle(getString(R.string.kian_summary_title), R.style.TextAppearance_ezcall_TitleLarge)
                .apply { setPaddingRelative(dp(12), 0, dp(12), dp(8)) }, space())
            fun status(enabled: Boolean) = getString(if (enabled) R.string.kian_enabled else R.string.kian_disabled)
            addView(statusRow(R.drawable.ic_call, getString(R.string.kian_calls),
                status(Feature.CONTROL.active(this@MainActivity))).view, space())
            addView(divider(), space())
            addView(statusRow(R.drawable.ic_devices, getString(R.string.kian_sms),
                getString(R.string.kian_sms_summary, status(Feature.SMS.active(this@MainActivity)),
                    status(Feature.SEND_SMS.active(this@MainActivity)))).view, space())
            addView(divider(), space())
            addView(settingsRow(R.drawable.ic_headset, getString(R.string.kian_audio),
                audioTitle()) { openSenderPage(Page.AUDIO) }.view, space())
            addView(divider(), space())
            addView(settingsRow(R.drawable.ic_settings, getString(R.string.kian_network),
                status(SenderNetworkControl.allowed(this@MainActivity))) {
                openSenderPage(Page.SHARING)
            }.view, space())
        }
        return surfaceCard(group)
    }

    private fun connectedCard(state: RelayState): View {""")
    replace(main, "addView(text(getString(R.string.ez_brand), R.style.TextAppearance_ezcall_SenderWordmark,",
            "addView(text(getString(R.string.kian_brand), R.style.TextAppearance_ezcall_SenderWordmark,")
    import xml.etree.ElementTree as ET
    labels = {
        "kian_brand": ("KianCall", "کیان‌کال"),
        "kian_summary_title": ("Sharing overview", "نمای کلی اشتراک‌گذاری"),
        "kian_enabled": ("Enabled", "فعال"),
        "kian_disabled": ("Disabled", "غیرفعال"),
        "kian_calls": ("Call control permission", "مجوز مدیریت تماس"),
        "kian_sms": ("SMS permissions", "مجوزهای پیامک"),
        "kian_sms_summary": ("Receive: %1$s · Send: %2$s", "دریافت: %1$s · ارسال: %2$s"),
        "kian_audio": ("Call audio", "صدای مکالمه"),
        "kian_audio_hint": ("Check the Audio tab for setup and testing.", "برای راه‌اندازی و آزمایش، بخش صدا را بررسی کنید."),
        "kian_network": ("Remote network permission · Setup", "مجوز مدیریت شبکه · راه‌اندازی"),
    }
    for index, lang in enumerate(("values", "values-fa")):
        resources = ET.Element("resources")
        for key, values in labels.items():
            ET.SubElement(resources, "string", name=key).text = values[index]
        dest = TARGET / "android/app/src/main/res" / lang / "kian_dashboard.xml"
        ET.ElementTree(resources).write(dest, encoding="utf-8", xml_declaration=True)

    # Separate direct setup from system hotspot fallback. Existing owner opt-in remains mandatory.
    replace(main, "            if (!inGuide) panel.addView(kianSharingSummary(), space(top = 12))",
            """            if (!inGuide) {
                panel.addView(kianSharingSummary(), space(top = 12))
                panel.addView(outlineButton(getString(R.string.kian_hotspot_title)) {
                    runCatching { startActivity(Intent("android.settings.TETHER_SETTINGS")) }
                        .onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) } }
                }, space(top = 8))
            }""")
