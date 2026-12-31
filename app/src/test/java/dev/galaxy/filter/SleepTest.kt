package dev.galaxy.filter

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.os.Process
import android.service.notification.StatusBarNotification
import android.service.notification.ZenPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SleepTest {
    private val app get() = RuntimeEnvironment.getApplication() as FilterApp
    private val slack = SourceApp.SLACK
    private val repeat = directRule(slack, RuleField.SENDER, "Example", RuleAction.REPEAT,
        minutes = 3).copy(mode = RuleMode.SLEEP)

    @Suppress("DEPRECATION")
    private fun post(vararg names: String): StatusBarNotification {
        fun sender(name: String) = Person.Builder().setName(name).build()
        val style = Notification.MessagingStyle(sender("Me"))
        names.forEach { style.addMessage("private message", 1L, sender(it)) }
        val n = Notification.Builder(app, "test").setStyle(style).build()
        return StatusBarNotification(slack.packageName, slack.packageName, 1, null, 1000, 1,
            0, n, Process.myUserHandle(), System.currentTimeMillis())
    }

    private fun facts(vararg names: String) = requireNotNull(extractFacts(app, post(*names), emptySet()))

    @Test fun sleepModeOnlyRelaysSelectedLatestSender() {
        val store = app.store
        store.saveRule(repeat)
        store.saveRule(directRule(slack, RuleField.SENDER, "Example"))
        store.saveRule(directRule(slack, RuleField.SENDER, "Other", RuleAction.REPEAT))
        assertEquals(Verdict.BLOCK, store.evaluate(facts("Example"), true).verdict)
        assertNotNull(store.evaluate(facts("Other"), true).reminder)
        store.sleeping = true
        assertEquals(Verdict.QUIET, store.evaluate(facts("Other"), true).verdict)
        assertEquals(Verdict.QUIET, store.evaluate(facts("Example", "Other"), true).verdict)
        val decision = store.evaluate(facts("Other", "Example"), true)
        assertEquals(3, decision.reminder?.minutes)
        assertTrue(decision.reminder?.sleep == true)
        assertEquals(Verdict.QUIET, store.evaluate(facts("Example").copy(profileSerial = 1), true).verdict)
        assertEquals(Verdict.WAKE, store.evaluate(facts("Example"), false).verdict)
        store.saveRule(repeat.copy(enabled = false))
        assertNull(store.evaluate(facts("Example"), true).reminder)
    }

    @Test fun existingRulesDefaultToNormalAndBothModesPersist() {
        val old = encodeRules(listOf(repeat)).replace("\"mode\":\"SLEEP\",", "")
        assertEquals(RuleMode.NORMAL, decodeRules(old).single().mode)
        val both = repeat.copy(mode = RuleMode.BOTH, action = RuleAction.ALLOW)
        app.store.saveRule(both)
        val store = FilterStore(app)
        assertFalse(store.sleeping)
        assertEquals(Verdict.ALLOW, store.evaluate(facts("Example"), true).verdict)
        store.sleeping = true
        assertEquals(Verdict.WAKE, store.evaluate(facts("Example"), true).verdict)
        assertTrue(both.sameCriteria(both.copy(mode = RuleMode.NORMAL)))
        assertFalse(repeat.sameCriteria(repeat.copy(mode = RuleMode.NORMAL)))
        assertFalse(repeat.copy(action = RuleAction.BLOCK).valid())
    }

    @Test fun priorityPolicyKeepsCallsAndAlarms() {
        val policy = sleepPolicy()
        assertEquals(ZenPolicy.PEOPLE_TYPE_ANYONE, policy.priorityCallSenders)
        assertEquals(ZenPolicy.STATE_ALLOW, policy.priorityCategoryAlarms)
        assertEquals(ZenPolicy.STATE_DISALLOW, policy.priorityCategoryMessages)
        assertEquals(ZenPolicy.STATE_DISALLOW, policy.priorityCategoryConversations)
    }

    @Test fun cannotArmWithoutPolicyAccess() {
        app.sleep.start()
        assertFalse(app.sleep.configured)
        assertFalse(app.store.sleeping)
    }

    @Test fun immediateRelayIsPrivateAndRemovedWithOriginal() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationPolicyAccessGranted(true)
        app.sleep.prepareChannel()
        val service = Robolectric.buildService(SlackListener::class.java).create()
        app.store.saveRule(repeat.copy(action = RuleAction.ALLOW))
        app.getSharedPreferences("sleep", 0).edit().putLong("since", 1).apply()
        app.store.sleeping = true
        val listener = service.get()
        listener.onNotificationPosted(post("Other"))
        assertTrue(manager.activeNotifications.isEmpty())
        val notice = post("Example")
        listener.onNotificationPosted(notice)
        val relay = manager.activeNotifications.single().notification
        assertEquals(SLEEP_CHANNEL, relay.channelId)
        assertFalse(relay.extras.toString().contains("private message"))
        assertEquals(Notification.VISIBILITY_PRIVATE, relay.visibility)
        listener.onNotificationRemoved(notice)
        assertTrue(manager.activeNotifications.isEmpty())
        service.destroy()
    }

    @Test
    fun reconnectAndStopPreservesUnrelatedRule() {
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationPolicyAccessGranted(true)
        val component = android.content.ComponentName(app, MainActivity::class.java)
        fun create(path: String) = manager.addAutomaticZenRule(android.app.AutomaticZenRule(
            path, null, component, android.net.Uri.parse("condition://${app.packageName}/$path"),
            sleepPolicy(), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true))
        val other = create("other")
        val id = create("sleep")
        app.getSharedPreferences("sleep", 0).edit().putString("id", id).putLong("since", 1L).apply()
        assertTrue(app.sleep.configured)
        app.sleep.stop()
        assertFalse(app.store.sleeping)
        assertFalse(app.sleep.configured)
        assertNull(manager.getAutomaticZenRule(id))
        assertNotNull(manager.getAutomaticZenRule(other))
    }
}
