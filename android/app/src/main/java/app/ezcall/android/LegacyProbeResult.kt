package app.ezcall.android

/** No audio or caller information is returned by the compatibility test. */
internal enum class LegacyProbeResult(val wire: Int) {
    ROUTE_CANDIDATE(1), NO_CALL(2), PERMISSION_DENIED(3), HELPER_REQUIRED(4),
    BUSY(5), UNSUPPORTED(6), UNAVAILABLE(7);

    companion object {
        fun fromWire(data: ByteArray): LegacyProbeResult =
            data.singleOrNull()?.toInt()?.let { value -> entries.firstOrNull { it.wire == value } }
                ?: UNAVAILABLE
    }
}
