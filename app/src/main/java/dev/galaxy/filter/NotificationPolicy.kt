package dev.galaxy.filter

data class Decision(val verdict: Verdict, val reminder: ReminderRule? = null)

fun FilterStore.evaluate(facts: NotificationFacts, clearable: Boolean,
                         slackReminders: List<ReminderRule> = emptyList()): Decision {
    if (!clearable) return Decision(Verdict.PROTECTED)
    val sender = facts.senders
    val matching = if (captureAll) sampleRules.filter { it.matches(facts) } else emptyList()
    if (matching.any { it.action == RuleAction.ALLOW }) return Decision(Verdict.ALLOW)
    if (enabled && matching.any { it.action == RuleAction.BLOCK }) return Decision(Verdict.MATCH)
    val original = if (sender.app == SourceApp.OTHER) {
        if (enabled) Verdict.KEEP else Verdict.OFF
    } else verdict(sender, true)
    if (original.blocked) return Decision(original)
    val legacy = reminderFor(sender, original, slackReminders)
    val repeat = matching.filter { it.action == RuleAction.REPEAT }.minByOrNull { it.minutes }
    val reminder = if (repeat != null && (legacy == null || repeat.minutes < legacy.minutes)) {
        ReminderRule(facts.appLabel, repeat.minutes, sampleId = repeat.id)
    } else legacy
    return Decision(if (reminder != null) Verdict.REPEAT else original, reminder)
}
