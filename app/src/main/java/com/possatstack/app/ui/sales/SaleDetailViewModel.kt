package com.possatstack.app.ui.sales

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.sales.Sale
import com.possatstack.app.sales.SalesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SaleDetailViewModel internal constructor(
    repository: SalesRepository,
    saleId: String,
) : ViewModel() {
    @Inject
    constructor(
        repository: SalesRepository,
        savedStateHandle: SavedStateHandle,
    ) : this(repository, savedStateHandle.toRoute<AppDestination.SaleDetail>().saleId)

    data class State(val sale: Sale? = null, val isLoading: Boolean = true)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            load(repository, saleId)
            repository.changes.collect { load(repository, saleId) }
        }
    }

    private suspend fun load(
        repository: SalesRepository,
        saleId: String,
    ) {
        try {
            val sale = repository.sale(saleId)
            _state.update { State(sale ?: it.sale, isLoading = false) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            _state.update { it.copy(isLoading = false) }
        }
    }
}
