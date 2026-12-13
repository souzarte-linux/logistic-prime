package com.fernando.centraldomotorista.ui.screens.costcenter.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.model.VaultBalance
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostRepository
import com.fernando.centraldomotorista.data.repository.costcenter.ReserveProgressRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultReserveProgress
import com.fernando.centraldomotorista.ui.screens.costcenter.CentroCustosTab
import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.FixedCostCalculator
import com.fernando.centraldomotorista.util.InvoiceStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class SummaryAlertUi(
    val title: String,
    val subtitle: String,
    val targetTab: CentroCustosTab,
    val isCritical: Boolean = false
)

data class CostCenterSummaryUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val totalInVaults: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val invoicesDue7DaysCount: Int = 0,
    val invoicesDue7DaysTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val fixedCostsDue7DaysCount: Int = 0,
    val fixedCostsDue7DaysTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val pendingValueCount: Int = 0,
    val alerts: List<SummaryAlertUi> = emptyList()
)

@HiltViewModel
class CostCenterSummaryViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
    private val fixedCostRepository: FixedCostRepository,
    private val cardInvoiceRepository: CardInvoiceRepository,
    private val reserveProgressRepository: ReserveProgressRepository,
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession
) : ViewModel() {

    private val _uiState = MutableStateFlow(CostCenterSummaryUiState())
    val uiState: StateFlow<CostCenterSummaryUiState> = _uiState.asStateFlow()

    init {
        loadData()
    }

    fun loadData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val today = LocalDate.now()
                val balances = vaultRepository.observeVaultBalances().first()
                val fixedCosts = fixedCostRepository.observeActive().first()
                val versions = fixedCostRepository.observeAllVersions().first().groupBy { it.fixedCostId }
                val invoices = runCatching { cardInvoiceRepository.loadAllCreditInvoices(today = today) }
                    .getOrDefault(emptyList())
                val progress = runCatching { reserveProgressRepository.computeProgress(today = today) }
                    .getOrDefault(emptyList())
                val outboxErrors = runCatching {
                    localDatabaseProvider.current().outboxDao().observeAll().first()
                        .count { it.attempts >= 8 || !it.lastError.isNullOrBlank() }
                }.getOrDefault(0)

                buildSummary(
                    today = today,
                    vaultBalances = balances,
                    fixedCosts = fixedCosts,
                    versionsByCost = versions,
                    invoices = invoices,
                    reserveProgress = progress,
                    syncFailureCount = outboxErrors
                )
            }.onSuccess { state ->
                _uiState.value = state
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao carregar resumo.")
                }
            }
        }
    }

    companion object {
        fun buildSummary(
            today: LocalDate,
            vaultBalances: List<VaultBalance>,
            fixedCosts: List<FixedCost>,
            versionsByCost: Map<String, List<FixedCostVersion>>,
            invoices: List<CardInvoice>,
            reserveProgress: List<VaultReserveProgress>,
            syncFailureCount: Int
        ): CostCenterSummaryUiState {
            val totalVaults = vaultBalances
                .fold(BigDecimal.ZERO) { acc, vb -> acc.add(vb.balance) }
                .setScale(2, RoundingMode.HALF_UP)

            val due7Invoices = invoices.filter { inv ->
                inv.remainingAmount > BigDecimal.ZERO &&
                    ChronoUnit.DAYS.between(today, inv.dueDate) in 0..7
            }
            val invTotal = due7Invoices.fold(BigDecimal.ZERO) { acc, i -> acc.add(i.remainingAmount) }
                .setScale(2, RoundingMode.HALF_UP)

            var fcDueCount = 0
            var fcDueTotal = BigDecimal.ZERO
            var pendingValueCount = 0

            for (fc in fixedCosts) {
                if (!fc.active || fc.deletedAt != null) continue
                val current = FixedCostCalculator.activeVersion(versionsByCost[fc.id].orEmpty(), today)
                if (current == null) {
                    pendingValueCount++
                } else {
                    val nextDue = FixedCostCalculator.nextDueDate(fc, today)
                    if (nextDue != null && ChronoUnit.DAYS.between(today, nextDue) in 0..7) {
                        fcDueCount++
                        fcDueTotal = fcDueTotal.add(current.amount)
                    }
                }
            }

            val alerts = mutableListOf<SummaryAlertUi>()
            val negativeVaults = vaultBalances.count { it.balance < BigDecimal.ZERO }
            if (negativeVaults > 0) {
                alerts += SummaryAlertUi(
                    title = "Caixinha com saldo negativo",
                    subtitle = "$negativeVaults caixinha(s) precisa(m) de ajuste ou aporte.",
                    targetTab = CentroCustosTab.CONTAS,
                    isCritical = true
                )
            }
            val missingTotal = reserveProgress
                .filter { it.missing > BigDecimal.ZERO }
                .fold(BigDecimal.ZERO) { acc, p -> acc.add(p.missing) }
                .setScale(2, RoundingMode.HALF_UP)
            if (missingTotal > BigDecimal.ZERO) {
                alerts += SummaryAlertUi(
                    title = "Falta aportar nas caixinhas",
                    subtitle = "Total pendente de aporte: R$ ${missingTotal.toPlainString().replace('.', ',')}",
                    targetTab = CentroCustosTab.CONTAS
                )
            }
            val overdueInvoices = invoices.count { it.status == InvoiceStatus.VENCIDA && it.remainingAmount > BigDecimal.ZERO }
            if (overdueInvoices > 0) {
                alerts += SummaryAlertUi(
                    title = "Fatura de cartão vencida",
                    subtitle = "$overdueInvoices fatura(s) vencida(s) aguardando pagamento.",
                    targetTab = CentroCustosTab.CARTOES,
                    isCritical = true
                )
            }
            if (syncFailureCount > 0) {
                alerts += SummaryAlertUi(
                    title = "Falha de sincronização",
                    subtitle = "$syncFailureCount alteração(ões) pendente(s) com erro.",
                    targetTab = CentroCustosTab.CONTAS,
                    isCritical = true
                )
            }

            return CostCenterSummaryUiState(
                isLoading = false,
                totalInVaults = totalVaults,
                invoicesDue7DaysCount = due7Invoices.size,
                invoicesDue7DaysTotal = invTotal,
                fixedCostsDue7DaysCount = fcDueCount,
                fixedCostsDue7DaysTotal = fcDueTotal.setScale(2, RoundingMode.HALF_UP),
                pendingValueCount = pendingValueCount,
                alerts = alerts
            )
        }
    }
}
