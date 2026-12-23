package com.possatstack.app.ui.statement

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.possatstack.app.R
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.rateText
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate

@Composable
internal fun ConversionRows(conversion: MovementConversion) {
    KeyValueRow(stringResource(R.string.statement_converted_from), amountText(conversion.from))
    KeyValueRow(stringResource(R.string.statement_converted_to), amountText(conversion.to))
    KeyValueRow(
        label = stringResource(R.string.statement_conversion_fee),
        value =
            conversion.fees.map { amountText(it) }.joinToString(" + ")
                .ifEmpty { stringResource(R.string.statement_fee_unknown) },
    )
    conversion.dollarsPerBitcoin?.let {
        KeyValueRow(
            stringResource(R.string.statement_conversion_price),
            rateText(ExchangeRate(CurrencyCode.USD, it, "", 0L)),
        )
    }
}
