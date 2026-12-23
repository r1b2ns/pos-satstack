package com.possatstack.app.ui.send

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.possatstack.app.R
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.send.SendFailure
import com.possatstack.app.wallet.send.SendRecord

@StringRes
internal fun SendProblem.title(): Int =
    when (this) {
        SendProblem.NO_NETWORK -> R.string.problem_network_title
        SendProblem.STARTING -> R.string.problem_starting_title
        SendProblem.NO_WALLET -> R.string.problem_wallet_title
        SendProblem.NO_RATE -> R.string.problem_rate_title
        SendProblem.UNKNOWN_CODE -> R.string.send_problem_unknown_title
        SendProblem.ON_CHAIN, SendProblem.SPARK, SendProblem.BOLT12 -> R.string.send_problem_unsupported_title
        SendProblem.EXPIRED -> R.string.send_problem_expired_title
        SendProblem.WRONG_NETWORK -> R.string.send_problem_network_title
        SendProblem.OWN_INVOICE -> R.string.send_problem_own_title
        SendProblem.ALREADY_PAID -> R.string.send_problem_paid_title
        SendProblem.IN_PROGRESS -> R.string.wallet_send_pending_title
        SendProblem.AMOUNT_OUT_OF_RANGE -> R.string.send_problem_amount_title
        SendProblem.RECIPIENT_UNAVAILABLE -> R.string.send_problem_recipient_title
        SendProblem.REFUND_TOO_HIGH -> R.string.send_problem_refund_title
        SendProblem.NO_FUNDS -> R.string.send_problem_funds_title
        SendProblem.OTHER -> R.string.problem_other_title
    }

@StringRes
internal fun SendProblem.message(): Int =
    when (this) {
        SendProblem.NO_NETWORK -> R.string.problem_network_message
        SendProblem.STARTING -> R.string.problem_starting_message
        SendProblem.NO_WALLET -> R.string.problem_wallet_message
        SendProblem.NO_RATE -> R.string.problem_rate_message
        SendProblem.UNKNOWN_CODE -> R.string.send_problem_unknown_message
        SendProblem.ON_CHAIN -> R.string.send_problem_onchain_message
        SendProblem.SPARK -> R.string.send_problem_spark_message
        SendProblem.BOLT12 -> R.string.send_problem_bolt12_message
        SendProblem.EXPIRED -> R.string.send_problem_expired_message
        SendProblem.WRONG_NETWORK -> R.string.send_problem_network_message
        SendProblem.OWN_INVOICE -> R.string.send_problem_own_message
        SendProblem.ALREADY_PAID -> R.string.send_problem_paid_message
        SendProblem.IN_PROGRESS -> R.string.send_problem_progress_message
        SendProblem.AMOUNT_OUT_OF_RANGE -> R.string.send_problem_amount_message
        SendProblem.RECIPIENT_UNAVAILABLE -> R.string.send_problem_recipient_message
        SendProblem.REFUND_TOO_HIGH -> R.string.send_problem_refund_message
        SendProblem.NO_FUNDS -> R.string.send_problem_funds_message
        SendProblem.OTHER -> R.string.problem_other_message
    }

@StringRes
internal fun SendFailure?.message(): Int =
    when (this) {
        SendFailure.INSUFFICIENT_FUNDS -> R.string.send_failed_funds
        SendFailure.EXPIRED -> R.string.send_problem_expired_message
        SendFailure.FEE_CHANGED -> R.string.send_failed_fee
        SendFailure.WRONG_NETWORK -> R.string.send_problem_network_message
        SendFailure.WALLET_OFFLINE -> R.string.send_failed_offline
        SendFailure.NOT_DELIVERED, null -> R.string.send_failed_delivery
    }

@Composable
internal fun sendStatusText(status: SendStatus): String =
    stringResource(
        when (status) {
            SendStatus.PENDING -> R.string.send_status_pending
            SendStatus.SENT -> R.string.send_status_sent
            SendStatus.FAILED -> R.string.send_status_failed
        },
    )

internal fun sendStatusTone(status: SendStatus): TagTone =
    when (status) {
        SendStatus.PENDING -> TagTone.WARNING
        SendStatus.SENT -> TagTone.SUCCESS
        SendStatus.FAILED -> TagTone.NEUTRAL
    }

@Composable
internal fun sendLabel(record: SendRecord): String =
    when {
        record.refundOf != null -> stringResource(R.string.refund_title)
        else -> record.recipient ?: record.description ?: stringResource(R.string.send_lightning_invoice)
    }
