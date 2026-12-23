package com.possatstack.app.ui.wallet.seedphrase

import java.util.Locale
import kotlin.random.Random

class BackupQuiz private constructor(private val words: List<String>, val positions: List<Int>) {
    fun isSolvedBy(answers: List<String>): Boolean =
        answers.size == positions.size &&
            positions.zip(answers).all { (position, answer) ->
                words[position - 1] == answer.trim().lowercase(Locale.ROOT)
            }

    companion object {
        const val QUESTION_COUNT = 3

        fun of(
            words: List<String>,
            random: Random = Random.Default,
        ): BackupQuiz {
            require(words.size >= QUESTION_COUNT) { "A phrase needs at least $QUESTION_COUNT words" }
            return BackupQuiz(words, (1..words.size).shuffled(random).take(QUESTION_COUNT).sorted())
        }
    }
}
