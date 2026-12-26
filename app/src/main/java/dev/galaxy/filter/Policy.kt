package dev.galaxy.filter

data class Rule(val name: String, val enabled: Boolean = true)

data class Senders(val names: List<String>, val incomplete: Boolean, val source: String,
                   val groupOnly: Boolean = false)

enum class Verdict(val label: String) {
    BLOCK("모두 차단 대상"), GROUP("그룹 멘션"), OFF("필터 꺼짐"), UNKNOWN("발신인 식별 실패"),
    KEEP("허용 대상 포함"), PROTECTED("삭제 불가"), ERROR("삭제 요청 실패");

    val blocked get() = this == BLOCK || this == GROUP
}

fun matches(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

fun decide(enabled: Boolean, rules: List<Rule>, senders: Senders, clearable: Boolean): Verdict {
    if (senders.incomplete || senders.names.isEmpty() || senders.names.any { it.isBlank() })
        return Verdict.UNKNOWN
    if (!enabled) return Verdict.OFF
    if (!clearable) return Verdict.PROTECTED
    if (senders.groupOnly) return Verdict.GROUP
    return if (senders.names.all { name -> rules.any { it.enabled && matches(it.name, name) } })
        Verdict.BLOCK else Verdict.KEEP
}
