package dev.galaxy.filter

enum class AlertLevel { NORMAL, VIBRATE, ALARM }

data class Escalation(val vibration: Int, val alarm: Int, val interval: Int) {
    fun valid(first: Int) = first in 1..60 && first < vibration && vibration < alarm &&
        alarm <= 180 && interval in 1..60
}

data class ReminderRule(val name: String, val minutes: Int = 5, val sampleId: String? = null,
                        val sleep: Boolean = false, val escalation: Escalation? = null,
                        val level: AlertLevel = AlertLevel.NORMAL) {
    init {
        require(name.isNotBlank() && minutes in 1..60)
    }
}

// Keep the original notification key only in memory. New messages on the same
// notification must not keep pushing the next alert into the future.
class ReminderQueue {
    private data class Entry(val rule: ReminderRule, val id: Int, val start: Long, var due: Long)
    private val entries = mutableMapOf<String, Entry>()
    private var nextId = 100
    val next: Long? get() = entries.values.minOfOrNull { it.due }?.takeUnless { it == Long.MAX_VALUE }

    fun reconcile(active: Map<String, ReminderRule>, now: Long, cancel: (Int) -> Unit) {
        entries.entries.removeAll { (key, entry) ->
            (active[key] != entry.rule).also { if (it) cancel(entry.id) }
        }
        active.forEach { (key, rule) ->
            entries.getOrPut(key) { Entry(rule, nextId++, now, now + rule.minutes * 60_000L) }
        }
    }

    fun fire(now: Long, notify: (String, Int, ReminderRule) -> Unit) {
        entries.forEach { (key, entry) ->
            if (entry.due <= now) {
                val steps = entry.rule.escalation
                val elapsed = now - entry.start
                // A delayed wake-up emits one alert at the current level, never a burst.
                val level = when {
                    steps == null -> {
                        entry.due = now + entry.rule.minutes * 60_000L
                        AlertLevel.NORMAL
                    }
                    elapsed >= steps.alarm * 60_000L -> {
                        entry.due = now + steps.interval * 60_000L
                        AlertLevel.ALARM
                    }
                    elapsed >= steps.vibration * 60_000L -> {
                        entry.due = entry.start + steps.alarm * 60_000L
                        AlertLevel.VIBRATE
                    }
                    else -> {
                        entry.due = entry.start + steps.vibration * 60_000L
                        AlertLevel.NORMAL
                    }
                }
                notify(key, entry.id, entry.rule.copy(level = level))
            }
        }
    }

    fun silence(id: Int) {
        entries.values.find { it.id == id }?.due = Long.MAX_VALUE
    }
}
