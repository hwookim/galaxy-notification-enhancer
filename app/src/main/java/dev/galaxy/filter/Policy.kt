package dev.galaxy.filter

enum class SourceApp(val label: String, val packageName: String) {
    SLACK("Slack", "com.Slack"),
    GITHUB("GitHub", "com.github.android"),
    OTHER("기타 앱", "")
}

data class Rule(val name: String, val enabled: Boolean = true, val app: SourceApp = SourceApp.SLACK)

data class Senders(val names: List<String>, val incomplete: Boolean, val source: String,
                   val groupOnly: Boolean = false, val app: SourceApp = SourceApp.SLACK,
                   val channel: String? = null)

enum class Verdict(val label: String) {
    QUIET("수면 모드"), WAKE("수면 예외"), COOLDOWN("쿨다운 차단"), DEFERRED("모아서 받기 요청"), DELIVERED("미루기 해제"),
    DEFER_ERROR("미루기 요청 실패"), MATCH("알림 규칙 차단"), ALLOW("허용 규칙"), REPEAT("반복 대상"),
    CHANNEL("채널 차단"), BLOCK("모두 차단 대상"), GROUP("그룹 멘션"), OFF("필터 꺼짐"), UNKNOWN("발신인 식별 실패"),
    KEEP("허용 대상 포함"), PROTECTED("삭제 불가"), ERROR("삭제 요청 실패");

    val blocked get() = this == COOLDOWN || this == MATCH || this == BLOCK || this == GROUP || this == CHANNEL
}

fun matches(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

private val botSuffix = Regex("""\((?:봇|bot)\)$""", RegexOption.IGNORE_CASE)

fun baseName(name: String): String {
    val trimmed = name.trim()
    return trimmed.replace(botSuffix, "").trimEnd().ifEmpty { trimmed }
}

fun senderRule(allRules: List<Rule>, name: String, app: SourceApp = SourceApp.SLACK): Rule? {
    val rules = allRules.filter { it.app == app }
    if (app == SourceApp.GITHUB) {
        val handle = githubHandle(name) ?: return null
        return rules.find { githubHandle(it.name).equals(handle, ignoreCase = true) }
    }
    // A disabled exact rule must also override the more general base name.
    rules.find { matches(it.name, name) }?.let { return it }
    val base = baseName(name)
    if (base == name.trim()) return null
    return rules.find { baseName(it.name) != it.name.trim() && matches(baseName(it.name), base) }
        ?: rules.find { matches(it.name, base) }
}

private val channelPattern = Regex("""#[\p{L}\p{M}\p{N}_-]{1,80}""")

fun channelName(value: String): String? =
    ("#" + value.trim().removePrefix("#").lowercase()).takeIf(channelPattern::matches)

fun decide(enabled: Boolean, rules: List<Rule>, senders: Senders, clearable: Boolean,
           channels: Map<String, Boolean> = emptyMap()): Verdict {
    if (senders.incomplete || senders.names.isEmpty() || senders.names.any { it.isBlank() })
        return Verdict.UNKNOWN
    if (!enabled) return Verdict.OFF
    if (!clearable) return Verdict.PROTECTED
    if (senders.app == SourceApp.SLACK) {
        if (senders.channel != null && channels[senders.channel] == true) return Verdict.CHANNEL
        if (senders.groupOnly) return Verdict.GROUP
    }
    return if (senders.names.all { name -> senderRule(rules, name, senders.app)?.enabled == true })
        Verdict.BLOCK else Verdict.KEEP
}
