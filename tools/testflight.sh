#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${ASC_KEY_ID:?Missing ASC_KEY_ID}"
: "${ASC_ISSUER_ID:?Missing ASC_ISSUER_ID}"
: "${ASC_PRIVATE_KEY:?Missing ASC_PRIVATE_KEY}"
: "${APPLE_TEAM_ID:?Missing APPLE_TEAM_ID}"
[[ "$ASC_KEY_ID" =~ ^[A-Za-z0-9]+$ ]]
[[ "$APPLE_TEAM_ID" =~ ^[A-Za-z0-9]+$ ]]
work="$(mktemp -d "$RUNNER_TEMP/kiancall-sign.XXXXXX")"
trap 'rm -rf "$work"' EXIT
key="$work/AuthKey_$ASC_KEY_ID.p8"
printf '%s\n' "$ASC_PRIVATE_KEY" > "$key"
unset ASC_PRIVATE_KEY
auth=(-allowProvisioningUpdates -authenticationKeyPath "$key" -authenticationKeyID "$ASC_KEY_ID" -authenticationKeyIssuerID "$ASC_ISSUER_ID")
# Local-only beta: do not ask for default calling/messaging or APNs capabilities.
# Retain Siri, autofill and App Group; they must be provisioned by the account owner.
python3 - <<'PY'
import plistlib
from pathlib import Path
p=Path("build/kian/ios/Ezcall.entitlements")
with p.open("rb") as f: value=plistlib.load(f)
value.pop("aps-environment", None)
with p.open("wb") as f: plistlib.dump(value,f)
PY
# App Store build numbers must be unique for each version.
# Run ID plus attempt is monotonic for ordinary reruns of this workflow.
number="$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
# Before upload, confirm this build number exceeds the previous build of the same version.
xcodebuild -project build/kian/ios/ezcall.xcodeproj -scheme ezcall -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$work/KianCall.xcarchive" \
  "${auth[@]}" DEVELOPMENT_TEAM="$APPLE_TEAM_ID" CODE_SIGN_STYLE=Automatic \
  EZCALL_CALLING_APP_ENTITLEMENTS=Ezcall.entitlements CURRENT_PROJECT_VERSION="$number" archive
python3 tools/verify_testflight.py --archive "$work/KianCall.xcarchive" --version "$number"
if [[ "${KIAN_UPLOAD:-false}" != true ]]; then
  echo "Signed archive validation finished; upload not requested."
  exit 0
fi
python3 - "$work/ExportOptions.plist" <<'PY'
import os, plistlib, sys
with open(sys.argv[1],"wb") as f:
    plistlib.dump({"method":"app-store-connect","destination":"upload",
      "teamID":os.environ["APPLE_TEAM_ID"],"signingStyle":"automatic",
      "manageAppVersionAndBuildNumber":False,"testFlightInternalTestingOnly":True},f)
PY
xcodebuild -exportArchive -archivePath "$work/KianCall.xcarchive" \
  -exportPath "$work/export" -exportOptionsPlist "$work/ExportOptions.plist" "${auth[@]}"
