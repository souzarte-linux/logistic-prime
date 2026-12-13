package com.fernando.centraldomotorista.ui.screens.costcenter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPayment
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.ReserveMode
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import com.fernando.centraldomotorista.data.repository.costcenter.DuplicateCompetenceException
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostRepository
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostSeeder
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostTemplate
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostTemplateRepository
import com.fernando.centraldomotorista.data.repository.costcenter.InsufficientVaultBalance
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.util.FixedCostCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject

enum class FixedCostDueStatus {
    SEM_VALOR,
    PAUSADO,
    ATRASADO,
    VENCE_EM_BREVE,
    EM_DIA
}

data class FixedCostItemUi(
    val cost: FixedCost,
    val currentVersion: FixedCostVersion?,
    val versions: List<FixedCostVersion>,
    val payments: List<FixedCostPayment>,
    val dailyQuota: BigDecimal,
    val monthlyEquivalent: BigDecimal,
    val nextDueDate: LocalDate?,
    val dueStatus: FixedCostDueStatus,
    val vaultName: String?
)

data class FixedCostsUiState(
    val isLoading: Boolean = true,
    val errorMessage: UiText? = null,
    val items: List<FixedCostItemUi> = emptyList(),
    val groupedItems: Map<FixedCostCategory, List<FixedCostItemUi>> = emptyMap(),
    val monthlyEquivalentTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val dailyQuotaTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val pendingValueCount: Int = 0,
    val availableTemplates: List<FixedCostTemplate> = emptyList(),
    val accounts: List<BankAccount> = emptyList(),
    val vaultOptions: List<VaultOption> = emptyList(),
    val isSaving: Boolean = false,
    val actionError: UiText? = null,
    val snackbarMessage: UiText? = null,
    val pendingValuePromptCost: FixedCost? = null,
    val settings: CostCenterSettings? = null
)

@HiltViewModel
class FixedCostsViewModel @Inject constructor(
    private val fixedCostRepository: FixedCostRepository,
    private val fixedCostSeeder: FixedCostSeeder,
    private val templateRepository: FixedCostTemplateRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val vaultRepository: VaultRepository,
    private val settingsRepository: CostCenterSettingsRepository,
    private val userSession: UserSession
) : ViewModel() {

    internal var todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) }

    private val _uiState = MutableStateFlow(FixedCostsUiState())
    val uiState: StateFlow<FixedCostsUiState> = _uiState.asStateFlow()

    init {
        seedAndObserve()
    }

    fun retryLoad() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        seedAndObserve()
    }

    private fun seedAndObserve() {
        viewModelScope.launch {
            runCatching { fixedCostSeeder.seedIfNeeded(todayProvider()) }
        }
        viewModelScope.launch {
            settingsRepository.observe().collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            val catalog = runCatching { templateRepository.loadCatalog().items }.getOrDefault(emptyList())
            val vaultsWithBalancesFlow = combine(
                vaultRepository.observeActive(),
                vaultRepository.observeVaultBalances()
            ) { vaults, balances ->
                val balanceByVault = balances.associateBy { it.vaultId }
                vaults.filter { it.active && it.deletedAt == null }.map { vault ->
                    VaultOption(
                        vault = vault,
                        balance = balanceByVault[vault.id]?.balance ?: vault.initialBalance
                    )
                }
            }
            combine(
                fixedCostRepository.observeAll(),
                fixedCostRepository.observeAllVersions(),
                fixedCostRepository.observeAllPayments(),
                bankAccountRepository.observeActive(),
                vaultsWithBalancesFlow
            ) { costs, versions, payments, accounts, vaultOptions ->
                val today = todayProvider()
                val visibleCosts = costs.filter { it.deletedAt == null }
                val versionsByCost = versions.groupBy { it.fixedCostId }
                    .mapValues { (_, list) -> list.sortedByDescending { it.effectiveFrom } }
                val paymentsByCost = payments.filter { it.deletedAt == null }
                    .groupBy { it.fixedCostId }
                val vaultMap = vaultOptions.associateBy { it.vault.id }

                val items = visibleCosts.map { cost ->
                    val costVersions = versionsByCost[cost.id].orEmpty()
                    val current = FixedCostCalculator.activeVersion(costVersions, today)
                    val quota = FixedCostCalculator.dailyQuota(cost, costVersions, today)
                    val monthly = FixedCostCalculator.monthlyEquivalent(cost, costVersions, today)
                    val nextDue = FixedCostCalculator.nextDueDate(cost, today)
                    val status = resolveDueStatus(cost, current, nextDue, today)
                    FixedCostItemUi(
                        cost = cost,
                        currentVersion = current,
                        versions = costVersions,
                        payments = paymentsByCost[cost.id].orEmpty(),
                        dailyQuota = quota,
                        monthlyEquivalent = monthly,
                        nextDueDate = nextDue,
                        dueStatus = status,
                        vaultName = cost.vaultId?.let { vaultMap[it]?.vault?.name }
                    )
                }.sortedWith(compareBy({ it.cost.category.ordinal }, { it.cost.name }))

                val monthlyTotal = items
                    .filter { it.cost.active && it.currentVersion != null }
                    .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.monthlyEquivalent) }
                    .setScale(2, RoundingMode.HALF_UP)

                val dailyTotal = items
                    .filter { it.cost.active && it.currentVersion != null }
                    .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.dailyQuota) }
                    .setScale(2, RoundingMode.HALF_UP)

                val pendingCount = items.count { it.cost.active && it.currentVersion == null }

                val activeCatalogKeys = visibleCosts.mapNotNull { it.catalogKey }.toSet()
                val availableTemplates = catalog.filter { tpl ->
                    tpl.key == "outro" || tpl.key !in activeCatalogKeys
                }

                _uiState.value.copy(
                    isLoading = false,
                    errorMessage = null,
                    items = items,
                    groupedItems = items.groupBy { it.cost.category },
                    monthlyEquivalentTotal = monthlyTotal,
                    dailyQuotaTotal = dailyTotal,
                    pendingValueCount = pendingCount,
                    availableTemplates = availableTemplates,
                    accounts = accounts,
                    vaultOptions = vaultOptions
                )
            }.catch { e ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = UiText.Raw(e.message ?: "Erro ao carregar custos fixos")
                    )
                }
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun saveValue(
        cost: FixedCost,
        versions: List<FixedCostVersion>,
        amount: BigDecimal?,
        periodicity: FixedCostPeriodicity,
        dueDay: Int?,
        dueMonth: Int?,
        effectiveFrom: LocalDate,
        vaultId: String?,
        isCorrection: Boolean,
        versionIdToCorrect: String?,
        onSuccess: () -> Unit
    ) {
        if (amount == null || amount <= BigDecimal.ZERO) {
            setActionError(UiText.Res(R.string.fixed_cost_error_invalid_amount))
            return
        }
        if (dueDay != null && dueDay !in 1..31) {
            setActionError(UiText.Res(R.string.fixed_cost_error_invalid_due_day))
            return
        }
        if (periodicity == FixedCostPeriodicity.ANUAL && (dueMonth == null || dueMonth !in 1..12)) {
            setActionError(UiText.Res(R.string.fixed_cost_error_due_month_required))
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, actionError = null) }
            runCatching {
                if (cost.startDate == null || versions.isEmpty()) {
                    fixedCostRepository.setInitialValue(
                        fixedCostId = cost.id,
                        amount = amount,
                        periodicity = periodicity,
                        dueDay = dueDay,
                        dueMonth = if (periodicity == FixedCostPeriodicity.ANUAL) dueMonth else null,
                        effectiveFrom = effectiveFrom,
                        vaultId = vaultId
                    )
                } else {
                    val metadataChanged = cost.periodicity != periodicity ||
                        cost.dueDay != dueDay ||
                        cost.dueMonth != (if (periodicity == FixedCostPeriodicity.ANUAL) dueMonth else null) ||
                        cost.vaultId != vaultId
                    if (metadataChanged) {
                        fixedCostRepository.saveFixedCost(
                            cost.copy(
                                periodicity = periodicity,
                                dueDay = dueDay,
                                dueMonth = if (periodicity == FixedCostPeriodicity.ANUAL) dueMonth else null,
                                vaultId = vaultId
                            )
                        )
                    }
                    if (isCorrection && versionIdToCorrect != null) {
                        fixedCostRepository.correctVersion(versionIdToCorrect, amount)
                    } else {
                        fixedCostRepository.addNewVersion(cost.id, amount, effectiveFrom)
                    }
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        snackbarMessage = UiText.Res(R.string.fixed_cost_saved_value)
                    )
                }
                onSuccess()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        actionError = UiText.Raw(e.message ?: "Erro ao salvar valor")
                    )
                }
            }
        }
    }

    fun saveFixedCostForm(
        existingCost: FixedCost?,
        name: String,
        category: FixedCostCategory,
        periodicity: FixedCostPeriodicity,
        dueDay: Int?,
        dueMonth: Int?,
        vaultId: String?,
        isVehicleRelated: Boolean,
        notes: String?,
        endDate: LocalDate?,
        onSuccess: (FixedCost) -> Unit
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            setActionError(UiText.Res(R.string.fixed_cost_error_name_required))
            return
        }
        if (dueDay != null && dueDay !in 1..31) {
            setActionError(UiText.Res(R.string.fixed_cost_error_invalid_due_day))
            return
        }
        if (periodicity == FixedCostPeriodicity.ANUAL && (dueMonth == null || dueMonth !in 1..12)) {
            setActionError(UiText.Res(R.string.fixed_cost_error_due_month_required))
            return
        }
        if (existingCost?.startDate != null && endDate != null && endDate.isBefore(existingCost.startDate)) {
            setActionError(UiText.Res(R.string.fixed_cost_error_end_before_start))
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, actionError = null) }
            runCatching {
                val userId = userSession.currentUserId()
                    ?: throw IllegalStateException("Sem sessão ativa")
                val now = Instant.now()
                val toSave = existingCost?.copy(
                    name = trimmedName,
                    category = category,
                    periodicity = periodicity,
                    dueDay = dueDay,
                    dueMonth = if (periodicity == FixedCostPeriodicity.ANUAL) dueMonth else null,
                    vaultId = vaultId,
                    isVehicleRelated = isVehicleRelated,
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    endDate = endDate
                ) ?: FixedCost(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    name = trimmedName,
                    category = category,
                    catalogKey = null,
                    periodicity = periodicity,
                    dueDay = dueDay,
                    dueMonth = if (periodicity == FixedCostPeriodicity.ANUAL) dueMonth else null,
                    startDate = null,
                    endDate = endDate,
                    vaultId = vaultId,
                    isVehicleRelated = isVehicleRelated,
                    analytical = false,
                    seeded = false,
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    active = true,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                    syncState = SyncState.PENDENTE
                )
                fixedCostRepository.saveFixedCost(toSave)
            }.onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        snackbarMessage = UiText.Res(R.string.fixed_cost_saved)
                    )
                }
                onSuccess(saved)
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        actionError = UiText.Raw(e.message ?: "Erro ao salvar custo fixo")
                    )
                }
            }
        }
    }

    fun addFromCatalog(template: FixedCostTemplate, onAdded: (FixedCost) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, actionError = null) }
            runCatching {
                fixedCostRepository.addFromCatalog(template)
            }.onSuccess { created ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        pendingValuePromptCost = created
                    )
                }
                onAdded(created)
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        actionError = UiText.Raw(e.message ?: "Erro ao adicionar item do catálogo")
                    )
                }
            }
        }
    }

    fun toggleActive(cost: FixedCost) {
        viewModelScope.launch {
            runCatching {
                fixedCostRepository.saveFixedCost(cost.copy(active = !cost.active))
            }.onSuccess { updated ->
                val msg = if (updated.active) R.string.fixed_cost_reactivated else R.string.fixed_cost_paused
                _uiState.update { it.copy(snackbarMessage = UiText.Res(msg)) }
            }.onFailure { e ->
                setActionError(UiText.Raw(e.message ?: "Erro ao atualizar status"))
            }
        }
    }

    fun deleteFixedCost(cost: FixedCost) {
        viewModelScope.launch {
            runCatching {
                fixedCostRepository.softDelete(cost.id)
            }.onSuccess {
                _uiState.update {
                    it.copy(snackbarMessage = UiText.Res(R.string.fixed_cost_deleted))
                }
            }.onFailure { e ->
                setActionError(UiText.Raw(e.message ?: "Erro ao excluir custo fixo"))
            }
        }
    }

    fun payFixedCost(
        item: FixedCostItemUi,
        competenceDate: LocalDate,
        amount: BigDecimal?,
        paidAt: Instant,
        paymentSource: PaymentSource?,
        operationId: String,
        notes: String?,
        onSuccess: () -> Unit
    ) {
        if (item.currentVersion == null) {
            setActionError(UiText.Res(R.string.fixed_cost_error_value_required_for_payment))
            return
        }
        if (amount == null || amount <= BigDecimal.ZERO) {
            setActionError(UiText.Res(R.string.fixed_cost_error_invalid_amount))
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
            setActionError(UiText.Res(R.string.fixed_cost_error_payment_source_required))
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, actionError = null) }
            runCatching {
                fixedCostRepository.payFixedCost(
                    cost = item.cost,
                    competenceDate = competenceDate,
                    amount = amount,
                    paidAt = paidAt,
                    paymentSource = resolvedSource,
                    operationId = operationId,
                    notes = notes
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        snackbarMessage = UiText.Res(R.string.fixed_cost_payment_saved)
                    )
                }
                onSuccess()
            }.onFailure { e ->
                val msg = when (e) {
                    is DuplicateCompetenceException ->
                        UiText.Res(R.string.fixed_cost_error_duplicate_competence)
                    is InsufficientVaultBalance ->
                        UiText.Raw("Saldo insuficiente na caixinha (disponível: ${e.available.formatCurrency()})")
                    else -> UiText.Raw(e.message ?: "Erro ao registrar pagamento")
                }
                _uiState.update { it.copy(isSaving = false, actionError = msg) }
            }
        }
    }

    fun consumePendingValuePrompt() {
        _uiState.update { it.copy(pendingValuePromptCost = null) }
    }

    fun clearActionError() {
        _uiState.update { it.copy(actionError = null) }
    }

    fun clearSnackbarMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun updateReserveMode(mode: ReserveMode) {
        updateSettings { it.copy(reserveMode = mode) }
    }

    fun togglePlannedWeekday(bitIndex: Int) {
        updateSettings { current ->
            val updatedMask = current.plannedWeekdays xor (1 shl bitIndex)
            current.copy(plannedWeekdays = updatedMask)
        }
    }

    fun addDayOff(date: LocalDate) {
        val iso = date.toString()
        updateSettings { current ->
            if (iso in current.daysOff) current
            else current.copy(daysOff = (current.daysOff + iso).sorted())
        }
    }

    fun removeDayOff(iso: String) {
        updateSettings { current ->
            current.copy(daysOff = current.daysOff - iso)
        }
    }

    private fun updateSettings(transform: (CostCenterSettings) -> CostCenterSettings) {
        viewModelScope.launch {
            val userId = userSession.currentUserId() ?: return@launch
            val now = Instant.now()
            val current = settingsRepository.get() ?: CostCenterSettings(
                userId = userId,
                createdAt = now,
                updatedAt = now
            )
            runCatching { settingsRepository.save(transform(current)) }
        }
    }

    private fun setActionError(error: UiText) {
        _uiState.update { it.copy(actionError = error) }
    }

    private fun resolveDueStatus(
        cost: FixedCost,
        currentVersion: FixedCostVersion?,
        nextDueDate: LocalDate?,
        today: LocalDate
    ): FixedCostDueStatus {
        if (!cost.active) return FixedCostDueStatus.PAUSADO
        if (currentVersion == null) return FixedCostDueStatus.SEM_VALOR
        if (nextDueDate == null) return FixedCostDueStatus.EM_DIA
        val days = ChronoUnit.DAYS.between(today, nextDueDate)
        return when {
            days < 0 -> FixedCostDueStatus.ATRASADO
            days <= 7 -> FixedCostDueStatus.VENCE_EM_BREVE
            else -> FixedCostDueStatus.EM_DIA
        }
    }
}
