package dev.galaxy.filter

data class Decision(val verdict: Verdict, val reminder: ReminderRule? = null, val timing: SampleRule? = null)

fun FilterStore.evaluate(facts: NotificationFacts, clearable: Boolean): Decision {
    if (!clearable) return Decision(Verdict.PROTECTED)
    val sender = facts.senders
    val matching = sampleRules.filter { (captureAll || it.direct) && !it.directBlock && it.matches(facts) }
    if (matching.any { it.action == RuleAction.ALLOW }) return Decision(Verdict.ALLOW)
    if (enabled && matching.any { it.action == RuleAction.BLOCK }) return Decision(Verdict.MATCH)
    val original = if (sender.app == SourceApp.OTHER) {
        if (enabled) Verdict.KEEP else Verdict.OFF
    } else verdict(sender, true)
    if (original.blocked) return Decision(original)
    val repeat = matching.filter { it.action == RuleAction.REPEAT }.minByOrNull { it.minutes }
    if (repeat != null) {
        val name = if (repeat.direct && repeat.conditions.single().field == RuleField.SENDER)
            "${facts.appLabel} · ${repeat.conditions.single().value}" else facts.appLabel
        return Decision(Verdict.REPEAT, ReminderRule(name, repeat.minutes, sampleId = repeat.id))
    }
    if (!enabled) return Decision(original)
    // Prefer delaying to deleting. For overlapping rules use the shortest interval.
    val timing = matching.filter { it.action == RuleAction.BATCH }.minByOrNull { it.minutes }
        ?: matching.filter { it.action == RuleAction.COOLDOWN }.minByOrNull { it.minutes }
    return Decision(original, timing = timing)
}
