package app.ezcall.android.legacy

/** Session-bounded deduplication: never evict a command and silently allow its replay. */
internal class LegacyCommandLedger(private val limit: Int = 512) {
    data class Receipt(val sent: Boolean, val message: String)
    private val ids = HashSet<String>()
    private val results = HashMap<String, Receipt>()
    fun seen(kind: String, id: String) = "$kind:$id" in ids
    fun reserve(kind: String, id: String): Boolean {
        if (ids.size >= limit) return false
        return ids.add("$kind:$id")
    }
    fun finish(id: String, sent: Boolean, message: String) {
        check(seen("sms", id))
        results[id] = Receipt(sent, message)
    }
    fun result(id: String) = results[id]
    fun clear() { ids.clear(); results.clear() }
    companion object {
        // Conservative E.164-like numbers; no pauses, service codes, or URI control characters.
        fun number(raw: String?): String? {
            if (raw == null || raw.length > 80) return null
            val out = StringBuilder()
            for (char in raw.trim()) {
                val digit = Character.digit(char, 10)
                when {
                    digit >= 0 -> out.append(('0'.code + digit).toChar())
                    char == '+' && out.isEmpty() -> out.append(char)
                    char in " -()." -> Unit
                    else -> return null
                }
            }
            return out.toString().takeIf { it.matches(Regex("\\+?[0-9]{7,15}")) }
        }
        fun validBody(body: String?) = body != null && body.isNotBlank() && body.toByteArray(Charsets.UTF_8).size <= 1024
    }
}
