package dev.galaxy.filter

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h840dp")
class DashboardTest {
    @get:org.junit.Rule val ui = createAndroidComposeRule<MainActivity>()

    @org.junit.Before fun seedLegacyRules() {
        ui.runOnIdle {
            val store = (ui.activity.application as FilterApp).store
            store.update(null, Rule("GitHub"))
            store.update(null, Rule("Linear"))
        }
    }

    @Test fun registerFromRecentSlackAndChangeInterval() = with(ui) {
        val app = activity.application as FilterApp
        runOnIdle {
            app.store.record(Event(1000, Senders(listOf("Example"), false, "test"), Verdict.KEEP))
        }
        onNodeWithText("Example").performScrollTo().performClick()
        onNodeWithText("반복 알림 설정").performClick()
        onAllNodes(hasSetTextAction())[0].assertTextContains("Example")
        onAllNodes(hasSetTextAction())[1].performTextReplacement("0")
        onNodeWithText("반복 알림 추가").assertIsNotEnabled()
        onAllNodes(hasSetTextAction())[1].performTextReplacement("3")
        onNodeWithText("반복 알림 추가").performScrollTo().performClick()
        runOnIdle { assertTrue(app.reminders.rules.single() == ReminderRule("Example", 3)) }
        onNodeWithText("Slack 반복 알림 · ", substring = true).performClick()
        onNodeWithText("Example · 3분마다").performClick()
        onNodeWithText("반복 알림 삭제").performScrollTo().performClick()
        runOnIdle { assertTrue(app.reminders.rules.isEmpty()) }
    }

    @Test fun permissionAndTheme() = with(ui) {
        onNodeWithText("알림 접근 필요").performClick()
        onNodeWithText("설정 열기").assertIsDisplayed()
        onNodeWithText("취소").performClick()
        onNodeWithContentDescription("더보기").performClick()
        onNodeWithText("화면 모드").performClick()
        onNodeWithText("다크 모드").performClick()
        runOnIdle {
            val prefs = activity.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
            assertTrue(prefs.getString("theme", null) == "다크 모드")
        }
    }

    @Test fun registerGroupFromMenu() = with(ui) {
        onNodeWithContentDescription("더보기").performClick()
        onNodeWithText("그룹 멘션").performClick()
        onNode(hasSetTextAction()).performTextInput("@channel")
        onNodeWithText("저장").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextReplacement("@Team")
        onNodeWithText("저장").performClick()
        runOnIdle { assertTrue(FilterStore(activity).groups == setOf("team")) }
        onNodeWithContentDescription("더보기").performClick()
        onNodeWithText("그룹 멘션").performClick()
        onNodeWithText("@team").assertIsDisplayed()
        onNodeWithText("삭제").performClick()
        onNodeWithText("저장").performClick()
        runOnIdle { assertTrue(FilterStore(activity).groups.isEmpty()) }
    }

    @Test fun gitHubRuleTabAndAccountEntry() = with(ui) {
        onAllNodesWithText("GitHub").onFirst().performClick()
        onNodeWithContentDescription("Linear 차단").assertDoesNotExist()
        onNodeWithContentDescription("발신인 추가").performClick()
        onNode(hasSetTextAction()).performTextInput("review-bot")
        onNodeWithText("저장").performClick()
        onNodeWithContentDescription("@review-bot 차단").assertIsOn()
        runOnIdle { assertTrue(FilterStore(activity).rules.contains(Rule("@review-bot", app = SourceApp.GITHUB))) }
        onNodeWithText("Slack").performClick()
        onNodeWithContentDescription("@review-bot 차단").assertDoesNotExist()
        onNodeWithContentDescription("Linear 차단").assertIsOn()
        Unit
    }

    @Test fun gitHubHistoryCreatesOnlyGitHubRule() = with(ui) {
        val store = (activity.application as FilterApp).store
        runOnIdle {
            store.record(Event(1000, Senders(listOf("@example"), false, "test", app = SourceApp.GITHUB), Verdict.KEEP))
        }
        onNodeWithText("@example").performScrollTo().performClick()
        onNodeWithText("차단 목록에 추가").performClick()
        runOnIdle { assertTrue(store.rules.contains(Rule("@example", app = SourceApp.GITHUB))) }
    }

    @Test fun manageRulesFromHome() = with(ui) {
        onNodeWithContentDescription("GitHub 차단").assertIsOn().performClick().assertIsOff()
        onNodeWithContentDescription("발신인 추가").performClick()
        onNode(hasSetTextAction()).performTextInput(" github ")
        onNodeWithText("저장").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextReplacement("Jira")
        onNodeWithText("저장").performClick()
        onNodeWithContentDescription("Jira 차단").assertIsOn()
        onNodeWithText("Jira").performClick()
        onNodeWithText("목록에서 삭제").performClick()
        onNodeWithText("Jira").assertDoesNotExist()
    }

    @Test fun historyFiltersAndAddsRule() = with(ui) {
        val store = (activity.application as FilterApp).store
        runOnIdle {
            store.record(Event(1000, Senders(listOf("Jira"), false, "test"), Verdict.KEEP))
            store.record(Event(2000, Senders(listOf("GitHub"), false, "test"), Verdict.BLOCK))
        }
        onNodeWithText("전체 보기", substring = true).performClick()
        onAllNodesWithText("허용").onFirst().performClick()
        onNodeWithText("GitHub").assertDoesNotExist()
        onNodeWithText("Jira").performClick()
        onNodeWithText("차단 목록에 추가").performClick()
        runOnIdle { assertTrue(store.rules.toString(), store.rules.contains(Rule("Jira"))) }
        onNodeWithContentDescription("뒤로").performClick()
        onNodeWithContentDescription("Jira 차단").assertIsOn()
        Unit
    }

    @Test fun addChannelFromHistoryAndManageIt() = with(ui) {
        val store = (activity.application as FilterApp).store
        runOnIdle {
            store.record(Event(1000, Senders(listOf("Example"), false, "test", channel = "#team"), Verdict.KEEP))
        }
        onNodeWithText("Slack · #team").performScrollTo().performClick()
        onNodeWithText("#team 차단하기").performClick()
        onNodeWithText("저장").performClick()
        runOnIdle { assertTrue(store.channels == mapOf("#team" to true)) }
        onNodeWithContentDescription("더보기").performClick()
        onNodeWithText("Slack 채널 차단").performClick()
        onNode(hasSetTextAction()).performTextInput("Team")
        onNodeWithText("저장").assertIsNotEnabled()
        onNodeWithText("삭제").performClick()
        onNode(hasSetTextAction()).performTextReplacement("Build")
        onNodeWithText("추가").performClick()
        onNodeWithText("#build").assertIsDisplayed()
        onNodeWithContentDescription("#build 차단").assertIsOn().performClick().assertIsOff()
        onNodeWithText("저장").performClick()
        runOnIdle { assertTrue(FilterStore(activity).channels == mapOf("#build" to false)) }
    }
}
