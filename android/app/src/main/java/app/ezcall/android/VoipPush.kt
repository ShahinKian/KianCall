package app.ezcall.android

internal object VoipPush {
    @Suppress("UNUSED_PARAMETER")
    fun ring(id: String, pairings: List<Pair<PairedReceivers.Record, ByteArray>>, connected: Set<String>) = Unit
}
