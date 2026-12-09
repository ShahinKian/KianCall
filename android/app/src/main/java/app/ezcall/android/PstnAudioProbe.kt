package app.ezcall.android

/** Read-only discovery. Eligibility is not a successful audio route or a device test. */
internal data class PstnAudioProbe(
    val sdk: Int, val query: Boolean, val capture: Boolean, val inject: Boolean, val supported: Boolean
) {
    val eligible: Boolean get() = reason == "candidate"
    val reason: String get() = when {
        !query || !capture || !inject -> "api_missing"
        sdk < 33 -> "older_platform_unvalidated"
        !supported -> "device_not_interceptable"
        else -> "candidate"
    }
}
