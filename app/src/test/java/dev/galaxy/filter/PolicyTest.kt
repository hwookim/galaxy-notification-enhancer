package dev.galaxy.filter

import org.junit.Assert.assertEquals
import org.junit.Test

class PolicyTest {
    private val rules = listOf(Rule("GitHub"), Rule(" Linear "), Rule("Disabled", false))

    private fun verdict(vararg names: String, incomplete: Boolean = false,
        enabled: Boolean = true, clearable: Boolean = true) =
        decide(enabled, rules, Senders(names.toList(), incomplete, "test"), clearable)

    @Test fun normalizedName() = assertEquals(Verdict.BLOCK, verdict("  gitHUB "))
    @Test fun bothBlocked() = assertEquals(Verdict.BLOCK, verdict("GitHub", "LINEAR"))
    @Test fun mixed() = assertEquals(Verdict.KEEP, verdict("Colleague", "GitHub"))
    @Test fun ordinarySender() = assertEquals(Verdict.KEEP, verdict("Colleague"))
    @Test fun partialMatch() = assertEquals(Verdict.KEEP, verdict("GitHub Actions"))
    @Test fun disabledRule() = assertEquals(Verdict.KEEP, verdict("Disabled"))
    @Test fun disabledFilter() = assertEquals(Verdict.OFF, verdict("Linear", enabled = false))
    @Test fun noSender() = assertEquals(Verdict.UNKNOWN, verdict())
    @Test fun blankSender() = assertEquals(Verdict.UNKNOWN, verdict("GitHub", " "))
    @Test fun incompleteGroup() = assertEquals(Verdict.UNKNOWN, verdict("GitHub", incomplete = true))
    @Test fun protectedNotification() = assertEquals(Verdict.PROTECTED, verdict("Linear", clearable = false))

    @Test fun slackBotLabels() {
        assertEquals(Verdict.BLOCK, verdict("GitHub(봇)", " Linear (Bot) "))
        assertEquals(Verdict.KEEP, verdict("GitHub(봇)", "Colleague"))
        assertEquals(Verdict.KEEP, verdict("GitHub(Bot) Actions"))
        assertEquals(Verdict.KEEP, verdict("Linear (Guest)"))
    }

    @Test fun explicitBotRulesTakePriorityWithoutBlockingSameNamedPeople() {
        val off = Rule("GitHub(봇)", false)
        assertEquals(off, senderRule(rules + off, "GitHub (bot)"))
        assertEquals(off, senderRule(rules + off, "GitHub(봇)"))
        assertEquals(null, senderRule(listOf(Rule("GitHub(봇)")), "GitHub"))
    }
}
