package com.possatstack.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.ui.wallet.seedphrase.BackupQuiz
import com.possatstack.app.ui.wallet.seedphrase.BackupQuizContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BackupQuizScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun wrongWordIsRefusedAndTheRightOnesPass() {
        val quiz = BackupQuiz.of(List(12) { "word${it + 1}" })
        var solved = 0
        compose.setContent { PosTheme { BackupQuizContent(quiz, onSolved = { solved++ }, onShowWords = {}) } }
        val check = compose.onNodeWithText(context.getString(R.string.backup_quiz_check))
        check.assertIsNotEnabled()

        quiz.positions.forEach { type(it, "wrong") }
        check.performClick()
        compose.onNodeWithText(context.getString(R.string.backup_quiz_mistake)).performScrollTo().assertIsDisplayed()
        assertEquals(0, solved)

        quiz.positions.forEach { type(it, "word$it") }
        check.performClick()
        compose.waitForIdle()
        assertEquals(1, solved)
    }

    private fun type(
        position: Int,
        text: String,
    ) {
        compose.onNodeWithText(context.getString(R.string.backup_quiz_word, position))
            .performScrollTo()
            .performTextReplacement(text)
    }
}
