package com.possatstack.app.ui.charge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChargeViewModel
    @Inject
    constructor(
        private val chargeCreator: ChargeCreator,
        private val rates: ExchangeRateProvider,
        private val sales: SalesRepository,
        settings: StoreSettings,
    ) : ViewModel() {
        data class State(
            val amount: FiatAmount,
            val memo: String = "",
            val estimatedSats: Long? = null,
            val todayTotal: FiatAmount? = null,
            val isCreating: Boolean = false,
            val problem: ChargeProblem? = null,
        ) {
            val canCharge: Boolean
                get() = amount.minorUnits > 0 && !isCreating
        }

        private val currency = settings.profile.value?.currency ?: CurrencyCode.DEFAULT
        private var rate: ExchangeRate? = null
        private var rateJob: Job? = null
        private var salesJob: Job? = null

        private val _state = MutableStateFlow(State(amount = FiatAmount(0, currency)))
        val state: StateFlow<State> = _state.asStateFlow()

        init {
            viewModelScope.launch { sales.changes.collect { refresh() } }
        }

        fun refresh() {
            refreshRate()
            refreshSales()
        }

        fun appendDigit(digit: Int) {
            require(digit in 0..9) { "digit must be 0..9" }
            val next = state.value.amount.minorUnits * 10 + digit
            if (next <= MAX_MINOR_UNITS) setAmount(next)
        }

        fun backspace() = setAmount(state.value.amount.minorUnits / 10)

        fun clearAmount() = setAmount(0)

        fun setMemo(memo: String) {
            _state.update { it.copy(memo = memo.trim().take(MAX_MEMO_LENGTH)) }
        }

        fun createCharge(onCreated: (chargeId: String) -> Unit) {
            val current = state.value
            if (!current.canCharge) return
            _state.update { it.copy(isCreating = true) }
            viewModelScope.launch {
                when (val result = chargeCreator.create(current.amount, current.memo.ifEmpty { null })) {
                    is ChargeResult.Created -> {
                        _state.update { State(amount = FiatAmount(0, currency), todayTotal = it.todayTotal) }
                        onCreated(result.charge.id)
                    }
                    is ChargeResult.Failed ->
                        _state.update { it.copy(isCreating = false, problem = result.problem) }
                }
            }
        }

        fun dismissProblem() {
            _state.update { it.copy(problem = null) }
        }

        private fun setAmount(minorUnits: Long) {
            if (state.value.isCreating) return
            _state.update { it.copy(amount = FiatAmount(minorUnits, currency)).withEstimate() }
            if (minorUnits > 0) refreshRate()
        }

        private fun refreshRate() {
            if (rateJob?.isActive == true) return
            rateJob =
                viewModelScope.launch {
                    ignoringFailures { rate = rates.rate(currency) }
                    _state.update { it.withEstimate() }
                }
        }

        private fun refreshSales() {
            salesJob?.cancel()
            salesJob =
                viewModelScope.launch {
                    ignoringFailures {
                        val total = sales.today().total
                        _state.update { it.copy(todayTotal = total) }
                    }
                }
        }

        private fun State.withEstimate(): State {
            val currentRate = rate
            return copy(
                estimatedSats =
                    if (currentRate == null || amount.minorUnits == 0L) {
                        null
                    } else {
                        FiatConversion.toSats(amount, currentRate)
                    },
            )
        }

        private suspend fun ignoringFailures(block: suspend () -> Unit) {
            try {
                block()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                return
            }
        }

        private companion object {
            const val MAX_MINOR_UNITS = 9_999_999L
            const val MAX_MEMO_LENGTH = 100
        }
    }
