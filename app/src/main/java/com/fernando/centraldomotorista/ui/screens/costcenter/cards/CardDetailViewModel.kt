package com.fernando.centraldomotorista.ui.screens.costcenter.cards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardAccountLinkRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardDetailData
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.InsufficientVaultBalance
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.util.CardInvoice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import javax.inject.Inject

data class CardDetailUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val detail: CardDetailData? = null,
    val accounts: List<BankAccount> = emptyList(),
    val vaultOptions: List<VaultOption> = emptyList(),
    val isSaving: Boolean = false,
    val actionError: String? = null,
    val snackbarMessage: String? = null
)

@HiltViewModel
class CardDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val cardInvoiceRepository: CardInvoiceRepository,
    private val cardAccountLinkRepository: CardAccountLinkRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val vaultRepository: VaultRepository
) : ViewModel() {

    private val cardId: String = savedStateHandle["cardId"] ?: ""

    private val _uiState = MutableStateFlow(CardDetailUiState())
    val uiState: StateFlow<CardDetailUiState> = _uiState.asStateFlow()

    init {
        if (cardId.isNotBlank()) {
            loadData()
        } else {
            _uiState.update { it.copy(isLoading = false, errorMessage = "Cartão não informado.") }
        }
    }

    fun loadData(targetCardId: String = cardId) {
        if (targetCardId.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val detail = cardInvoiceRepository.loadCardDetail(targetCardId)
                val accounts = bankAccountRepository.observeActive().first()
                val vaults = vaultRepository.observeActive().first()
                val balances = vaultRepository.observeVaultBalances().first().associateBy { it.vaultId }
                val vaultOptions = vaults.map { v ->
                    VaultOption(v, balances[v.id]?.balance ?: v.initialBalance)
                }
                Triple(detail, accounts, vaultOptions)
            }.onSuccess { (detail, accounts, vaultOptions) ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        detail = detail,
                        accounts = accounts,
                        vaultOptions = vaultOptions,
                        errorMessage = if (detail == null) "Cartão não encontrado." else null
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao carregar cartão.")
                }
            }
        }
    }

    fun linkAccount(accountId: String) {
        val currentCardId = _uiState.value.detail?.card?.id ?: cardId
        if (currentCardId.isBlank()) return
        viewModelScope.launch {
            runCatching {
                cardAccountLinkRepository.link(currentCardId, accountId)
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Conta vinculada.") }
                loadData(currentCardId)
            }.onFailure { e ->
                _uiState.update { it.copy(actionError = e.message ?: "Erro ao vincular conta.") }
            }
        }
    }

    fun payInvoice(
        invoice: CardInvoice,
        amount: BigDecimal?,
        paidAt: Instant,
        paymentSource: PaymentSource?,
        operationId: String,
        notes: String?,
        onSuccess: () -> Unit
    ) {
        if (amount == null || amount <= BigDecimal.ZERO) {
            _uiState.update { it.copy(actionError = "Informe um valor maior que zero.") }
            return
        }
        if (amount > invoice.remainingAmount) {
            _uiState.update {
                it.copy(actionError = "O valor não pode ultrapassar ${invoice.remainingAmount.formatCurrency()}.")
            }
            return
        }

        val activeAccounts = _uiState.value.accounts.filter { it.active && it.deletedAt == null }
        val resolvedSource = if (paymentSource != null) {
            paymentSource
        } else if (activeAccounts.isEmpty()) {
            PaymentSource(
                accountId = null,
                vaultId = null,
                vaultAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                accountAmount = amount.setScale(2, RoundingMode.HALF_UP)
            )
        } else {
            _uiState.update { it.copy(actionError = "Confirme a origem do pagamento.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, actionError = null) }
            runCatching {
                cardInvoiceRepository.payInvoice(
                    cardId = invoice.card.id,
                    referenceMonth = invoice.referenceMonth,
                    remainingAmount = invoice.remainingAmount,
                    amount = amount,
                    paidAt = paidAt,
                    paymentSource = resolvedSource,
                    operationId = operationId,
                    notes = notes
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(isSaving = false, snackbarMessage = "Pagamento de fatura registrado.")
                }
                loadData(invoice.card.id)
                onSuccess()
            }.onFailure { e ->
                val msg = when (e) {
                    is InsufficientVaultBalance ->
                        "Saldo insuficiente na caixinha (disponível: ${e.available.formatCurrency()})."
                    else -> e.message ?: "Erro ao pagar fatura."
                }
                _uiState.update { it.copy(isSaving = false, actionError = msg) }
            }
        }
    }

    fun clearActionError() {
        _uiState.update { it.copy(actionError = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
