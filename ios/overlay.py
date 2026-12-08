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
