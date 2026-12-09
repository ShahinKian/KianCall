package app.ezcall.android

/** A successful route probe is not a verified call. Old devices are opt-in only. */
internal object ExperimentalDirectPolicy {
    fun supportedSdk(sdk: Int) = sdk in 30..32
    fun probeRate(sdk: Int, transportRate: Int) = if (supportedSdk(sdk)) transportRate else 16000
    fun candidateRates(sdk: Int) = if (supportedSdk(sdk)) listOf(48000, 16000, 8000) else listOf(16000)
    fun offer(sdk: Int, armed: Boolean, helperSupports: Boolean) =
        supportedSdk(sdk) && armed && helperSupports
}
