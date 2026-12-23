package com.possatstack.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.possatstack.app.R
import com.possatstack.app.util.FiatFormatter
import com.possatstack.app.util.SatsFormatter
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount

@Composable
fun satsText(sats: Long): String = stringResource(R.string.sats_value, SatsFormatter.format(sats))

@Composable
fun fiatText(amount: FiatAmount?): String =
    amount?.let(FiatFormatter::format) ?: stringResource(R.string.value_unavailable)

@Composable
fun dollarText(amount: DollarAmount): String =
    stringResource(R.string.dollar_value, FiatFormatter.formatNumber(FiatAmount(amount.cents, CurrencyCode.USD)))

@Composable
fun wholeDollarText(amount: DollarAmount): String = stringResource(R.string.dollar_whole_value, amount.cents / 100)

@Composable
fun rateText(rate: ExchangeRate): String =
    stringResource(R.string.rate_per_btc, FiatFormatter.formatRate(rate.btcPrice, rate.currency))
