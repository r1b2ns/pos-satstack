package com.possatstack.app.ui.payout

import androidx.annotation.StringRes
import com.possatstack.app.R
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.wallet.payout.PayoutFailure
import com.possatstack.app.wallet.payout.PayoutStatus

@StringRes
internal fun PayoutProblem.message(): Int =
    when (this) {
        PayoutProblem.NO_NETWORK -> R.string.problem_network_message
        PayoutProblem.NO_RATE -> R.string.problem_rate_message
        PayoutProblem.NO_FUNDS -> R.string.payout_problem_funds
        PayoutProblem.UNKNOWN_ADDRESS -> R.string.payout_problem_address
        PayoutProblem.UNSAFE_ADDRESS -> R.string.payout_problem_unsafe
        PayoutProblem.ROUTE_UNAVAILABLE -> R.string.payout_problem_route
        PayoutProblem.TOO_SMALL -> R.string.payout_problem_small
        PayoutProblem.QUOTE_EXPIRED -> R.string.payout_problem_expired
        PayoutProblem.IN_PROGRESS -> R.string.payout_problem_progress
        PayoutProblem.OTHER -> R.string.problem_other_message
    }

@StringRes
internal fun PayoutFailure?.message(): Int =
    when (this) {
        PayoutFailure.INSUFFICIENT_FUNDS -> R.string.payout_problem_funds
        PayoutFailure.QUOTE_EXPIRED -> R.string.payout_problem_expired
        PayoutFailure.TOO_SMALL -> R.string.payout_problem_small
        PayoutFailure.ROUTE_UNAVAILABLE -> R.string.payout_problem_route
        PayoutFailure.OFFLINE -> R.string.send_failed_offline
        PayoutFailure.NOT_SENT, null -> R.string.payout_failed_message
    }

@StringRes
internal fun PayoutStatus.label(): Int =
    when (this) {
        PayoutStatus.PENDING -> R.string.send_status_pending
        PayoutStatus.DELIVERING -> R.string.payout_status_delivering
        PayoutStatus.DELIVERED -> R.string.payout_status_delivered
        PayoutStatus.REFUNDING -> R.string.payout_status_refunding
        PayoutStatus.REFUNDED -> R.string.payout_status_refunded
        PayoutStatus.UNCONFIRMED -> R.string.payout_status_unconfirmed
        PayoutStatus.FAILED -> R.string.send_status_failed
    }

@StringRes
internal fun PayoutStatus.message(): Int? =
    when (this) {
        PayoutStatus.PENDING -> R.string.payout_pending_message
        PayoutStatus.DELIVERING -> R.string.payout_delivering_message
        PayoutStatus.REFUNDING -> R.string.payout_refunding_message
        PayoutStatus.REFUNDED -> R.string.payout_refunded_message
        PayoutStatus.UNCONFIRMED -> R.string.payout_unconfirmed_message
        PayoutStatus.DELIVERED, PayoutStatus.FAILED -> null
    }

internal fun PayoutStatus.tone(): TagTone =
    when (this) {
        PayoutStatus.DELIVERED -> TagTone.SUCCESS
        PayoutStatus.REFUNDED, PayoutStatus.FAILED -> TagTone.NEUTRAL
        PayoutStatus.PENDING, PayoutStatus.DELIVERING, PayoutStatus.REFUNDING, PayoutStatus.UNCONFIRMED ->
            TagTone.WARNING
    }
