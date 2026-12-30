package dev.galaxy.filter

import android.app.Notification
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GitHubTest {
    private val app get() = RuntimeEnvironment.getApplication() as FilterApp
    private val rule = Rule("@review-bot", app = SourceApp.GITHUB)
    private val title = "@Review-Bot wrote a review comment on your pull request"

    private fun notification(text: String) = Notification.Builder(app, "test")
        .setContentTitle(text).setContentText("private content @review-bot").build()

    @Test fun reviewTitleAndAppIsolation() {
        val actor = GitHubSender.read(notification(title))
        assertEquals(listOf("@Review-Bot"), actor.names)
        assertEquals(Verdict.BLOCK, decide(true, listOf(rule), actor, true))
        assertEquals(Verdict.KEEP, decide(true, listOf(rule.copy(enabled = false)), actor, true))
        assertEquals(Verdict.KEEP, decide(true, listOf(Rule(rule.name)), actor, true))
        assertEquals(Verdict.KEEP, decide(true, listOf(rule), actor.copy(app = SourceApp.SLACK), true))
        assertEquals(Verdict.OFF, decide(false, listOf(rule), actor, true))
        assertEquals(Verdict.PROTECTED, decide(true, listOf(rule), actor, false))
    }

    @Test fun ambiguousOrGroupedNotificationsAreKept() {
        listOf(notification("Repository update"), notification("@review-bot is in the body"),
            notification("@review-bot and @other commented on your issue"),
            notification(title).apply { flags = flags or Notification.FLAG_GROUP_SUMMARY },
            notification(title).apply { number = 2 },
            notification(title).apply { extras.putCharSequence(Notification.EXTRA_TITLE_BIG, "@other closed an issue") },
            notification(title).apply { extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES, arrayOf("one", "two")) }
        ).forEach {
            assertEquals(Verdict.UNKNOWN, decide(true, listOf(rule), GitHubSender.read(it), true))
        }
        val other = GitHubSender.read(notification("@review-bot2 commented on an issue"))
        assertEquals(Verdict.KEEP, decide(true, listOf(rule), other, true))
    }

    @Test fun legacyRulesAndHistoryStaySlack() {
        val prefs = app.getSharedPreferences("filter", Context.MODE_PRIVATE)
        prefs.edit().putString("rules", """[{"name":"@review-bot","on":false}]""")
            .putString("events", """[{"time":1,"names":["X"],"source":"test","unknown":false,"result":"KEEP"}]""")
            .apply()
        val store = FilterStore(app)
        assertEquals(Rule(rule.name, false), store.rules.single())
        assertEquals(SourceApp.SLACK, store.events.single().senders.app)
        store.saveRule(directRule(rule.app, RuleField.SENDER, rule.name))
        assertEquals(listOf(rule, Rule(rule.name, false)), FilterStore(app).rules)
    }

    @Test fun listenerOnlyStoresActorAndApp() {
        val service = Robolectric.buildService(SlackListener::class.java).create()
        app.store.saveRule(directRule(rule.app, RuleField.SENDER, rule.name))
        service.get().onNotificationPosted(StatusBarNotification("com.github.android", "com.github.android",
            2, null, 1000, 1, 0, notification(title), Process.myUserHandle(), 1L))
        val event = FilterStore(app).events.single()
        assertEquals(SourceApp.GITHUB, event.senders.app)
        assertEquals(Verdict.BLOCK, event.verdict)
        val saved = app.getSharedPreferences("filter", Context.MODE_PRIVATE).all.toString()
        assertFalse(saved.contains("private content"))
        assertFalse(saved.contains("pull request"))
        service.destroy()
    }
}
