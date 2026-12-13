package com.fernando.centraldomotorista.ui.screens.costcenter.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardAccountLinkRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardOverviewItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import javax.inject.Inject

data class CardsOverviewUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val totalPayableThisMonth: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val items: List<CardOverviewItem> = emptyList(),
    val accounts: List<BankAccount> = emptyList(),
    val snackbarMessage: String? = null
)

@HiltViewModel
class CardsOverviewViewModel @Inject constructor(
    private val cardInvoiceRepository: CardInvoiceRepository,
    private val cardAccountLinkRepository: CardAccountLinkRepository,
    private val bankAccountRepository: BankAccountRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CardsOverviewUiState())
    val uiState: StateFlow<CardsOverviewUiState> = _uiState.asStateFlow()

    init {
        loadData()
    }

    fun loadData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val items = cardInvoiceRepository.loadOverview()
                val accounts = bankAccountRepository.observeActive().first()
                val totalPayable = items
                    .flatMap { it.payableInvoices }
                    .fold(BigDecimal.ZERO) { acc, inv -> acc.add(inv.remainingAmount) }
                    .setScale(2, RoundingMode.HALF_UP)
                Triple(items, accounts, totalPayable)
            }.onSuccess { (items, accounts, totalPayable) ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        items = items,
                        accounts = accounts,
                        totalPayableThisMonth = totalPayable
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao carregar cartões")
                }
            }
        }
    }

    fun linkDebitCardToAccount(cardId: String, accountId: String) {
        viewModelScope.launch {
            runCatching {
                cardAccountLinkRepository.link(cardId, accountId)
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Conta vinculada ao cartão de débito.") }
                loadData()
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = e.message ?: "Erro ao vincular conta.") }
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
