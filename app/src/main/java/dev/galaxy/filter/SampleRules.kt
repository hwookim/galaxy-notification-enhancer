package dev.galaxy.filter

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class RuleField(val label: String) {
    SENDER("발신인"), CONVERSATION("대화방"), TITLE("제목"), TEXT("본문"),
    CHANNEL("알림 채널 ID"), CATEGORY("카테고리"), SUBTEXT("보조 텍스트"), GROUP("그룹 멘션")
}

enum class MatchMode(val label: String) {
    EXACT("일치"), CONTAINS("포함"), EXCLUDES("제외")
}

enum class RuleAction(val label: String) {
    BLOCK("차단"), ALLOW("허용"), REPEAT("반복"), COOLDOWN("쿨다운"), BATCH("모아서 받기");

    val timed get() = this == REPEAT || this == COOLDOWN || this == BATCH
    val suppresses get() = this == BLOCK || this == COOLDOWN || this == BATCH
}

enum class RuleMode(val label: String) {
    NORMAL("일반"), SLEEP("수면"), BOTH("항상");

    fun includes(sleeping: Boolean) = this == BOTH || sleeping == (this == SLEEP)
}

data class Condition(val field: RuleField, val mode: MatchMode, val value: String)

data class SampleRule(
    val packageName: String,
    val appLabel: String,
    val conditions: List<Condition>,
    val action: RuleAction,
    val minutes: Int = 5,
    val enabled: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
    val profileSerial: Long? = null,
    val direct: Boolean = false,
    val mode: RuleMode = RuleMode.NORMAL,
    val modeId: String = SLEEP_ID,
    val escalation: Escalation? = null
)

fun SampleRule.appliesTo(id: String) = mode == RuleMode.BOTH || (mode == RuleMode.SLEEP && modeId == id)

val SampleRule.description: String get() = when (action) {
    RuleAction.REPEAT -> if (escalation == null) "${minutes}분마다 반복" else "${minutes}분 후 단계별 반복"
    RuleAction.COOLDOWN -> "${minutes}분 쿨다운"
    RuleAction.BATCH -> "${minutes}분마다 모아서 받기"
    else -> action.label
}

val SampleRule.directBlock get() = direct && action == RuleAction.BLOCK

fun SampleRule.valid() =
    (escalation == null || (action == RuleAction.REPEAT && escalation.valid(minutes))) &&
    (mode == RuleMode.SLEEP || modeId == SLEEP_ID) &&
    (mode == RuleMode.NORMAL || action == RuleAction.ALLOW || action == RuleAction.REPEAT) && packageName.isNotBlank() && id.isNotBlank() && minutes in 1..60 &&
    (profileSerial == null || profileSerial >= 0) &&
    (!direct || (profileSerial == null && conditions.size == 1 && conditions.single().mode == MatchMode.EXACT &&
        when (packageName) {
            SourceApp.SLACK.packageName -> conditions.single().field in listOf(RuleField.SENDER, RuleField.CONVERSATION, RuleField.GROUP)
            SourceApp.GITHUB.packageName -> conditions.single().field == RuleField.SENDER
            else -> false
        })) && conditions.all {
        it.value.isNotBlank() && (direct || it.value.length <= 500) &&
            (it.field != RuleField.GROUP || (packageName == SourceApp.SLACK.packageName &&
                it.mode == MatchMode.EXACT && groupHandle(it.value) != null))
    }

fun SampleRule.matches(facts: NotificationFacts): Boolean {
    if (!enabled || packageName != facts.packageName || profileSerial != facts.profileSerial || !valid()) return false
    // MessagingStyle's latest text cannot be attributed to all senders in the notification.
    if (facts.senders.names.size > 1 && conditions.any { it.field == RuleField.TEXT } &&
        (action.suppresses || conditions.any { it.field == RuleField.SENDER })) return false
    return conditions.all { condition ->
        if (condition.field == RuleField.GROUP) {
            val handles = facts.values[RuleField.GROUP].orEmpty()
            return@all handles.isNotEmpty() && handles.all { groupHandle(it) == groupHandle(condition.value) }
        }
        if (direct && condition.field == RuleField.SENDER && facts.senders.incomplete) return@all false
        if (direct && condition.field == RuleField.CONVERSATION)
            return@all !facts.senders.incomplete && facts.senders.channel != null && facts.senders.channel == channelName(condition.value)
        val values = facts.values[condition.field].orEmpty()
        if (values.isEmpty() || values.any { it.isBlank() }) return@all false
        val exclude = condition.mode == MatchMode.EXCLUDES
        if (condition.field == RuleField.SENDER && facts.senders.incomplete &&
            (action.suppresses || exclude)) return@all false
        val target = condition.value.trim()
        fun hit(value: String) = when (condition.mode) {
            MatchMode.EXACT -> value.trim().equals(target, ignoreCase = true)
            MatchMode.CONTAINS, MatchMode.EXCLUDES -> value.contains(target, ignoreCase = true)
        }
        when {
            exclude -> values.none(::hit)
            action.suppresses -> values.all(::hit)
            else -> values.any(::hit)
        }
    }
}

private fun SampleRule.criteria() = conditions.map { it.copy(value = it.value.trim().lowercase()) }.toSet()

fun SampleRule.sameCriteria(other: SampleRule) =
    ((mode == other.mode && modeId == other.modeId) || mode == RuleMode.BOTH || other.mode == RuleMode.BOTH) &&
    direct == other.direct && (!direct || action == other.action) && packageName == other.packageName && profileSerial == other.profileSerial && criteria() == other.criteria()

fun encodeRules(rules: List<SampleRule>): String = JSONArray(rules.map { rule ->
    JSONObject()
        .put("id", rule.id).put("direct", rule.direct).put("mode", rule.mode.name)
        .put("modeId", rule.modeId)
        .put("steps", rule.escalation?.let { JSONArray(listOf(it.vibration, it.alarm, it.interval)) })
        .put("profile", rule.profileSerial)
        .put("packageName", rule.packageName)
        .put("appLabel", rule.appLabel)
        .put("action", rule.action.name)
        .put("enabled", rule.enabled)
        .put("minutes", rule.minutes)
        .put("conditions", JSONArray(rule.conditions.map {
            JSONObject().put("field", it.field.name).put("mode", it.mode.name).put("value", it.value)
        }))
}).toString()

private fun JSONObject.readRule(): SampleRule {
    val rows = getJSONArray("conditions")
    val conditions = List(rows.length()) { index ->
        val row = rows.getJSONObject(index)
        Condition(RuleField.valueOf(row.getString("field")), MatchMode.valueOf(row.getString("mode")),
            row.get("value") as String)
    }
    return SampleRule(get("packageName") as String, get("appLabel") as String, conditions,
        RuleAction.valueOf(getString("action")), get("minutes") as Int, get("enabled") as Boolean,
        get("id") as String, if (has("profile")) (get("profile") as Number).toLong() else null, optBoolean("direct", false),
        RuleMode.valueOf(optString("mode", RuleMode.NORMAL.name)), optString("modeId", SLEEP_ID),
        optJSONArray("steps")?.let { Escalation(it.getInt(0), it.getInt(1), it.getInt(2)) })
}

fun decodeRules(value: String?): List<SampleRule> {
    if (value.isNullOrBlank()) return emptyList()
    val rows = runCatching { JSONArray(value) }.getOrNull() ?: return emptyList()
    return (0 until rows.length()).mapNotNull { index ->
        runCatching { rows.getJSONObject(index).readRule() }.getOrNull()?.takeIf { it.valid() }
    }.distinctBy { it.id }
}
