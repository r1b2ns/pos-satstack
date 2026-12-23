package com.possatstack.app.ui.wallet.seedphrase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BackupQuizTest {
    private val words = List(12) { "word${it + 1}" }

    private fun answersFor(quiz: BackupQuiz) = quiz.positions.map { "word$it" }

    @Test
    fun `asks for three different words in order`() {
        repeat(200) { seed ->
            val positions = BackupQuiz.of(words, Random(seed)).positions
            assertEquals(3, positions.toSet().size)
            assertEquals(positions.sorted(), positions)
            assertTrue(positions.all { it in 1..12 })
        }
    }

    @Test
    fun `accepts the right words ignoring case and spaces`() {
        val quiz = BackupQuiz.of(words)
        assertTrue(quiz.isSolvedBy(answersFor(quiz).map { "  ${it.uppercase()} " }))
    }

    @Test
    fun `refuses a wrong, swapped or missing word`() {
        val quiz = BackupQuiz.of(words)
        val right = answersFor(quiz)
        assertFalse(quiz.isSolvedBy(right.reversed()))
        assertFalse(quiz.isSolvedBy(listOf(right[0], right[1], "")))
        assertFalse(quiz.isSolvedBy(right.take(2)))
    }

    @Test
    fun `needs a real phrase`() {
        assertThrows(IllegalArgumentException::class.java) { BackupQuiz.of(listOf("")) }
    }
}
