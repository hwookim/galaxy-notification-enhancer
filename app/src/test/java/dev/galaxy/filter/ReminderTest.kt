package dev.galaxy.filter

import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    private val rule = ReminderRule("Tester", 2)
    private val active = mapOf("key" to rule)

    @Test fun repeatsUntilOriginalDisappears() {
        val queue = ReminderQueue()
        val alerts = mutableListOf<Int>()
        val cancel = mutableListOf<Int>()
        fun advance(time: Long) {
            queue.fire(time) { _, id, _ -> alerts.add(id) }
        }
        queue.reconcile(active, 1000) { cancel.add(it) }
        queue.reconcile(active, 61000) { cancel.add(it) }
        advance(120999)
        assertTrue(alerts.isEmpty())
        advance(121000)
        advance(241000)
        assertEquals(2, alerts.size)
        assertEquals(alerts.first(), alerts.last())
        queue.reconcile(emptyMap(), 242000) { cancel.add(it) }
        assertEquals(listOf(alerts.first()), cancel)
        assertNull(queue.next)
        advance(600000)
        assertEquals(2, alerts.size)
    }

    @Test fun silenceAndNewNotification() {
        val queue = ReminderQueue()
        queue.reconcile(active, 0) {}
        var id = -1
        queue.fire(900000) { _, current, _ -> id = current }
        assertEquals(1020000L, queue.next)
        queue.silence(id)
        queue.reconcile(active, 901000) {}
        assertNull(queue.next)
        queue.reconcile(emptyMap(), 902000) {}
        queue.reconcile(active, 903000) {}
        assertEquals(1023000L, queue.next)
    }

    @Test fun distinctIntervalsAndUpdates() {
        val queue = ReminderQueue()
        queue.reconcile(active + ("other" to ReminderRule("Other", 1)), 0) {}
        assertEquals(60000L, queue.next)
        queue.reconcile(active, 1000) {}
        assertEquals(120000L, queue.next)
        queue.reconcile(mapOf("key" to rule.copy(minutes = 5)), 2000) {}
        assertEquals(302000L, queue.next)
    }

    @Test fun onlyAllowedSlackNotifications() {
        val senders = Senders(listOf("Another", " tester "), false, "test")
        fun check(s: Senders, v: Verdict = Verdict.KEEP) = reminderFor(s, v, listOf(rule))
        assertEquals(rule, check(senders))
        assertEquals(rule, check(senders, Verdict.OFF))
        assertNull(check(senders, Verdict.BLOCK))
        assertNull(check(senders, Verdict.GROUP))
        assertNull(check(senders.copy(app = SourceApp.GITHUB)))
        assertNull(check(senders.copy(incomplete = true)))
        assertNull(check(senders.copy(names = listOf("Tester2"))))
        assertNull(reminderFor(senders, Verdict.KEEP, listOf(rule.copy(enabled = false))))
    }
}
