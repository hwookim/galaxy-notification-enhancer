package dev.galaxy.filter

import android.app.AlarmManager
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModeScheduleTest {
    private val app get() = RuntimeEnvironment.getApplication() as FilterApp
    private val night = QuietMode(scheduled = true, days = setOf(DayOfWeek.SUNDAY))
    private val work = QuietMode("work", "집중", true, setOf(DayOfWeek.MONDAY),
        LocalTime.of(7, 0), LocalTime.of(10, 0))

    @Test fun overnightIsAnchoredToStartDayAcrossWeekBoundary() {
        val at = ZonedDateTime.parse("2026-12-28T06:59:00+09:00")
        val slots = windows(listOf(night, work), at)
        fun current(time: ZonedDateTime) = slots.singleOrNull {
            time.toInstant().toEpochMilli() in it.start until it.end
        }?.id
        assertEquals(SLEEP_ID, current(at))
        assertEquals("work", current(at.plusMinutes(1)))
        assertNull(current(at.plusMinutes(181)))
        assertNull(current(at.plusDays(1)))
        assertFalse(night.overlaps(work))
        assertTrue(work.copy(start = LocalTime.of(6, 59)).overlaps(night))
        assertFalse(night.copy(end = night.start).valid())
        assertFalse(night.copy(days = emptySet()).valid())
    }

    @Test fun actualDurationUsesLocalClockAcrossDst() {
        val now = ZonedDateTime.parse("2026-03-08T01:00:00-05:00[America/New_York]")
        val slot = windows(listOf(night.copy(days = setOf(DayOfWeek.SATURDAY))), now).first()
        assertEquals(7 * 3600_000L, slot.end - slot.start)
    }

    @Test fun schedulesAndCancelsNextTransition() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        app.store.saveMode(night)
        app.scheduler.sync()
        assertTrue(alarms.scheduledAlarms.any { it.type == AlarmManager.RTC_WAKEUP })
        app.store.saveMode(night.copy(scheduled = false))
        app.scheduler.sync()
        assertFalse(alarms.scheduledAlarms.any { it.type == AlarmManager.RTC_WAKEUP })
    }

    @Test fun manualStopSkipsOnlyCurrentWindow() {
        val now = ZonedDateTime.now()
        val active = night.copy(days = DayOfWeek.entries.toSet(),
            start = now.minusHours(1).toLocalTime().withSecond(0).withNano(0),
            end = now.plusHours(1).toLocalTime().withSecond(0).withNano(0))
        app.store.saveMode(active)
        app.scheduler.stopManually()
        val skipped = app.getSharedPreferences("schedule", Context.MODE_PRIVATE).getString("skip", null)
        val slots = windows(listOf(active), now)
        assertEquals(1, slots.count { it.token == skipped })
        assertTrue(slots.any { it.token != skipped })
    }

    @Test fun customRuleIsIsolatedAndRetainsNameAndStepsAfterEditing() {
        val store = app.store
        store.saveMode(night)
        store.saveMode(work)
        val rule = directRule(SourceApp.SLACK, RuleField.SENDER, "Example", RuleAction.REPEAT, minutes = 3)
            .copy(mode = RuleMode.SLEEP, modeId = work.id, escalation = Escalation(5, 10, 2))
        store.saveRule(rule)
        store.saveMode(work.copy(name = "업무"))
        val loaded = FilterStore(app)
        assertEquals("업무", loaded.modeName(work.id))
        assertEquals(rule, loaded.sampleRules.single())
        val facts = NotificationFacts("com.Slack", "Slack", mapOf(RuleField.SENDER to listOf("Example")),
            Senders(listOf("Example"), false, "test"))
        assertNull(loaded.evaluate(facts, true).reminder)
        loaded.sleeping = true
        assertNull(loaded.evaluate(facts, true).reminder)
        loaded.activeMode = work.id
        assertEquals(rule.escalation, loaded.evaluate(facts, true).reminder?.escalation)
        assertTrue(runCatching { loaded.deleteMode(work.id) }.isFailure)
        loaded.deleteRule(rule.id)
        loaded.deleteMode(work.id)
        assertEquals(listOf(night), FilterStore(app).modes)
    }

    @Test fun stagesFollowOriginalTimeAndSkipMissedSteps() {
        val rule = ReminderRule("Test", 3, escalation = Escalation(5, 10, 2))
        val queue = ReminderQueue()
        val seen = mutableListOf<AlertLevel>()
        fun fire(minute: Long) = queue.fire(minute * 60000) { _, _, r -> seen.add(r.level) }
        queue.reconcile(mapOf("a" to rule), 0) {}
        for (minute in listOf(2L, 3, 4, 5, 9, 10, 11, 12)) fire(minute)
        assertEquals(listOf(AlertLevel.NORMAL, AlertLevel.VIBRATE, AlertLevel.ALARM, AlertLevel.ALARM), seen)
        queue.reconcile(mapOf("b" to rule), 13 * 60000L) {}
        fire(30)
        assertEquals(5, seen.size)
        assertEquals(AlertLevel.ALARM, seen.last())
        queue.reconcile(emptyMap(), 31 * 60000L) {}
        assertNull(queue.next)
        assertFalse(Escalation(3, 4, 2).valid(3))
        assertFalse(Escalation(5, 10, 0).valid(3))
    }
}
