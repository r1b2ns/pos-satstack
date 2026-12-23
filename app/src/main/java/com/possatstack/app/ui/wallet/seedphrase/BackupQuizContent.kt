package com.possatstack.app.ui.wallet.seedphrase

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted

@Composable
fun BackupQuizContent(
    quiz: BackupQuiz,
    onSolved: () -> Unit,
    onShowWords: () -> Unit,
) {
    val answers = remember(quiz) { mutableStateListOf(*Array(quiz.positions.size) { "" }) }
    var hasMistake by remember(quiz) { mutableStateOf(false) }

    BackHandler(onBack = onShowWords)

    Column(modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.backup_quiz_title),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = PosInk,
            )
            Text(text = stringResource(R.string.backup_quiz_message), fontSize = 15.sp, color = PosMuted)
            quiz.positions.forEachIndexed { index, position ->
                OutlinedTextField(
                    value = answers[index],
                    onValueChange = {
                        answers[index] = it
                        hasMistake = false
                    },
                    label = { Text(stringResource(R.string.backup_quiz_word, position)) },
                    singleLine = true,
                    isError = hasMistake,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password,
                            imeAction = if (index == quiz.positions.lastIndex) ImeAction.Done else ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (hasMistake) InfoBanner(text = stringResource(R.string.backup_quiz_mistake), isWarning = true)
        }
        SecondaryButton(
            label = stringResource(R.string.backup_quiz_show_words),
            onClick = onShowWords,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        PrimaryButton(
            label = stringResource(R.string.backup_quiz_check),
            onClick = { if (quiz.isSolvedBy(answers)) onSolved() else hasMistake = true },
            enabled = answers.all { it.isNotBlank() },
        )
    }
}
