# KianCall selective CI and release gates

Maintain the pinned EZcall source and MIT attribution. All three builds on baseline 8d1a4dc passed after rerun.

- Role-specific workflow changes run that role; legacy/** runs Legacy. Changes to the pinned upstream, shared preparation, branding, overlays or .gitmodules run all three conservatively. Docs-only changes do not trigger builds. Manual dispatch remains available. Path-filtered required checks can remain pending; configure branch protection accordingly.
- Android uses the pinned EZcall Gradle cache action. Superseded runs cancel within the same workflow/ref. Debug artifacts expire after 7 days.
- Legacy adds a 10-second indication timeout, clears it on reset, and handles notification callback failures by dropping the link. No changes to cryptography or consent.
- TestFlight is manual and main-only; upload defaults to false. Protect the environment, restrict to trusted main, and never commit Apple credentials. A rights-cleared 1024px RGB store icon is still required. Approved logo files remain in the local brand package until binary transfer and rights review are completed.
- Verify all three builds and perform physical-device tests before releases. Legacy Android 6/7 runtime compatibility and iPhone pairing remain unverified. Local relay needs no external server; disconnected push wake requires separate infrastructure.
