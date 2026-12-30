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
        store.saveRule(directRule(SourceApp.SLACK, RuleField.SENDER, "GitHub"))
        val result = SenderExtractor.read(notification("GitHub"))
        val verdict = decide(true, store.rules, result, true)
        assertEquals(Verdict.BLOCK, verdict)
        store.record(Event(123, result, verdict))
        store.toggle(false)
        store.saveRule(directRule(SourceApp.SLACK, RuleField.SENDER, "Sender", enabled = false))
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
        store.saveRule(directRule(SourceApp.SLACK, RuleField.SENDER, "Linear"))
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

    @Test fun summaryIsNotRecordedButUnknownNotificationsRemain() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val store = (app as FilterApp).store
        store.saveRule(directRule(SourceApp.SLACK, RuleField.SENDER, "GitHub"))
        fun post(n: Notification) {
            service.get().onNotificationPosted(StatusBarNotification("com.Slack", "com.Slack",
                1, null, 1000, 1, 0, n, Process.myUserHandle(), 1L))
        }
        post(notification("GitHub(봇)"))
        post(notification("GitHub(봇)").apply { flags = flags or Notification.FLAG_GROUP_SUMMARY })
        assertEquals(Verdict.BLOCK, store.events.single().verdict)
        post(Notification.Builder(app, "test").build())
        assertEquals(Verdict.UNKNOWN, store.events.first().verdict)
        assertEquals(2, store.events.size)
        service.destroy()
    }

    @Test fun oldSummariesAreHiddenOnUpgrade() {
        val store = FilterStore(app)
        store.record(Event(1, Senders(emptyList(), true, "그룹 요약"), Verdict.UNKNOWN))
        store.record(Event(2, Senders(emptyList(), true, "형식 오류"), Verdict.UNKNOWN))
        assertEquals("형식 오류", FilterStore(app).events.single().senders.source)
    }

    private fun conversation(vararg texts: String, group: Boolean = true): Notification {
        val style = Notification.MessagingStyle(person("Me")).setGroupConversation(group)
        texts.forEach { style.addMessage(it, 10L, person("Colleague")) }
        return Notification.Builder(app, "test").setStyle(style).build()
    }

    @Test fun registeredGroupIsOptInAndPersistedWithoutBody() {
        val n = conversation("@team private", "@team review")
        val store = FilterStore(app)
        assertFalse(SenderExtractor.read(n, store.groups).groupOnly)
        store.saveRule(directRule(SourceApp.SLACK, RuleField.GROUP, "@Team"))
        val result = SenderExtractor.read(n, FilterStore(app).groups)
        val verdict = decide(true, emptyList(), result, true)
        assertEquals(Verdict.GROUP, verdict)
        assertEquals(Verdict.OFF, decide(false, emptyList(), result, true))
        assertEquals(Verdict.PROTECTED, decide(true, emptyList(), result, false))
        store.record(Event(1000, result, verdict))
        val next = FilterStore(app)
        assertTrue(next.events.single().blocked)
        assertEquals(store.events, next.events)
        assertEquals(1, next.total(LocalDate.now()))
        assertFalse(app.getSharedPreferences("filter", Context.MODE_PRIVATE).all.toString().contains("private"))
    }

    @Test fun keepDmMixedOrUnknownConversation() {
        val unknown = conversation("@team hello")
        unknown.extras.remove(Notification.EXTRA_IS_GROUP_CONVERSATION)
        listOf(unknown, conversation("@team hello", group = false),
            conversation("@team hello", "ordinary"), conversation("@team hello", "@me"),
            conversation("@team hello @me")).forEach {
            assertEquals(Verdict.KEEP, decide(true, emptyList(), SenderExtractor.read(it, setOf("team")), true))
        }
    }

    @Test fun homeLaunches() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            assertTrue(it.get().window.decorView.isShown)
        }
    }

    @Test fun channelRulePersistsAndPreventsRepeating() {
        val n = conversation("private")
        n.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, " #Team-공지 ")
        val senders = SenderExtractor.read(n)
        assertEquals("#team-공지", senders.channel)
        val store = FilterStore(app)
        store.saveRule(directRule(SourceApp.SLACK, RuleField.CONVERSATION, "#team-공지"))
        val verdict = store.verdict(senders, true)
        assertEquals(Verdict.CHANNEL, verdict)
        val repeat = directRule(SourceApp.SLACK, RuleField.SENDER, "Colleague", RuleAction.REPEAT)
        store.saveRule(repeat)
        val facts = NotificationFacts("com.Slack", "Slack", mapOf(RuleField.SENDER to senders.names), senders)
        assertNull(store.evaluate(facts, true).reminder)
        store.deleteRule(repeat.id)
        store.record(Event(123, senders, verdict))
        val reopened = FilterStore(app)
        assertEquals(store.channels, reopened.channels)
        assertEquals(store.events, reopened.events)
        assertFalse(reopened.events.single().json().toString().contains("private"))
        assertEquals(Verdict.UNKNOWN, store.verdict(senders.copy(incomplete = true), true))
        assertEquals(Verdict.PROTECTED, store.verdict(senders, false))
        assertEquals(Verdict.KEEP, store.verdict(senders.copy(app = SourceApp.GITHUB), true))
        assertEquals(Verdict.KEEP, store.verdict(senders.copy(channel = "#team"), true))
        store.toggle(false)
        assertEquals(Verdict.OFF, store.verdict(senders, true))
        store.toggle(true)
        store.saveRule(store.sampleRules.single().copy(enabled = false))
        assertEquals(Verdict.KEEP, store.verdict(senders, true))
    }

    @Test fun channelNeedsAnExplicitSingleGroupTitle() {
        for (title in listOf(null, "team", "see #team", "#team #other", "##team", "#team: text")) {
            val n = conversation("#team")
            n.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, title)
            n.extras.putCharSequence(Notification.EXTRA_TITLE, "#team")
            assertNull(SenderExtractor.read(n).channel)
        }
        val dm = conversation("#team", group = false)
        dm.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "#team")
        assertNull(SenderExtractor.read(dm).channel)
    }
}
