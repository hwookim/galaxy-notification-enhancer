package dev.galaxy.filter

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h840dp")
class RuleComposerTest {
    @get:org.junit.Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun openRecent(lines: List<String> = listOf("Sale today")): FilterStore {
        val store = (ui.activity.application as FilterApp).store
        val senders = Senders(emptyList(), true, "test", app = SourceApp.OTHER)
        val facts = NotificationFacts("example.shop", "Shop", mapOf(
            RuleField.TITLE to listOf("Fresh offers"),
            RuleField.TEXT to lines
        ), senders)
        ui.runOnIdle {
            store.capture(true)
            store.record(Event(1000L, senders, Verdict.KEEP, facts))
        }
        ui.onNodeWithText("Fresh offers").performScrollTo().performClick()
        return store
    }

    @Test fun configureCooldownThenChangeToBatch() = with(ui) {
        val store = openRecent()
        onNodeWithTag("app-only").performScrollTo().performClick()
        onNodeWithTag("action-COOLDOWN").performScrollTo().performClick()
        onNodeWithTag("repeat-minutes").performScrollTo().performTextReplacement("61")
        onNodeWithText("규칙 저장").assertIsNotEnabled()
        onNodeWithTag("repeat-minutes").performTextReplacement("15")
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        onNodeWithText("Shop · 15분 쿨다운").performScrollTo().performClick()
        onNodeWithTag("action-BATCH").performScrollTo().performClick()
        onNodeWithText("변경 저장").performScrollTo().performClick()
        runOnIdle { assertEquals(RuleAction.BATCH, store.sampleRules.single().action) }
        onNodeWithText("Shop · 15분마다 모아서 받기").performScrollTo().assertIsDisplayed()
        Unit
    }

    @Test fun combineFieldsRefineKeywordEditAndDelete() = with(ui) {
        val store = openRecent()
        onNodeWithText("규칙 저장").assertIsNotEnabled()
        onNodeWithTag("candidate-SENDER-0").assertDoesNotExist()
        onNodeWithTag("candidate-TITLE-0").performScrollTo().performClick()
        onNodeWithTag("candidate-TEXT-0").performScrollTo().performClick()
        onNodeWithTag("mode-TEXT-CONTAINS").performScrollTo().performClick()
        onNodeWithTag("value-TEXT").performScrollTo().performTextReplacement("  ")
        onNodeWithText("규칙 저장").assertIsNotEnabled()
        onNodeWithTag("value-TEXT").performTextReplacement("Sale")
        onNodeWithText("선택한 알림과 일치해요.").performScrollTo().assertIsDisplayed()
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        val saved = runOnIdle { store.sampleRules.single() }
        assertEquals("example.shop", saved.packageName)
        assertEquals(RuleAction.BLOCK, saved.action)
        assertEquals(listOf(
            Condition(RuleField.TITLE, MatchMode.EXACT, "Fresh offers"),
            Condition(RuleField.TEXT, MatchMode.CONTAINS, "Sale")
        ), saved.conditions)
        onNodeWithTag("sample-rule-${saved.id}").performScrollTo().performClick()
        onNodeWithTag("action-REPEAT").performScrollTo().performClick()
        onNodeWithTag("repeat-minutes").performScrollTo().performTextReplacement("0")
        onNodeWithText("변경 저장").assertIsNotEnabled()
        onNodeWithTag("repeat-minutes").performTextReplacement("3")
        onNodeWithText("변경 저장").performScrollTo().performClick()
        runOnIdle {
            assertEquals(saved.copy(action = RuleAction.REPEAT, minutes = 3), store.sampleRules.single())
        }
        onNodeWithTag("sample-rule-${saved.id}").performScrollTo().performClick()
        onNodeWithText("규칙 삭제").performScrollTo().performClick()
        onNodeWithText("삭제").performClick()
        runOnIdle { assertTrue(store.sampleRules.isEmpty()) }
    }

    @Test fun restoreChosenCandidateWhenLeavingAppScope() = with(ui) {
        openRecent(listOf("First item", "Second item"))
        onNodeWithTag("candidate-TEXT-1").performScrollTo().performClick()
        onNodeWithTag("app-only").performScrollTo().performClick()
        onNodeWithTag("app-only").performScrollTo().performClick()
        onNodeWithTag("candidate-TEXT-0").assertIsOff()
        onNodeWithTag("candidate-TEXT-1").assertIsOn()
        onNodeWithTag("value-TEXT").assertTextContains("Second item")
        Unit
    }

    @Test fun requireExplicitAppScopeAndRejectDuplicateCriteria() = with(ui) {
        val store = openRecent()
        onNodeWithTag("app-only").assertIsOff().performScrollTo().performClick()
        onNodeWithTag("candidate-TITLE-0").assertDoesNotExist()
        onNodeWithTag("action-ALLOW").performScrollTo().performClick()
        onNodeWithText("규칙 저장").performScrollTo().performClick()
        runOnIdle {
            val saved = store.sampleRules.single()
            assertEquals(RuleAction.ALLOW, saved.action)
            assertTrue(saved.conditions.isEmpty())
        }
        onNodeWithText("Fresh offers").performScrollTo().performClick()
        onNodeWithTag("app-only").performScrollTo().performClick()
        onNodeWithText("규칙 저장").assertIsNotEnabled()
        onNodeWithTag("app-only").performScrollTo().performClick()
        onNodeWithTag("candidate-TITLE-0").performScrollTo().performClick()
        onNodeWithText("규칙 저장").assertIsEnabled()
        Unit
    }
}
