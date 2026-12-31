package dev.galaxy.filter

data class Decision(val verdict: Verdict, val reminder: ReminderRule? = null, val timing: SampleRule? = null)

fun FilterStore.evaluate(facts: NotificationFacts, clearable: Boolean): Decision {
    if (sleeping) return sleepDecision(facts, clearable)
    if (!clearable) return Decision(Verdict.PROTECTED)
    val sender = facts.senders
    val matching = sampleRules.filter { it.mode.includes(false) && (captureAll || it.direct) && !it.directBlock && it.matches(facts) }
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
        return Decision(Verdict.REPEAT, ReminderRule(name, repeat.minutes, sampleId = repeat.id, escalation = repeat.escalation))
    }
    if (!enabled) return Decision(original)
    // Prefer delaying to deleting. For overlapping rules use the shortest interval.
    val timing = matching.filter { it.action == RuleAction.BATCH }.minByOrNull { it.minutes }
        ?: matching.filter { it.action == RuleAction.COOLDOWN }.minByOrNull { it.minutes }
    return Decision(original, timing = timing)
}

// Leave originals in the shade. DND silences them, and only explicitly selected
// exceptions get a separate alert. Older messages must not wake the user again.
private fun FilterStore.sleepDecision(facts: NotificationFacts, clearable: Boolean): Decision {
    val latest = facts.latestSender
    val current = when {
        latest != null -> facts.copy(values = facts.values + (RuleField.SENDER to listOf(latest)),
            senders = facts.senders.copy(names = listOf(latest)))
        facts.senders.names.size > 1 -> facts.copy(values = facts.values - RuleField.SENDER)
        else -> facts
    }
    val matching = sampleRules.filter {
        it.appliesTo(activeMode) && (it.direct || captureAll) && it.matches(current)
    }
    if (matching.any { it.action == RuleAction.ALLOW }) return Decision(Verdict.WAKE)
    val repeat = matching.filter { it.action == RuleAction.REPEAT }.minByOrNull { it.minutes }
        ?: return Decision(Verdict.QUIET)
    if (!clearable) return Decision(Verdict.WAKE)
    return Decision(Verdict.REPEAT, ReminderRule(facts.appLabel, repeat.minutes, repeat.id, sleep = true, escalation = repeat.escalation))
}
