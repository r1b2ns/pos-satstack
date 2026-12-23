package com.possatstack.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.settings.SettingsViewModel

@Composable
fun StoreSetupScreen(
    buttonLabel: String,
    onSaved: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    var name by rememberSaveable { mutableStateOf(viewModel.profile.value?.name.orEmpty()) }
    val save = { if (viewModel.saveStore(name)) onSaved() }

    Column(modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(SettingsViewModel.MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.store_name)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = stringResource(R.string.store_currency_usd),
                onValueChange = {},
                readOnly = true,
                enabled = false,
                label = { Text(stringResource(R.string.store_currency)) },
                supportingText = { Text(stringResource(R.string.store_currency_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            InfoBanner(stringResource(R.string.store_custody_hint))
        }
        PrimaryButton(
            label = buttonLabel,
            enabled = name.isNotBlank(),
            onClick = save,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}
