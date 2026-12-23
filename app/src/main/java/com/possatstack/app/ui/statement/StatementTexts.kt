package com.possatstack.app.ui.statement

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.possatstack.app.R
import com.possatstack.app.statement.EntryStatus
import com.possatstack.app.statement.EntryType
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.statement.StatementPeriod
import com.possatstack.app.statement.StatementTotal
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.history.MovementAmount
import com.possatstack.app.wallet.lightning.KeptIn

@StringRes
internal fun StatementPeriod.label(): Int =
    when (this) {
        StatementPeriod.TODAY -> R.string.today
        StatementPeriod.WEEK -> R.string.statement_week
        StatementPeriod.MONTH -> R.string.statement_month
        StatementPeriod.ALL -> R.string.statement_always
    }

@StringRes
internal fun StatementFilter.label(): Int =
    when (this) {
        StatementFilter.ALL -> R.string.statement_all
        StatementFilter.SALES -> R.string.tab_sales
        StatementFilter.SENDS -> R.string.sends_title
        StatementFilter.CONVERSIONS -> R.string.statement_conversions
        StatementFilter.PAYOUTS -> R.string.payouts_title
    }

@StringRes
internal fun StatementEntry.title(): Int =
    when (type) {
        EntryType.SALE -> R.string.sale_title
        EntryType.RECEIPT -> R.string.statement_receipt
        EntryType.SEND -> R.string.statement_send
        EntryType.REFUND -> R.string.statement_refund
        EntryType.CONVERSION ->
            when (movement?.conversion?.from) {
                is MovementAmount.Bitcoin -> R.string.statement_to_dollar
                is MovementAmount.Dollar -> R.string.statement_to_bitcoin
                else -> R.string.statement_conversion
            }
        EntryType.CONVERSION_RETURNED -> R.string.statement_conversion_returned
        EntryType.PAYOUT -> R.string.statement_payout
        EntryType.OTHER -> R.string.statement_other
    }

@StringRes
internal fun EntryStatus.label(): Int? =
    when (this) {
        EntryStatus.DONE -> null
        EntryStatus.PENDING -> R.string.send_status_pending
        EntryStatus.RETURNED -> R.string.payout_status_refunded
        EntryStatus.UNCONFIRMED -> R.string.payout_status_unconfirmed
    }

@Composable
internal fun StatementEntry.note(): String? =
    when {
        type == EntryType.SALE -> saleNote()
        payout != null -> "${payout.asset.name} · ${payout.network.label}"
        else -> description
    }

@Composable
private fun StatementEntry.saleNote(): String? {
    val converted = movement?.conversion?.to
    return when {
        converted != null -> stringResource(R.string.statement_became, amountText(converted))
        movement?.keptIn == KeptIn.CONVERTING -> stringResource(R.string.statement_converting)
        movement?.keptIn == KeptIn.BITCOIN -> stringResource(R.string.statement_kept_bitcoin)
        else -> description
    }
}

@Composable
internal fun StatementEntry.mainAmount(): String {
    val conversion = movement?.conversion
    if (type == EntryType.CONVERSION && conversion != null) return amountText(conversion.to)
    val text = chargedText()
    return when {
        type == EntryType.CONVERSION || type == EntryType.CONVERSION_RETURNED -> text
        isIncoming -> stringResource(R.string.statement_plus, text)
        else -> stringResource(R.string.statement_minus, text)
    }
}

@Composable
internal fun StatementEntry.secondAmount(): String? {
    val conversion = movement?.conversion
    return when {
        type == EntryType.CONVERSION && conversion != null -> amountText(conversion.from)
        fiat != null -> amountText(amount).takeIf { it != chargedText() }
        else -> null
    }
}

@Composable
private fun StatementEntry.chargedText(): String = fiat?.let { fiatText(it) } ?: amountText(amount)

@Composable
internal fun amountText(amount: MovementAmount): String =
    when (amount) {
        is MovementAmount.Bitcoin -> satsText(amount.sats)
        is MovementAmount.Dollar ->
            if (amount.amount > DollarAmount.ZERO && amount.amount.cents == 0L) {
                stringResource(R.string.statement_less_than, dollarText(DollarAmount.ofCents(1L)))
            } else {
                dollarText(amount.amount)
            }
        is MovementAmount.Token -> amount.text
    }

@Composable
internal fun totalText(total: StatementTotal): String {
    val dollars = total.dollars.takeIf { it > DollarAmount.ZERO }?.let { amountText(MovementAmount.Dollar(it)) }
    val sats = total.sats.takeIf { it > 0 }?.let { satsText(it) }
    return listOfNotNull(dollars, sats).joinToString(" + ").ifEmpty { satsText(0) }
}
