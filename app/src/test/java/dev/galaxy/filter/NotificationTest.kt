package dev.galaxy.filter

import android.app.Notification
import android.app.Person
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun person(name: String) = Person.Builder().setName(name).build()

    private fun notification(vararg senders: String): Notification {
        val style = Notification.MessagingStyle(person("Me"))
        senders.forEach { style.addMessage("GitHub and Linear", 10L, person(it)) }
        return Notification.Builder(app, "test").setStyle(style).build()
    }

    @Test fun bodyDoesNotOverrideSender() {
        val result = SenderExtractor.read(notification("Colleague"))
        assertEquals(listOf("Colleague"), result.names)
        assertEquals(Verdict.KEEP, decide(true, FilterStore(app).rules, result, true))
    }

    @Test fun mixedMessagesStayVisible() {
        val result = SenderExtractor.read(notification("Colleague", "GitHub"))
        assertEquals(listOf("Colleague", "GitHub"), result.names)
        assertEquals(Verdict.KEEP, decide(true, FilterStore(app).rules, result, true))
    }

    @Test fun summaryIsProtected() {
        val n = notification("Linear")
        n.flags = n.flags or Notification.FLAG_GROUP_SUMMARY
        assertTrue(SenderExtractor.read(n).incomplete)
    }

    @Test fun unstructuredTitleIsNotTrusted() {
        val n = Notification.Builder(app, "test").setContentTitle("GitHub")
            .setContentText("Linear").build()
        val result = SenderExtractor.read(n)
        assertTrue(result.incomplete)
        assertTrue(result.names.isEmpty())
    }

    @Test fun preferencesSurviveReopeningWithoutBody() {
        val store = FilterStore(app)
        val result = SenderExtractor.read(notification("GitHub"))
        val verdict = decide(true, store.rules, result, true)
        assertEquals(Verdict.BLOCK, verdict)
        store.record(Event(123, result, verdict))
        store.toggle(false)
        store.update(null, Rule("Sender", false))
        val reopened = FilterStore(app)
        assertFalse(reopened.enabled)
        assertEquals(store.rules, reopened.rules)
        assertEquals(store.events, reopened.events)
        assertEquals(1, reopened.total(LocalDate.now()))
        val data = app.getSharedPreferences("filter", Context.MODE_PRIVATE)
        assertFalse(data.all.toString().contains("GitHub and Linear"))
        reopened.clear()
        assertTrue(FilterStore(app).events.isEmpty())
        assertEquals(0, FilterStore(app).total(LocalDate.now()))
    }

    @Test fun listenerIgnoresOtherPackagesAndHandlesSlack() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val store = (app as FilterApp).store
        fun post(pkg: String, name: String) {
            val sbn = StatusBarNotification(pkg, pkg, 1, null, 1000, 1,
                0, notification(name), Process.myUserHandle(), 1L)
            service.get().onNotificationPosted(sbn)
        }
        post("example.other", "GitHub")
        assertTrue(store.events.isEmpty())
        post("com.Slack", "Colleague")
        assertEquals(Verdict.KEEP, store.events.single().verdict)
        post("com.Slack", "Linear")
        assertEquals(Verdict.BLOCK, store.events.first().verdict)
        service.destroy()
    }

    @Test fun homeLaunches() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            assertTrue(it.get().window.decorView.isShown)
        }
    }
}
