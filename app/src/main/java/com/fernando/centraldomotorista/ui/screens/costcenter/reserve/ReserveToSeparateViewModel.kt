package com.fernando.centraldomotorista.ui.screens.costcenter.reserve

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.AllocationStatus
import com.fernando.centraldomotorista.data.model.BillingCycle
import com.fernando.centraldomotorista.data.model.ReserveAllocation
import com.fernando.centraldomotorista.data.model.ReserveAllocationDay
import com.fernando.centraldomotorista.data.repository.BillingCycleRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshot
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshotProvider
import com.fernando.centraldomotorista.ui.common.period.PeriodFilter
import com.fernando.centraldomotorista.ui.common.period.PeriodPreset
import com.fernando.centraldomotorista.util.CostCenterCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionResult
import com.fernando.centraldomotorista.util.WearDayResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import javax.inject.Inject

enum class ReserveLineState(val label: String) {
    PREVISTO("Previsto"),
    APORTADO("Aportado"),
    PENDENTE("Pendente")
}

data class ReserveVaultLineUi(
    val vaultId: String?,
    val vaultName: String,
    val accountName: String?,
    val amount: BigDecimal,
    val state: ReserveLineState,
    val sourceCycleLabel: String? = null
)

data class ReserveDayGroupUi(
    val date: LocalDate,
    val label: String,
    val total: BigDecimal,
    val lines: List<ReserveVaultLineUi>,
    val kmNaoInformado: Boolean = false
)

data class ReserveWeekGroupUi(
    val weekKey: String,
    val label: String,
    val total: BigDecimal,
    val days: List<ReserveDayGroupUi>
)

data class ReserveMonthGroupUi(
    val monthKey: String,
    val label: String,
    val total: BigDecimal,
    val weeks: List<ReserveWeekGroupUi>
)

data class ReserveToSeparateUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val periodFilter: PeriodFilter = PeriodFilter(preset = PeriodPreset.MES),
    val hasConfiguredCosts: Boolean = false,
    val totalPrevisto: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalAportado: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalPendente: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val monthGroups: List<ReserveMonthGroupUi> = emptyList()
)

@HiltViewModel
class ReserveToSeparateViewModel @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val snapshotProvider: CostCenterSnapshotProvider
) : ViewModel() {

    private val billingCycleRepository = BillingCycleRepository()

    private val _uiState = MutableStateFlow(ReserveToSeparateUiState())
    val uiState: StateFlow<ReserveToSeparateUiState> = _uiState.asStateFlow()

    private var cachedSnapshot: CostCenterSnapshot = CostCenterSnapshot()
    private var cachedAccountNames: Map<String, String> = emptyMap()
    private var cachedAllocations: List<ReserveAllocation> = emptyList()
    private var cachedAllocationDays: List<ReserveAllocationDay> = emptyList()
    private var cachedCyclesById: Map<String, BillingCycle> = emptyMap()

    init {
        loadData()
    }

    fun loadData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val userId = userSession.currentUserId()
            if (userId.isNullOrBlank()) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Usuário não autenticado.") }
                return@launch
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    val snapshot = snapshotProvider.loadSnapshot(userId)
                    val db = localDatabaseProvider.current()
                    val accounts = db.bankAccountDao().observeActive(userId).first().associate { it.id to it.name }
                    val allocs = db.reserveAllocationDao().observeAll(userId).first()
                        .map { it.toDomain() }
                        .filter { it.status == AllocationStatus.ATIVA && it.deletedAt == null }
                    val days = allocs.flatMap { alloc ->
                        db.reserveAllocationDayDao().getByAllocation(alloc.id).map { it.toDomain() }
                    }
                    val cycles = runCatching { billingCycleRepository.getBillingCycles(userId, null) }
                        .getOrDefault(emptyList())
                        .associateBy { it.id }

                    cachedSnapshot = snapshot
                    cachedAccountNames = accounts
                    cachedAllocations = allocs
                    cachedAllocationDays = days
                    cachedCyclesById = cycles
                }
            }.onSuccess {
                rebuildTimeline()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao carregar reservas.")
                }
            }
        }
    }

    fun applyPeriodPreset(preset: PeriodPreset) {
        _uiState.update { it.copy(periodFilter = PeriodFilter(preset = preset)) }
        rebuildTimeline()
    }

    fun applyCustomPeriod(start: LocalDate, end: LocalDate) {
        _uiState.update {
            it.copy(periodFilter = PeriodFilter(PeriodPreset.PERSONALIZADO, start, end))
        }
        rebuildTimeline()
    }

    private fun rebuildTimeline() {
        val state = _uiState.value
        val result = buildTimeline(
            snapshot = cachedSnapshot,
            accountNamesById = cachedAccountNames,
            allocations = cachedAllocations,
            allocationDays = cachedAllocationDays,
            cyclesById = cachedCyclesById,
            periodFilter = state.periodFilter
        )
        _uiState.value = result.copy(isLoading = false, errorMessage = null)
    }

    companion object {
        private val ptLocale = Locale("pt", "BR")
        private val dayLabelFmt = DateTimeFormatter.ofPattern("EEEE, dd 'DE' MMM", ptLocale)
        private val monthLabelFmt = DateTimeFormatter.ofPattern("MMMM yyyy", ptLocale)
        private val shortDateFmt = DateTimeFormatter.ofPattern("dd/MM", ptLocale)

        fun buildTimeline(
            snapshot: CostCenterSnapshot,
            accountNamesById: Map<String, String>,
            allocations: List<ReserveAllocation>,
            allocationDays: List<ReserveAllocationDay>,
            cyclesById: Map<String, BillingCycle>,
            periodFilter: PeriodFilter,
            today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
            zone: ZoneId = ZoneId.systemDefault()
        ): ReserveToSeparateUiState {
            val (rangeStart, rawEnd) = periodFilter.resolveRange(today)
            val rangeEnd = minOf(rawEnd, today)
            if (rangeEnd.isBefore(rangeStart) || !snapshot.hasConfiguredCosts) {
                return ReserveToSeparateUiState(
                    isLoading = false,
                    periodFilter = periodFilter,
                    hasConfiguredCosts = snapshot.hasConfiguredCosts
                )
            }

            val allocById = allocations.associateBy { it.id }
            val daysByDayAndVault = mutableMapOf<Pair<LocalDate, String?>, ReserveAllocation>()
            for (d in allocationDays) {
                val alloc = allocById[d.allocationId] ?: continue
                if (alloc.status == AllocationStatus.ATIVA) {
                    daysByDayAndVault[d.day to alloc.vaultId] = alloc
                }
            }

            val gainDays = buildSet {
                snapshot.routes.forEach { add(it.occurredAt.atZoneSameInstant(zone).toLocalDate()) }
                snapshot.dailyTotals.forEach { add(it.occurredAt.atZoneSameInstant(zone).toLocalDate()) }
            }

            var totalPrevisto = BigDecimal.ZERO
            var totalAportado = BigDecimal.ZERO
            var totalPendente = BigDecimal.ZERO
            val dayGroups = mutableListOf<ReserveDayGroupUi>()

            var cursor = rangeEnd
            while (!cursor.isBefore(rangeStart)) {
                val wear = if (snapshot.settings?.wearProvisionEnabled != false) {
                    CostCenterCalculator.wearProvisionForDay(
                        date = cursor,
                        parts = snapshot.parts,
                        expensesById = snapshot.expensesById,
                        routes = snapshot.routes,
                        dailyTotals = snapshot.dailyTotals,
                        zone = zone
                    )
                } else {
                    WearDayResult(CostCenterCalculator.ZERO_6, false, emptyList())
                }
                val suggestion = ReserveSuggestionCalculator.suggestForDay(
                    date = cursor,
                    fixedCosts = snapshot.fixedCosts,
                    versionsByCost = snapshot.versionsByCost,
                    settings = snapshot.settings,
                    wearResult = wear
                )

                val lines = mutableListOf<ReserveVaultLineUi>()
                if (suggestion is ReserveSuggestionResult.Computed) {
                    suggestion.byVault.forEach { (vaultId, amt6) ->
                        val amt = amt6.setScale(2, RoundingMode.HALF_UP)
                        if (amt > BigDecimal.ZERO) {
                            val vault = vaultId?.let { snapshot.vaultsById[it] }
                            val accName = vault?.accountId?.let { accountNamesById[it] }
                            val alloc = daysByDayAndVault[cursor to vaultId]
                            val lineState = when {
                                alloc != null && !alloc.netCapApplied -> ReserveLineState.APORTADO
                                alloc != null && alloc.netCapApplied -> ReserveLineState.PENDENTE
                                cursor in gainDays -> ReserveLineState.PREVISTO
                                else -> ReserveLineState.PENDENTE
                            }
                            when (lineState) {
                                ReserveLineState.PREVISTO -> totalPrevisto = totalPrevisto.add(amt)
                                ReserveLineState.APORTADO -> totalAportado = totalAportado.add(amt)
                                ReserveLineState.PENDENTE -> totalPendente = totalPendente.add(amt)
                            }
                            val sourceLabel = if (alloc != null) {
                                val cycle = cyclesById[alloc.billingCycleId]
                                val dateStr = cycle?.paymentReceivedDate?.format(shortDateFmt)
                                if (dateStr != null) "Baixa $dateStr" else "Fatura baixada"
                            } else null

                            lines += ReserveVaultLineUi(
                                vaultId = vaultId,
                                vaultName = vault?.name ?: "Sem caixinha",
                                accountName = accName,
                                amount = amt,
                                state = lineState,
                                sourceCycleLabel = sourceLabel
                            )
                        }
                    }
                }

                if (lines.isNotEmpty() || wear.kmNaoInformado) {
                    val dayTotal = lines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.amount) }
                        .setScale(2, RoundingMode.HALF_UP)
                    dayGroups += ReserveDayGroupUi(
                        date = cursor,
                        label = cursor.format(dayLabelFmt).uppercase(ptLocale),
                        total = dayTotal,
                        lines = lines.sortedByDescending { it.amount },
                        kmNaoInformado = wear.kmNaoInformado
                    )
                }
                cursor = cursor.minusDays(1)
            }

            val monthGroups = dayGroups
                .groupBy { YearMonth.from(it.date) }
                .entries
                .sortedByDescending { it.key }
                .map { (ym, daysInMonth) ->
                    val weekGroups = daysInMonth
                        .groupBy { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                        .entries
                        .sortedByDescending { it.key }
                        .map { (weekStart, daysInWeek) ->
                            val weekEnd = weekStart.plusDays(6)
                            val weekTotal = daysInWeek.fold(BigDecimal.ZERO) { acc, d -> acc.add(d.total) }
                                .setScale(2, RoundingMode.HALF_UP)
                            ReserveWeekGroupUi(
                                weekKey = weekStart.toString(),
                                label = "Semana ${weekStart.format(shortDateFmt)} – ${weekEnd.format(shortDateFmt)}",
                                total = weekTotal,
                                days = daysInWeek.sortedByDescending { it.date }
                            )
                        }
                    val monthTotal = daysInMonth.fold(BigDecimal.ZERO) { acc, d -> acc.add(d.total) }
                        .setScale(2, RoundingMode.HALF_UP)
                    ReserveMonthGroupUi(
                        monthKey = ym.toString(),
                        label = ym.atDay(1).format(monthLabelFmt).replaceFirstChar { it.titlecase(ptLocale) },
                        total = monthTotal,
                        weeks = weekGroups
                    )
                }

            return ReserveToSeparateUiState(
                isLoading = false,
                periodFilter = periodFilter,
                hasConfiguredCosts = true,
                totalPrevisto = totalPrevisto.setScale(2, RoundingMode.HALF_UP),
                totalAportado = totalAportado.setScale(2, RoundingMode.HALF_UP),
                totalPendente = totalPendente.setScale(2, RoundingMode.HALF_UP),
                monthGroups = monthGroups
            )
        }
    }
}
