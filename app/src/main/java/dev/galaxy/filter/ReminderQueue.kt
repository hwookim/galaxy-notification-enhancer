package dev.galaxy.filter

data class ReminderRule(val name: String, val minutes: Int = 5, val sampleId: String? = null,
                        val sleep: Boolean = false) {
    init {
        require(name.isNotBlank() && minutes in 1..60)
    }
}

// Keep the original notification key only in memory. New messages on the same
// notification must not keep pushing the next alert into the future.
class ReminderQueue {
    private data class Entry(val rule: ReminderRule, val id: Int, var due: Long)
    private val entries = mutableMapOf<String, Entry>()
    private var nextId = 100
    val next: Long? get() = entries.values.minOfOrNull { it.due }?.takeUnless { it == Long.MAX_VALUE }

    fun reconcile(active: Map<String, ReminderRule>, now: Long, cancel: (Int) -> Unit) {
        entries.entries.removeAll { (key, entry) ->
            (active[key] != entry.rule).also { if (it) cancel(entry.id) }
        }
        active.forEach { (key, rule) ->
            entries.getOrPut(key) { Entry(rule, nextId++, now + rule.minutes * 60_000L) }
        }
    }

    fun fire(now: Long, notify: (String, Int, ReminderRule) -> Unit) {
        entries.forEach { (key, entry) ->
            if (entry.due <= now) {
                entry.due = now + entry.rule.minutes * 60_000L
                notify(key, entry.id, entry.rule)
            }
        }
    }

    fun silence(id: Int) {
        entries.values.find { it.id == id }?.due = Long.MAX_VALUE
    }
}
