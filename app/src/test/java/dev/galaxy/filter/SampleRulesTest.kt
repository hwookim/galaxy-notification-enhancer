package dev.galaxy.filter

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class SampleRulesTest {
    private val sender = Condition(RuleField.SENDER, MatchMode.EXACT, "Bot")
    private val text = Condition(RuleField.TEXT, MatchMode.CONTAINS, "배포")
    private val rule = SampleRule("org.example.chat", "채팅", listOf(sender, text), RuleAction.BLOCK)
    private val facts = NotificationFacts(rule.packageName, rule.appLabel,
        mapOf(RuleField.SENDER to listOf(" bot "), RuleField.TEXT to listOf("배포 완료")),
        Senders(listOf("Bot"), false, "test", app = SourceApp.OTHER))

    @Test fun appScopeAndAllConditionsAreRequired() {
        assertTrue(rule.matches(facts))
        assertFalse(rule.copy(enabled = false).matches(facts))
        assertFalse(rule.matches(facts.copy(packageName = "org.other.chat")))
        assertFalse(rule.matches(facts.copy(values = facts.values - RuleField.TEXT)))
        assertFalse(rule.matches(facts.copy(values = facts.values + (RuleField.SENDER to listOf("Bot2")))))
        val allFromApp = rule.copy(conditions = emptyList())
        assertTrue(allFromApp.matches(facts.copy(values = emptyMap())))
        assertFalse(allFromApp.matches(facts.copy(packageName = "org.other.chat")))
    }

    @Test fun appRulesAreIsolatedByProfile() {
        val other = facts.copy(profileSerial = 22L)
        val specific = rule.copy(profileSerial = 22L)
        assertFalse(rule.matches(other))
        assertFalse(specific.matches(facts))
        assertFalse(specific.sameCriteria(rule))
        assertTrue(specific.matches(other))
    }

    @Test fun exclusionsRequirePresentNonblankValuesAndNoHits() {
        val exclude = rule.copy(conditions = listOf(text.copy(mode = MatchMode.EXCLUDES, value = " ALERT ")))
        assertTrue(exclude.matches(facts))
        assertFalse(exclude.matches(facts.copy(values = emptyMap())))
        for (values in listOf(emptyList(), listOf(" "), listOf("배포", "alert!"))) {
            val changed = facts.copy(values = mapOf(RuleField.TEXT to values))
            assertFalse(exclude.matches(changed))
            assertFalse(exclude.copy(action = RuleAction.REPEAT).matches(changed))
        }
    }

    @Test fun mixedMessagesArePreservedButCanStillTriggerReminders() {
        val senders = listOf("Bot", "동료")
        val mixed = facts.copy(values = facts.values + (RuleField.SENDER to senders),
            senders = facts.senders.copy(names = senders))
        val texts = facts.copy(values = facts.values + (RuleField.TEXT to listOf("배포", "회의 변경")))
        for ((sample, field) in listOf(mixed to sender, texts to text)) {
            val single = rule.copy(conditions = listOf(field))
            assertFalse(single.matches(sample))
            assertTrue(single.copy(action = RuleAction.ALLOW).matches(sample))
            assertTrue(single.copy(action = RuleAction.REPEAT).matches(sample))
        }
        assertFalse(rule.matches(facts.copy(senders = facts.senders.copy(incomplete = true))))
    }

    @Test fun latestTextCannotBeAttributedToOneOfSeveralAuthors() {
        val senders = listOf("Bot", "동료")
        val mixed = facts.copy(values = facts.values + (RuleField.SENDER to senders),
            senders = facts.senders.copy(names = senders))
        for (action in RuleAction.entries) assertFalse(rule.copy(action = action).matches(mixed))
        assertFalse(rule.copy(conditions = listOf(text)).matches(mixed))
    }

    @Test fun equivalentRulesIgnorePresentationAndOrderOnly() {
        val changed = rule.copy(appLabel = "Messages", action = RuleAction.REPEAT, minutes = 2,
            enabled = false, id = "other", conditions = listOf(text, sender.copy(value = " BOT ")))
        assertTrue(rule.sameCriteria(changed))
        assertFalse(rule.sameCriteria(changed.copy(packageName = "org.other.chat")))
        assertFalse(rule.sameCriteria(changed.copy(conditions = listOf(text, sender.copy(mode = MatchMode.CONTAINS)))))
        assertFalse(rule.sameCriteria(changed.copy(conditions = listOf(text, sender.copy(field = RuleField.TITLE)))))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SampleRulesJsonTest {
    private val condition = Condition(RuleField.TITLE, MatchMode.CONTAINS, "공지")
    private val rule = SampleRule("org.example.chat", "채팅", listOf(condition), RuleAction.REPEAT, 3)

    @Test fun roundTripPreservesIdsAndDisabledRules() {
        val rules = listOf(rule, rule.copy(profileSerial = 22L, id = "work"), SampleRule("org.example.calendar", "일정", emptyList(),
            RuleAction.ALLOW, enabled = false))
        assertEquals(rules, decodeRules(encodeRules(rules)))
    }

    @Test fun invalidConditionsNeverTurnIntoAppWideRules() {
        assertTrue(decodeRules(null).isEmpty())
        assertTrue(decodeRules("broken").isEmpty())
        val rows = JSONArray(encodeRules(listOf(rule.copy(id = "bad"), rule)))
        val malformed = rows.getJSONObject(0)
        val row = malformed.getJSONArray("conditions").getJSONObject(0)
        row.put("value", 1)
        assertEquals(listOf(rule), decodeRules(rows.toString()))
        row.put("value", "공지").put("field", "UNRECOGNIZED")
        assertEquals(listOf(rule), decodeRules(rows.toString()))
        malformed.remove("conditions")
        assertEquals(listOf(rule), decodeRules(rows.toString()))
    }

    @Test fun blankOrOversizedTextAndBadIntervalsAreRejected() {
        val bad = listOf(rule.copy(minutes = 0), rule.copy(minutes = 61),
            rule.copy(conditions = listOf(condition.copy(value = " "))),
            rule.copy(conditions = listOf(condition.copy(value = "x".repeat(501)))))
        assertTrue(decodeRules(encodeRules(bad)).isEmpty())
    }
}
