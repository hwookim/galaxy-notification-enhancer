package dev.galaxy.filter

data class Decision(val verdict: Verdict, val reminder: ReminderRule? = null, val timing: SampleRule? = null)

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
    if (reminder != null) return Decision(Verdict.REPEAT, reminder)
    if (!enabled) return Decision(original)
    // Prefer delaying to deleting. For overlapping rules use the shortest interval.
    val timing = matching.filter { it.action == RuleAction.BATCH }.minByOrNull { it.minutes }
        ?: matching.filter { it.action == RuleAction.COOLDOWN }.minByOrNull { it.minutes }
    return Decision(original, timing = timing)
}
