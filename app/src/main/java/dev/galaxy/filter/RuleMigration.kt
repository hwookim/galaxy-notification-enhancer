package dev.galaxy.filter

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

// Direct rules use only Slack/GitHub fields available without all-app analysis.
fun directRule(app: SourceApp, field: RuleField, value: String,
               action: RuleAction = RuleAction.BLOCK, enabled: Boolean = true, minutes: Int = 5) =
    SampleRule(app.packageName, app.label, listOf(Condition(field, MatchMode.EXACT, value)),
        action, minutes, enabled, direct = true)

internal fun loadRules(context: Context, prefs: SharedPreferences): List<SampleRule> {
    val saved = decodeRules(prefs.getString("sampleRules", null))
    val reminders = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    if (prefs.getBoolean("unified", false)) {
        if (reminders.contains("rules")) reminders.edit().remove("rules").apply()
        return saved
    }

    val slack = SourceApp.SLACK
    val rules = saved.toMutableList()
    fun rows(data: String?, read: (JSONObject) -> SampleRule) {
        val items = JSONArray(data ?: "[]")
        for (i in 0 until items.length()) rules.add(read(items.getJSONObject(i)))
    }
    if (!prefs.contains("rules") && !prefs.contains("captureAll") && prefs.all.isNotEmpty()) {
        for (name in listOf("GitHub", "Linear")) rules.add(directRule(slack, RuleField.SENDER, name))
    }
    rows(prefs.getString("rules", null)) {
        directRule(SourceApp.valueOf(it.optString("app", slack.name)), RuleField.SENDER,
            it.getString("name"), enabled = it.getBoolean("on"))
    }
    val channels = JSONObject(prefs.getString("channels", null) ?: "{}")
    for (name in channels.keys()) {
        rules.add(directRule(slack, RuleField.CONVERSATION, name, enabled = channels.getBoolean(name)))
    }
    for (name in prefs.getStringSet("groups", emptySet()).orEmpty()) {
        rules.add(directRule(slack, RuleField.GROUP, "@$name"))
    }
    rows(reminders.getString("rules", null)) {
        directRule(slack, RuleField.SENDER, it.getString("name"), RuleAction.REPEAT,
            it.getBoolean("enabled"), it.getInt("minutes"))
    }
    // Commit the marker and rules together before removing the separate reminder copy.
    if (prefs.edit().putString("sampleRules", encodeRules(rules)).putBoolean("unified", true)
            .remove("rules").remove("groups").remove("channels").commit()) {
        reminders.edit().remove("rules").apply()
    }
    return rules
}
