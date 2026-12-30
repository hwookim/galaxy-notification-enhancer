package dev.galaxy.filter

import android.app.Notification
import android.app.Person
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
class RuleMigrationTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val slack = SourceApp.SLACK

    @Test fun mergesOnceWithoutEnablingAnalysisOrResurrectingDeletedRules() {
        val previous = SampleRule(slack.packageName, slack.label,
            listOf(Condition(RuleField.SENDER, MatchMode.EXACT, "Example")), RuleAction.ALLOW)
        val prefs = app.getSharedPreferences("filter", 0)
        prefs.edit().putBoolean("captureAll", false).putString("sampleRules", encodeRules(listOf(previous)))
            .putString("rules", """[{"name":"Bot","on":true},{"name":"@test","on":false,"app":"GITHUB"}]""")
            .putString("channels", """{"#team":true,"#other":false}""")
            .putStringSet("groups", setOf("dev", "ops")).apply()
        val repeats = app.getSharedPreferences("reminders", 0)
        repeats.edit().putString("rules", """[{"name":"Example","minutes":7,"enabled":true},
            {"name":"Away","minutes":9,"enabled":false}]""").apply()
        val store = FilterStore(app)
        assertFalse(store.captureAll)
        assertEquals(9, store.sampleRules.size)
        assertEquals(store.sampleRules, FilterStore(app).sampleRules)
        assertFalse(prefs.contains("rules"))
        assertFalse(repeats.contains("rules"))
        assertEquals(previous, store.sampleRules.first())
        assertEquals(setOf("dev", "ops"), store.groups)
        assertEquals(mapOf("#team" to true, "#other" to false), store.channels)
        assertEquals(Verdict.BLOCK, store.verdict(Senders(listOf("Bot(봇)"), false, "test"), true))
        assertEquals(Verdict.KEEP, store.verdict(Senders(listOf("@test"), false, "test", app = SourceApp.GITHUB), true))
        val sample = NotificationFacts(slack.packageName, slack.label, mapOf(RuleField.SENDER to listOf("Example")),
            Senders(listOf("Example"), false, "test"))
        assertEquals(7, store.evaluate(sample, true).reminder?.minutes)
        assertNull(store.evaluate(sample.copy(profileSerial = 1), true).reminder)
        assertFalse(store.sampleRules.single { it.minutes == 9 }.enabled)
        store.capture(true)
        assertEquals(Verdict.ALLOW, store.evaluate(sample, true).verdict)
        store.sampleRules.filter { it.direct }.forEach { store.deleteRule(it.id) }
        assertEquals(listOf(previous), FilterStore(app).sampleRules)
    }

    private fun facts(vararg body: String, group: Boolean = true): NotificationFacts {
        fun person(name: String) = Person.Builder().setName(name).build()
        val style = Notification.MessagingStyle(person("Self")).setGroupConversation(group)
        body.forEach { style.addMessage(it, 1L, person("Example")) }
        val n = Notification.Builder(app, "test").setStyle(style).build()
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(slack.packageName, slack.packageName, 2, null, 1000, 1,
            0, n, Process.myUserHandle(), 1L)
        return requireNotNull(extractFacts(app, sbn, emptySet()))
    }

    @Test fun groupCanCombineWithSenderAndRejectsDmOrMixedMentions() {
        val rule = SampleRule(slack.packageName, slack.label, listOf(
            Condition(RuleField.SENDER, MatchMode.EXACT, "Example"),
            Condition(RuleField.GROUP, MatchMode.EXACT, "@dev")), RuleAction.BLOCK)
        assertTrue(rule.matches(facts("@dev hello", "<!subteam^S123|@dev> hello")))
        assertFalse(rule.matches(facts("@dev hello", group = false)))
        assertFalse(rule.matches(facts("@dev hello @person")))
        assertFalse(rule.matches(facts("@dev hello", "hello")))
        assertFalse(rule.matches(facts("@dev hello", "@ops hello")))
        assertFalse(rule.matches(facts("@here hello")))
        assertFalse(rule.matches(facts("@dev hello…")))
    }

    @Test fun directRepeatRespectsScopeAndSurvivesFilterToggle() {
        val store = FilterStore(app)
        val rule = directRule(slack, RuleField.SENDER, "Tester", RuleAction.REPEAT)
        store.saveRule(rule)
        val names = listOf("Another", " tester ")
        val sample = NotificationFacts(slack.packageName, slack.label, mapOf(RuleField.SENDER to names),
            Senders(names, false, "test"))
        assertNotNull(store.evaluate(sample, true).reminder)
        assertNull(store.evaluate(sample.copy(packageName = SourceApp.GITHUB.packageName), true).reminder)
        assertNull(store.evaluate(sample.copy(senders = sample.senders.copy(incomplete = true)), true).reminder)
        assertNull(store.evaluate(sample.copy(values = mapOf(RuleField.SENDER to listOf("Tester2"))), true).reminder)
        store.toggle(false)
        assertNotNull(store.evaluate(sample, true).reminder)
        store.saveRule(rule.copy(enabled = false))
        assertNull(store.evaluate(sample, true).reminder)
    }
}
