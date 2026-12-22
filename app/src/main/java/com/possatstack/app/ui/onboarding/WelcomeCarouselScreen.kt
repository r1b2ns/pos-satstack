package com.possatstack.app.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.possatstack.app.R
import com.possatstack.app.ui.components.IntroCarousel
import com.possatstack.app.ui.components.IntroStep
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.SecondaryButton

@Composable
fun WelcomeCarouselScreen(
    onCreateWallet: () -> Unit,
    onRestoreWallet: () -> Unit,
) {
    val steps =
        listOf(
            IntroStep(
                icon = Icons.Default.Bolt,
                title = stringResource(R.string.welcome_step1_title),
                description = stringResource(R.string.welcome_step1_description),
            ),
            IntroStep(
                icon = Icons.Default.Key,
                title = stringResource(R.string.welcome_step2_title),
                description = stringResource(R.string.welcome_step2_description),
            ),
            IntroStep(
                icon = Icons.Default.PointOfSale,
                title = stringResource(R.string.welcome_step3_title),
                description = stringResource(R.string.welcome_step3_description),
            ),
        )

    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        IntroCarousel(steps = steps, modifier = Modifier.weight(1f))
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PrimaryButton(label = stringResource(R.string.create_my_wallet), onClick = onCreateWallet)
            SecondaryButton(label = stringResource(R.string.already_have_wallet), onClick = onRestoreWallet)
        }
    }
}
