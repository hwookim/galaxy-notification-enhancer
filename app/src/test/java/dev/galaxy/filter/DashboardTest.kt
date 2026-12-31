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

    @Test fun sleepSetupAndRuleMode() = with(ui) {
        onNodeWithText("수면 모드", substring = true).performClick()
        onNodeWithText("방해 금지 접근 허용").performScrollTo().assertIsDisplayed()
        onNodeWithText("취소").performScrollTo().performClick()
        onNodeWithContentDescription("규칙 추가").performScrollTo().performClick()
        onNodeWithText("Slack").performClick()
        onNodeWithTag("direct-value").performTextReplacement("Example")
        onNodeWithTag("action-ALLOW").performScrollTo().performClick()
        onNodeWithTag("scope-SLEEP").performScrollTo().performClick()
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle { assertTrue(FilterStore(activity).sampleRules.single().mode == RuleMode.SLEEP) }
    }

    @Test fun menuContainsOnlyGeneralSettingsAndAbout() = with(ui) {
        onNodeWithContentDescription("더보기").performClick()
        listOf("Slack 반복 알림", "그룹 멘션", "Slack 채널 차단", "차단 목록").forEach {
            onNodeWithText(it).assertDoesNotExist()
        }
        onNodeWithText("알림 분석 설정").assertIsDisplayed()
        onNodeWithText("앱 정보").performClick()
        onNodeWithText("Notification Enhancer · v", substring = true).assertIsDisplayed()
        Unit
    }

    @Test fun addGroupAndToggleItWithoutAllAppAnalysis() = with(ui) {
        onNodeWithContentDescription("규칙 추가").performClick()
        onNodeWithText("Slack").performClick()
        onNodeWithTag("field-GROUP").performClick()
        onNodeWithTag("direct-value").performTextReplacement("@channel")
        onNodeWithText("규칙 저장").assertIsNotEnabled()
        onNodeWithTag("direct-value").performTextReplacement("@Team")
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle { assertTrue(FilterStore(activity).groups == setOf("team")) }
        onNodeWithContentDescription("Slack 차단 규칙").performScrollTo().performClick()
        runOnIdle { assertTrue(FilterStore(activity).groups.isEmpty()) }
    }

    @Test fun slackHistoryToRepeatAndDelete() = with(ui) {
        val store = (activity.application as FilterApp).store
        runOnIdle { store.record(Event(1000, Senders(listOf("Example"), false, "test"), Verdict.KEEP)) }
        onNodeWithText("Example").performScrollTo().performClick()
        onNodeWithTag("direct-value").assertTextContains("Example")
        onNodeWithTag("action-REPEAT").performScrollTo().performClick()
        onNodeWithTag("repeat-minutes").performScrollTo().performTextReplacement("3")
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        val saved = runOnIdle { store.sampleRules.single() }
        assertTrue(saved.direct && saved.minutes == 3 && saved.action == RuleAction.REPEAT)
        onNodeWithTag("sample-rule-${saved.id}").performScrollTo().performClick()
        onNodeWithText("규칙 삭제").performScrollTo().performClick()
        onNodeWithText("삭제").performClick()
        runOnIdle { assertTrue(store.sampleRules.isEmpty()) }
    }

    @Test fun githubManualInputValidatesAccount() = with(ui) {
        onNodeWithContentDescription("규칙 추가").performClick()
        onNodeWithText("GitHub").performClick()
        onNodeWithTag("field-GROUP").assertDoesNotExist()
        onNodeWithTag("direct-value").performTextReplacement("review-bot")
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle { assertTrue(FilterStore(activity).rules.single() == Rule("@review-bot", app = SourceApp.GITHUB)) }
    }

    @Test fun historyFilterAndChannelRule() = with(ui) {
        val store = (activity.application as FilterApp).store
        runOnIdle {
            store.record(Event(1000, Senders(listOf("Example"), false, "test", channel = "#team"), Verdict.KEEP))
            store.record(Event(2000, Senders(listOf("Bot"), false, "test"), Verdict.BLOCK))
        }
        onNodeWithText("전체 보기", substring = true).performClick()
        onAllNodesWithText("허용").onFirst().performClick()
        onNodeWithText("Bot").assertDoesNotExist()
        onNodeWithText("Example").performClick()
        onNodeWithTag("field-CONVERSATION").performClick()
        onNodeWithTag("direct-value").assertTextContains("#team")
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle { assertTrue(store.channels == mapOf("#team" to true)) }
    }

    @Test fun addCustomModeAndUseItInEscalatingRule() = with(ui) {
        onNodeWithText("수면 모드", substring = true).performClick()
        onNodeWithText("모드 추가").performScrollTo().performClick()
        onNodeWithTag("mode-name").performTextReplacement("집중")
        onNodeWithTag("auto-mode").performClick()
        onNodeWithText("모드 저장").assertIsNotEnabled()
        onNodeWithTag("auto-mode").performClick()
        onNodeWithText("모드 저장").performScrollTo().performClick()
        val mode = runOnIdle { FilterStore(activity).modes.single { it.name == "집중" } }
        onNodeWithText("취소").performScrollTo().performClick()
        onNodeWithContentDescription("규칙 추가").performScrollTo().performClick()
        onNodeWithText("Slack").performClick()
        onNodeWithTag("direct-value").performTextReplacement("Example")
        onNodeWithTag("action-REPEAT").performScrollTo().performClick()
        onNodeWithTag("scope-SLEEP").performScrollTo().performClick()
        onNodeWithTag("profile-${mode.id}").performScrollTo().performClick()
        onNodeWithTag("repeat-minutes").performScrollTo().performTextReplacement("3")
        onNodeWithTag("staged").performScrollTo().performClick()
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle {
            val rule = FilterStore(activity).sampleRules.single()
            assertTrue(rule.modeId == mode.id && rule.escalation == Escalation(5, 10, 2))
        }
    }
}
