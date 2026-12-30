package dev.galaxy.filter

import android.app.Notification
import android.app.Person
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationFactsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun builder() = Notification.Builder(app, "orders")
    private fun person(name: String) = Person.Builder().setName(name).build()
    private fun read(n: Notification, pkg: String = "example.shop"): NotificationFacts? {
        val sbn = StatusBarNotification(pkg, pkg, 1, null, 1000, 1, 0, n, Process.myUserHandle(), 1L)
        return extractFacts(app, sbn, setOf("team"))
    }

    @Test fun genericPackageUsesAvailableFieldsWithoutInventingSenders() {
        val n = builder().setContentTitle("  배송 시작  ").setContentText("오늘 도착")
            .setSubText("스토어").setCategory(Notification.CATEGORY_STATUS).build()
        val facts = requireNotNull(read(n))
        assertEquals("example.shop", facts.packageName)
        assertEquals(facts.packageName, facts.appLabel)
        assertEquals(SourceApp.OTHER, facts.senders.app)
        assertEquals(listOf("배송 시작"), facts.values[RuleField.TITLE])
        assertEquals(listOf("오늘 도착"), facts.values[RuleField.TEXT])
        assertEquals(listOf("스토어"), facts.values[RuleField.SUBTEXT])
        assertEquals(listOf("orders"), facts.values[RuleField.CHANNEL])
        assertEquals(listOf(Notification.CATEGORY_STATUS), facts.values[RuleField.CATEGORY])
        assertNull(facts.values[RuleField.SENDER])
        assertNull(facts.values[RuleField.CONVERSATION])
    }

    @Test fun structuredMessagesExposeConversationAndLatestText() {
        val n = builder().setStyle(Notification.MessagingStyle(person("Me"))
            .setGroupConversation(true).setConversationTitle("#Group")
            .addMessage("old", 1L, person("Alice"))
            .addMessage("@team hello", 2L, person("Bob"))).build()
        val facts = requireNotNull(read(n))
        assertEquals(listOf("Alice", "Bob"), facts.values[RuleField.SENDER])
        assertEquals(listOf("#Group"), facts.values[RuleField.CONVERSATION])
        assertEquals(listOf("@team hello"), facts.values[RuleField.TEXT])
        assertNull(facts.values[RuleField.TITLE])
        assertNull(facts.senders.channel)
        val slack = requireNotNull(read(n, "com.Slack"))
        assertEquals("#group", slack.senders.channel)
        assertEquals(SourceApp.SLACK, slack.senders.app)
    }

    @Test fun partialMessageGroupsNeverOfferAnAmbiguousSenderOrBody() {
        val n = builder().setStyle(Notification.MessagingStyle(person("Me"))
            .addMessage("hello", 1L, person("Alice"))).build()
        @Suppress("DEPRECATION")
        val first = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)!!.first()
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, arrayOf(first, Bundle()))
        val facts = requireNotNull(read(n))
        assertTrue(facts.senders.incomplete)
        assertNull(facts.values[RuleField.SENDER])
        assertNull(facts.values[RuleField.TEXT])
    }

    @Test fun githubHandleExtractionIsScopedToGitHub() {
        val n = builder().setContentTitle("@reviewer opened an issue").build()
        assertEquals(listOf("@reviewer"), read(n, "com.github.android")?.values?.get(RuleField.SENDER))
        assertNull(read(n)?.values?.get(RuleField.SENDER))
    }

    @Test fun expandedTextAndInboxLinesAreSeparateFromSummary() {
        val n = builder().setContentTitle("Title").setContentText("Short").build()
        n.extras.putCharSequence(Notification.EXTRA_BIG_TEXT, "Full text")
        n.extras.putCharSequence(Notification.EXTRA_TITLE_BIG, "  ")
        assertEquals(listOf("Full text"), read(n)?.values?.get(RuleField.TEXT))
        assertEquals(listOf("Title"), read(n)?.values?.get(RuleField.TITLE))
        n.extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES, arrayOf(" one ", "", "two", "two"))
        assertEquals(listOf("one", "two"), read(n)?.values?.get(RuleField.TEXT))
        n.extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES, Array<CharSequence>(50) { "line $it" })
        assertNull(read(n)?.values?.get(RuleField.TEXT))
    }

    @Test fun noTruncatedOrMalformedConditions() {
        val n = builder().build()
        n.extras.putCharSequence(Notification.EXTRA_TEXT, "a".repeat(20_000))
        assertNull(read(n)?.values?.get(RuleField.TEXT))
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, arrayOf(Bundle()))
        val malformed = requireNotNull(read(n))
        assertTrue(malformed.senders.incomplete)
        assertNull(malformed.values[RuleField.SENDER])
        assertNull(malformed.values[RuleField.TEXT])
        n.extras.clear()
        assertEquals(mapOf(RuleField.CHANNEL to listOf("orders")), read(n)?.values)
    }

    @Test fun skipOurOwnRemindersAndSummaryNotifications() {
        val n = builder().build()
        assertNull(read(n, app.packageName))
        assertNull(read(n, "dev.galaxy.filter"))
        assertNull(read(n, "dev.galaxy.filter.debug"))
        n.flags = n.flags or Notification.FLAG_GROUP_SUMMARY
        assertNull(read(n))
    }
}
