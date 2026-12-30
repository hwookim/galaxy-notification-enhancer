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
    val reminders: Reminders by lazy { Reminders(this, store) }
}

data class Event(val time: Long, val senders: Senders, val verdict: Verdict,
                 val facts: NotificationFacts? = null) {
    val blocked get() = verdict.blocked
    val status get() = when (verdict) {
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
    var captureAll by mutableStateOf(prefs.getBoolean("captureAll", false))
        private set
    var sampleRules by mutableStateOf(decodeRules(prefs.getString("sampleRules", null)))
        private set

    fun capture(value: Boolean) {
        if (!value) timing.reset()
        captureAll = value
        if (!value) events = events.filterNot { it.senders.app == SourceApp.OTHER }.map { it.copy(facts = null) }
        prefs.edit().putBoolean("captureAll", value).apply()
        rulesChanged()
    }

    fun saveRule(rule: SampleRule) {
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
    var rules by mutableStateOf(prefs.getString("rules", null)?.let { data ->
        JSONArray(data).objects().map { Rule(it.getString("name"), it.getBoolean("on"), it.app()) }
    } ?: if (!prefs.contains("captureAll") && prefs.all.isNotEmpty()) {
        listOf(Rule("GitHub"), Rule("Linear"))
    } else emptyList())
        private set
    init {
        if (!prefs.contains("rules")) persistSenders()
    }

    var groups by mutableStateOf(prefs.getStringSet("groups", emptySet()).orEmpty().toSet())
        private set

    var channels by mutableStateOf(JSONObject(prefs.getString("channels", null) ?: "{}").let { data ->
        data.keys().asSequence().associateWith { data.getBoolean(it) }
    })
        private set

    fun saveChannels(rules: Map<String, Boolean>) {
        channels = rules.toMap()
        prefs.edit().putString("channels", JSONObject(channels).toString()).apply()
        rulesChanged()
    }

    fun verdict(senders: Senders, clearable: Boolean) =
        decide(enabled, rules, senders, clearable, channels)

    fun saveGroups(names: Set<String>) {
        groups = names.mapNotNull(::groupHandle).toSet()
        prefs.edit().putStringSet("groups", groups).apply()
        rulesChanged()
    }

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

    fun update(old: Rule?, new: Rule?) {
        val next = rules.toMutableList()
        when {
            old == null && new != null -> next.add(new)
            new == null -> next.remove(old)
            old != null -> next[next.indexOf(old)] = new
        }
        rules = next
        persistSenders()
        rulesChanged()
    }

    private fun persistSenders() {
        val data = JSONArray(rules.map { JSONObject().put("name", it.name).put("on", it.enabled).put("app", it.app.name) })
        prefs.edit().putString("rules", data.toString()).apply()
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
