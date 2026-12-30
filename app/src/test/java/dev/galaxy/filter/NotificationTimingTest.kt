package dev.galaxy.filter

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationTimingTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val rule = SampleRule("example", "Example", emptyList(), RuleAction.COOLDOWN, 1)
    private val batch = rule.copy(action = RuleAction.BATCH)
    private val facts = NotificationFacts("example", "Example", mapOf(RuleField.TITLE to listOf("urgent")),
        Senders(emptyList(), true, "test", app = SourceApp.OTHER))

    @Test fun cooldownHasFixedDeadlineAndRetainsFirstUpdate() {
        val store = FilterStore(app)
        store.capture(true)
        store.saveRule(rule)
        fun post(key: String, ms: Long) = store.timing.apply(store.evaluate(facts, true), key, ms, ms) { fail() }
        assertEquals(Verdict.KEEP, post("a", 0))
        assertEquals(Verdict.KEEP, post("a", 100))
        assertEquals(Verdict.COOLDOWN, post("b", 59000))
        store.timing.removed("a")
        assertEquals(Verdict.COOLDOWN, post("a", 59999))
        assertEquals(Verdict.KEEP, post("b", 60000))
        store.toggle(false)
        assertEquals(Verdict.OFF, post("c", 60001))
        store.toggle(true)
        assertEquals(Verdict.KEEP, post("c", 60002))
        store.deleteRule(rule.id)
        store.saveRule(rule)
        assertEquals(Verdict.KEEP, post("d", 60003))
    }

    @Test fun sameDeadlineAndNoSnoozeLoopAfterRestart() {
        val timing = NotificationTiming(app)
        val decision = Decision(Verdict.KEEP, timing = batch)
        val delays = mutableListOf<Long>()
        assertEquals(Verdict.DEFERRED, timing.apply(decision, "private-a", 0, 0) { delays.add(it) })
        assertEquals(Verdict.DEFERRED, timing.apply(decision, "private-b", 45000, 45000) { delays.add(it) })
        assertEquals(listOf(60000L, 15000L), delays)
        val prefs = app.getSharedPreferences("pendingSnoozes", Context.MODE_PRIVATE)
        assertFalse(prefs.all.toString().contains("private"))
        val restarted = NotificationTiming(app)
        for (key in listOf("private-a", "private-b")) {
            assertEquals(Verdict.DELIVERED, restarted.apply(decision, key, 60100, 60100) { fail() })
        }
        assertTrue(prefs.all.isEmpty())
        assertEquals(Verdict.DEFERRED, restarted.apply(decision, "private-a", 62000, 62000) { assertEquals(60000L, it) })
    }

    @Test fun deniedSnoozeLeavesNoMarkerOrWindow() {
        val timing = NotificationTiming(app)
        val decision = Decision(Verdict.KEEP, timing = batch)
        assertEquals(Verdict.DEFER_ERROR, timing.apply(decision, "a", 0, 0) { throw SecurityException() })
        assertEquals(Verdict.DEFERRED, timing.apply(decision, "a", 10, 10) { assertEquals(60000L, it) })
    }

    @Test fun timingRespectsProfilePermissionsAndHigherPriorityRules() {
        val store = FilterStore(app)
        store.saveRule(batch)
        assertNull(store.evaluate(facts, true).timing)
        store.capture(true)
        assertEquals(batch, FilterStore(app).evaluate(facts, true).timing)
        assertNull(store.evaluate(facts.copy(profileSerial = 42L), true).timing)
        assertEquals(Verdict.PROTECTED, store.evaluate(facts, false).verdict)
        val specific = rule.copy(id = "second", conditions = listOf(Condition(RuleField.TITLE, MatchMode.EXACT, "urgent")))
        store.saveRule(specific)
        assertEquals(batch, store.evaluate(facts, true).timing)
        for ((action, expected) in listOf(RuleAction.REPEAT to Verdict.REPEAT,
            RuleAction.BLOCK to Verdict.MATCH, RuleAction.ALLOW to Verdict.ALLOW)) {
            store.saveRule(specific.copy(action = action))
            val result = store.evaluate(facts, true)
            assertEquals(expected, result.verdict)
            assertNull(result.timing)
        }
    }
}
