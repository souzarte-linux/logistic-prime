package com.fernando.centraldomotorista.ui.screens.costcenter.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardAccountLinkRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardOverviewItem
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import com.fernando.centraldomotorista.notification.ReminderScheduler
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
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class CardsOverviewUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val totalPayableThisMonth: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val items: List<CardOverviewItem> = emptyList(),
    val accounts: List<BankAccount> = emptyList(),
    val upcomingAlerts: List<CardInvoice> = emptyList(),
    val reminderEnabled: Boolean = true,
    val reminderOffsets: List<Int> = listOf(3, 0),
    val snackbarMessage: String? = null
)

@HiltViewModel
class CardsOverviewViewModel @Inject constructor(
    private val cardInvoiceRepository: CardInvoiceRepository,
    private val cardAccountLinkRepository: CardAccountLinkRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val settingsRepository: CostCenterSettingsRepository,
    private val reminderScheduler: ReminderScheduler,
    private val userSession: UserSession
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
                val settings = settingsRepository.get()
                val today = LocalDate.now()
                val upcoming = cardInvoiceRepository.loadAllCreditInvoices(today = today).filter { inv ->
                    inv.remainingAmount > BigDecimal.ZERO &&
                        (ChronoUnit.DAYS.between(today, inv.closingDate) in 0..7 ||
                            ChronoUnit.DAYS.between(today, inv.dueDate) in 0..7)
                }
                val totalPayable = items
                    .flatMap { it.payableInvoices }
                    .fold(BigDecimal.ZERO) { acc, inv -> acc.add(inv.remainingAmount) }
                    .setScale(2, RoundingMode.HALF_UP)
                listOf(items, accounts, totalPayable, upcoming, settings)
            }.onSuccess { list ->
                @Suppress("UNCHECKED_CAST")
                val items = list[0] as List<CardOverviewItem>
                @Suppress("UNCHECKED_CAST")
                val accounts = list[1] as List<BankAccount>
                val totalPayable = list[2] as BigDecimal
                @Suppress("UNCHECKED_CAST")
                val upcoming = list[3] as List<CardInvoice>
                val settings = list[4] as CostCenterSettings?
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        items = items,
                        accounts = accounts,
                        totalPayableThisMonth = totalPayable,
                        upcomingAlerts = upcoming,
                        reminderEnabled = settings?.reminderEnabled ?: true,
                        reminderOffsets = settings?.reminderOffsets ?: listOf(3, 0)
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

    fun setReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val userId = userSession.currentUserId() ?: return@launch
            val now = Instant.now()
            val current = settingsRepository.get() ?: CostCenterSettings(userId, createdAt = now, updatedAt = now)
            runCatching {
                settingsRepository.save(current.copy(reminderEnabled = enabled))
            }.onSuccess {
                if (enabled) reminderScheduler.scheduleDailyReminders()
                else reminderScheduler.cancelReminders()
                _uiState.update { it.copy(reminderEnabled = enabled) }
            }
        }
    }

    fun toggleReminderOffset(daysBefore: Int) {
        viewModelScope.launch {
            val userId = userSession.currentUserId() ?: return@launch
            val now = Instant.now()
            val current = settingsRepository.get() ?: CostCenterSettings(userId, createdAt = now, updatedAt = now)
            val offsets = current.reminderOffsets.toMutableList()
            if (daysBefore in offsets) offsets.remove(daysBefore) else offsets.add(daysBefore)
            val normalized = offsets.distinct().sortedDescending()
            runCatching {
                settingsRepository.save(current.copy(reminderOffsets = normalized))
            }.onSuccess {
                _uiState.update { it.copy(reminderOffsets = normalized) }
            }
        }
    }
}
