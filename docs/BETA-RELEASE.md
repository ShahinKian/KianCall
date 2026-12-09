# Beta distribution
The Publish KianCall beta workflow builds and tests all three projects from one main commit, verifies checksums, and publishes v0.1.0-beta.2. Existing releases are never overwritten. APKs are CI debug-signed; if the signature differs, uninstalling an older build may be necessary (back up needed data first). The iOS IPA is unsigned and requires Apple signing; TestFlight is separate.

## Beta 2 device tests
See PSTN-COMPATIBILITY.md for the experimental local modem route probe on Android 8–12. It is not a two-way relay. Report model, OS, helper method, and displayed result without phone numbers, QR secrets or recordings. On Legacy report the Bluetooth status and QR availability. See DEVICE-ACCEPTANCE.md for full testing.
