from pathlib import Path
import shutil

def apply(ROOT, TARGET, replace, replace_region):
    # iOS local-only candidate: no registration, telemetry or upstream update polling.
    ios = "ios/ezcall/RelayController.swift"
    replace_region(ios, "    func uploadDiagnosticReport(_ data: Data) async -> Bool {",
                   "    private var callTrafficHasPriority", "    func uploadDiagnosticReport(_ data: Data) async -> Bool { false }\n\n")
    replace_region(ios, "    private func postPushRoute(_ route: String, token: String, revoke: Bool) async -> Bool {",
                   "    private func validatedPushCall", "    private func postPushRoute(_ route: String, token: String, revoke: Bool) async -> Bool { false }\n\n")
    replace_region("ios/ezcall/IOSUpdatePolicy.swift", "    private static func fetchMinimumSupportedBuild() async -> Int? {",
                   "\n}", "    private static func fetchMinimumSupportedBuild() async -> Int? { nil }\n")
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

    # Preserve the upstream keypad and CallKit flow; add an honest relay readiness indicator.
    keypad = "ios/ezcall/EzcallApp.swift"
    replace(keypad, "                                lineSelector\n                                display",
            "                                lineSelector\n                                kianRelayReadiness\n                                display")
    replace(keypad, "                            lineSelector\n                                .frame(maxWidth: key * 3.72, minHeight: 44, alignment: .leading)\n                                .padding(.top, 8)",
            "                            lineSelector\n                                .frame(maxWidth: key * 3.72, minHeight: 44, alignment: .leading)\n                                .padding(.top, 8)\n                            kianRelayReadiness\n                                .frame(maxWidth: key * 3.72)")
    replace(keypad, "    private func digitGrid(size: CGFloat, landscape: Bool) -> some View {", """    private var kianRelayReadiness: some View {
        let linked = relay.status == .connected
        let ready = linked && relay.canDial && !relay.awaitingSIMStatus
        let title: LocalizedStringKey = !linked ? "KianCall: Connect Android" :
            ready ? "KianCall: Android SIM ready" : "KianCall: Calling not ready"
        return VStack(alignment: .leading, spacing: 5) {
            Label(title, systemImage: ready ? "checkmark.shield" : "info.circle")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(ready ? Color.teal : Color.secondary)
            if ready {
                Text(relay.audioMode == .twoWay ?
                     LocalizedStringKey("KianCall: iPhone audio available") :
                     LocalizedStringKey("KianCall: Use Android for call audio"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
        .accessibilityElement(children: .combine)
    }

    private func digitGrid(size: CGFloat, landscape: Bool) -> some View {""")
    # Keep translations in the upstream string catalog (including its existing locales).
    import json
    catalog_path = TARGET / "ios/ezcall/Localizable.xcstrings"
    catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    translations = {
        "KianCall: Connect Android": "کیان‌کال: اندروید را متصل کنید",
        "KianCall: Android SIM ready": "کیان‌کال: سیم‌کارت اندروید آماده است",
        "KianCall: Calling not ready": "کیان‌کال: تماس هنوز آماده نیست",
        "KianCall: iPhone audio available": "کیان‌کال: مسیر صوتی آیفون آماده است",
        "KianCall: Use Android for call audio": "کیان‌کال: برای صدای مکالمه از اندروید استفاده کنید",
    }
    for key, value in translations.items():
        if key in catalog["strings"]:
            raise RuntimeError(f"Unexpected duplicate localization: {key}")
        catalog["strings"][key] = {
            "extractionState": "manual",
            "localizations": {"fa": {"stringUnit": {"state": "translated", "value": value}}},
        }
    catalog_path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
