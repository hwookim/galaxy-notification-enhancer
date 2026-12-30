package dev.galaxy.filter

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationFlowTest {
    private val app get() = RuntimeEnvironment.getApplication() as FilterApp
    private val shop = "example.orders"
    private val title = "Private order"
    private val body = "Ready for pickup #90210"
    private fun notice(text: String = body) = Notification.Builder(app, "orders")
        .setContentTitle(title).setContentText(text).build()

    private fun SlackListener.post(pkg: String = shop, n: Notification = notice()) {
        onNotificationPosted(StatusBarNotification(pkg, pkg, 1, null, 1000, 1,
            0, n, Process.myUserHandle(), 1L))
    }

    @Test fun onlyOptedInSamplesAppearAndNoRawContentSurvives() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val listener = service.get()
        val store = app.store
        assertFalse(store.captureAll)
        assertTrue(store.rules.isEmpty())
        listener.post()
        assertTrue(store.events.isEmpty())
        store.capture(true)
        listener.post(app.packageName)
        listener.post(n = notice().apply { flags = flags or Notification.FLAG_GROUP_SUMMARY })
        assertTrue(store.events.isEmpty())
        listener.post()
        val facts = requireNotNull(store.events.single().facts)
        assertEquals(shop, facts.packageName)
        assertEquals(listOf(title), facts.values[RuleField.TITLE])
        assertEquals(listOf(body), facts.values[RuleField.TEXT])
        listener.post("com.Slack")
        assertEquals(2, store.events.size)
        assertNotNull(store.events.first().facts)
        val saved = app.getSharedPreferences("filter", Context.MODE_PRIVATE).all.toString()
        for (secret in listOf(shop, title, body)) assertFalse(saved.contains(secret))
        val reopened = FilterStore(app)
        assertTrue(reopened.captureAll)
        assertEquals(SourceApp.SLACK, reopened.events.single().senders.app)
        assertNull(reopened.events.single().facts)
        store.capture(false)
        assertNull(store.events.single().facts)
        listener.post()
        assertEquals(SourceApp.SLACK, store.events.single().senders.app)
        assertFalse(FilterStore(app).captureAll)
        service.destroy()
    }

    @Test fun deriveConditionFromOneAppAndMatchOnlyLaterNotificationsInScope() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val listener = service.get()
        val store = app.store
        store.capture(true)
        listener.post()
        val sample = requireNotNull(store.events.single().facts)
        val phrase = sample.values.getValue(RuleField.TEXT).single().substringBefore(" #")
        val rule = SampleRule(sample.packageName, sample.appLabel,
            listOf(Condition(RuleField.TEXT, MatchMode.CONTAINS, phrase)), RuleAction.BLOCK)
        store.saveRule(rule)
        assertEquals(listOf(rule), FilterStore(app).sampleRules)
        listener.post("example.other")
        assertEquals(Verdict.KEEP, store.events.first().verdict)
        listener.post(n = notice("Shipped"))
        assertEquals(Verdict.KEEP, store.events.first().verdict)
        listener.post(n = notice("ready for pickup #415"))
        assertEquals(Verdict.MATCH, store.events.first().verdict)
        store.toggle(false)
        listener.post()
        assertEquals(Verdict.OFF, store.events.first().verdict)
        store.toggle(true)
        store.saveRule(rule.copy(enabled = false))
        listener.post()
        assertEquals(Verdict.KEEP, store.events.first().verdict)
        assertEquals(1, store.total(LocalDate.now()))
        store.deleteRule(rule.id)
        assertTrue(FilterStore(app).sampleRules.isEmpty())
        service.destroy()
    }

    @Test fun allowExceptionBeatsAppBlockAndRepeatsRegardlessOfInsertionOrder() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val listener = service.get()
        val store = app.store
        store.capture(true)
        val allow = SampleRule(shop, "Shop",
            listOf(Condition(RuleField.TEXT, MatchMode.CONTAINS, "pickup")), RuleAction.ALLOW)
        store.saveRule(allow)
        store.saveRule(SampleRule(shop, "Shop", emptyList(), RuleAction.BLOCK))
        store.saveRule(SampleRule(shop, "Shop",
            listOf(Condition(RuleField.CHANNEL, MatchMode.EXACT, "orders")), RuleAction.REPEAT))
        listener.post()
        val event = store.events.single()
        assertEquals(Verdict.ALLOW, event.verdict)
        assertNull(store.evaluate(requireNotNull(event.facts), true).reminder)
        listener.post(n = notice("Discount"))
        assertEquals(Verdict.MATCH, store.events.first().verdict)
        listener.post(n = notice("Discount").apply { flags = flags or Notification.FLAG_NO_CLEAR })
        assertEquals(Verdict.PROTECTED, store.events.first().verdict)
        store.deleteRule(allow.id)
        listener.post()
        assertEquals(Verdict.MATCH, store.events.first().verdict)
        service.destroy()
    }

    @Test fun sampleReminderIsPrivateAndStopsWhenOriginalIsRemoved() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val listener = service.get()
        val manager = app.getSystemService(NotificationManager::class.java)
        app.store.capture(true)
        app.store.saveRule(SampleRule(shop, "Shop",
            listOf(Condition(RuleField.TEXT, MatchMode.CONTAINS, "pickup")), RuleAction.REPEAT, minutes = 1))
        val posted = StatusBarNotification(shop, shop, 7, null, 1000, 1,
            0, notice(), Process.myUserHandle(), 1L)
        val key = shadowOf(listener).addActiveNotification(posted)
        listener.onListenerConnected()
        val original = listener.activeNotifications.single()
        listener.onNotificationPosted(original)
        assertEquals(Verdict.REPEAT, app.store.events.single().verdict)
        val main = shadowOf(Looper.getMainLooper())
        main.idleFor(Duration.ofSeconds(59))
        assertTrue(manager.activeNotifications.isEmpty())
        main.idleFor(Duration.ofSeconds(2))
        val alert = manager.activeNotifications.single().notification
        assertEquals(REMINDER_CHANNEL, alert.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        for (secret in listOf(title, body, "pickup")) assertFalse(alert.extras.toString().contains(secret))
        listener.cancelNotification(key)
        listener.onNotificationRemoved(original)
        assertTrue(manager.activeNotifications.isEmpty())
        main.idleFor(Duration.ofMinutes(2))
        assertTrue(manager.activeNotifications.isEmpty())
        service.destroy()
    }
}
