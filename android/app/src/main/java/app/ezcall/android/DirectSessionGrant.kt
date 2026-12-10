package app.ezcall.android

/** A successful local probe permits one authenticated helper connection to start a direct trial.
 * The connection may handle subsequent calls; reconnecting needs another local probe.
 * A failed probe revokes any unclaimed grant. Never persisted.
 */
internal class DirectSessionGrant(private val clock: () -> Long, private val ttlMs: Long = 15 * 60 * 1000L) {
    private var issuedAt: Long? = null

    @Synchronized fun record(success: Boolean) {
        issuedAt = if (success) clock() else null
    }

    @Synchronized fun claim(): Boolean {
        val issued = issuedAt ?: return false
        issuedAt = null
        return clock() - issued in 0 until ttlMs
    }
}
