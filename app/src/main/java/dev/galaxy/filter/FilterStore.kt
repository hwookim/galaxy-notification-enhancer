package dev.galaxy.filter

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class FilterApp : Application() {
    val store: FilterStore by lazy { FilterStore(this).apply { rulesChanged = { reminders.refresh() } } }
    val scheduler by lazy { ModeScheduler(this) }
    val sleep by lazy { SleepMode(this) }
    val reminders: Reminders by lazy { Reminders(this, store) }
}

data class Event(val time: Long, val senders: Senders, val verdict: Verdict,
                 val facts: NotificationFacts? = null) {
    val blocked get() = verdict.blocked
    val status get() = when (verdict) {
        Verdict.QUIET -> "수면"
        Verdict.WAKE -> "예외"
        Verdict.COOLDOWN -> "쿨다운"
        Verdict.DEFERRED -> "미룸"
        Verdict.DELIVERED -> "재표시"
        Verdict.DEFER_ERROR -> "미루기 실패"
        Verdict.REPEAT -> "반복"
        else -> if (blocked) "차단" else "허용"
    }

    fun json(): JSONObject = JSONObject()
        .put("time", time).put("names", JSONArray(senders.names))
        .put("unknown", senders.incomplete).put("source", senders.source)
        .put("channel", senders.channel).put("app", senders.app.name).put("result", verdict.name)
}

// Versions before 0.4.0 only stored Slack data.
private fun JSONObject.app() = SourceApp.valueOf(optString("app", SourceApp.SLACK.name))

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

// Both notification callbacks and UI edits run on the main thread in one process.
class FilterStore(context: Context) {
    private val prefs = context.getSharedPreferences("filter", Context.MODE_PRIVATE)
    internal var rulesChanged: () -> Unit = {}
    internal val timing = NotificationTiming(context)
    var activeMode by mutableStateOf(SLEEP_ID)
        internal set
    var modes by mutableStateOf(decodeModes(prefs.getString("modes", null)))
        private set

    fun modeName(id: String) = modes.firstOrNull { it.id == id }?.name ?: "수면"

    fun saveMode(mode: QuietMode) {
        require(mode.valid() && modes.none { it.id != mode.id &&
            (it.name.equals(mode.name, true) || it.overlaps(mode)) })
        modes = if (modes.any { it.id == mode.id }) modes.map { if (it.id == mode.id) mode else it }
            else modes + mode
        prefs.edit().putString("modes", encodeModes(modes)).apply()
    }

    fun deleteMode(id: String) {
        require(id != SLEEP_ID && sampleRules.none { it.modeId == id })
        modes = modes.filterNot { it.id == id }
        prefs.edit().putString("modes", encodeModes(modes)).apply()
    }

    var sleeping by mutableStateOf(false)
        internal set
    var captureAll by mutableStateOf(prefs.getBoolean("captureAll", false))
        private set
    var sampleRules by mutableStateOf(loadRules(context, prefs))
        private set

    fun capture(value: Boolean) {
        if (!value) timing.reset()
        captureAll = value
        if (!value) events = events.filterNot { it.senders.app == SourceApp.OTHER }.map { it.copy(facts = null) }
        prefs.edit().putBoolean("captureAll", value).apply()
        rulesChanged()
    }

    fun saveRule(rule: SampleRule) {
        if (!rule.valid()) return
        if (sampleRules.any { it.id != rule.id && it.sameCriteria(rule) }) return
        val next = sampleRules.toMutableList()
        val index = next.indexOfFirst { it.id == rule.id }
        if (index < 0) next.add(0, rule) else next[index] = rule
        saveSamples(next)
    }

    fun deleteRule(id: String) = saveSamples(sampleRules.filterNot { it.id == id })

    private fun saveSamples(next: List<SampleRule>) {
        timing.retain(next)
        sampleRules = next
        prefs.edit().putString("sampleRules", encodeRules(next)).apply()
        rulesChanged()
    }

    var enabled by mutableStateOf(prefs.getBoolean("enabled", true))
        private set
    // Evaluate exact blocks together: a bundle can contain multiple blocked senders.
    private fun blocks(field: RuleField) = sampleRules.filter {
        it.directBlock && it.conditions.single().field == field
    }
    val rules get() = blocks(RuleField.SENDER).map { rule ->
        Rule(rule.conditions.single().value, rule.enabled, SourceApp.entries.first { it.packageName == rule.packageName })
    }
    val channels get() = blocks(RuleField.CONVERSATION).associate { it.conditions.single().value to it.enabled }
    val groups get() = blocks(RuleField.GROUP).filter { it.enabled }
        .mapNotNull { groupHandle(it.conditions.single().value) }.toSet()

    fun verdict(senders: Senders, clearable: Boolean) =
        decide(enabled, rules, senders, clearable, channels)

    var events by mutableStateOf(JSONArray(prefs.getString("events", "[]")).objects()
        .filterNot { it.getString("source") == SenderExtractor.SUMMARY }.map {
        val names = it.getJSONArray("names")
        Event(it.getLong("time"), Senders(List(names.length()) { i -> names.getString(i) },
            it.getBoolean("unknown"), it.getString("source"),
            it.getString("result") == Verdict.GROUP.name, it.app(),
            it.optString("channel").takeIf(String::isNotEmpty)), Verdict.valueOf(it.getString("result")))
    })
        private set
    private var day by mutableStateOf(prefs.getString("day", ""))
    private var count by mutableStateOf(prefs.getInt("count", 0))

    fun total(date: LocalDate) = if (day == date.toString()) count else 0

    fun toggle(value: Boolean) {
        if (!value) timing.reset()
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
        rulesChanged()
    }

    fun record(event: Event) {
        val edit = prefs.edit()
        if (event.blocked) {
            val today = LocalDate.now()
            count = total(today) + 1
            day = today.toString()
            edit.putString("day", day).putInt("count", count)
        }
        // Samples only live in this process. Disk history retains the previous format.
        events = (listOf(event) + events.take(199)).mapIndexedNotNull { index, item ->
            when {
                index < 50 -> item
                item.senders.app == SourceApp.OTHER -> null
                item.facts != null -> item.copy(facts = null)
                else -> item
            }
        }
        if (event.senders.app != SourceApp.OTHER) {
            val history = events.filterNot { it.senders.app == SourceApp.OTHER }
            edit.putString("events", JSONArray(history.map { it.json() }).toString())
        }
        edit.apply()
    }

    fun clear() {
        events = emptyList()
        count = 0
        prefs.edit().remove("events").remove("count").apply()
    }
}
