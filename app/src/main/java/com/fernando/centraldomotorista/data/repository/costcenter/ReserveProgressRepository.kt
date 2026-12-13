package com.fernando.centraldomotorista.data.repository.costcenter

import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.LedgerEntry
import com.fernando.centraldomotorista.data.model.LedgerEntryType
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.util.CostCenterCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class VaultReserveProgress(
    val vault: Vault,
    val due: BigDecimal,
    val deposited: BigDecimal,
    val missing: BigDecimal
)

@Singleton
class ReserveProgressRepository @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val snapshotProvider: CostCenterSnapshotProvider
) {
    suspend fun computeProgress(
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<VaultReserveProgress> = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext emptyList()
        val snapshot = snapshotProvider.loadSnapshot(userId)
        val db = localDatabaseProvider.current()
        val allLedger = db.vaultLedgerDao().observeAll(userId).first().map { it.toDomain() }
        computeProgressFromData(snapshot, allLedger, today, zone)
    }

    companion object {
        fun computeProgressFromData(
            snapshot: CostCenterSnapshot,
            allLedgerEntries: List<LedgerEntry>,
            today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
            zone: ZoneId = ZoneId.systemDefault()
        ): List<VaultReserveProgress> {
        val settings: CostCenterSettings? = snapshot.settings
        val startedOn = settings?.costCenterStartedOn
        val reserveVaultIds = buildSet {
            snapshot.fixedCosts
                .filter { it.active && it.deletedAt == null && !it.analytical && !snapshot.versionsByCost[it.id].isNullOrEmpty() }
                .mapNotNullTo(this) { it.vaultId }
            settings?.maintenanceVaultId?.let { add(it) }
        }
        if (reserveVaultIds.isEmpty()) return emptyList()

        val activeVaults = snapshot.vaultsById.values.filter {
            it.active && it.deletedAt == null && it.id in reserveVaultIds
        }.sortedBy { it.name }
        if (activeVaults.isEmpty()) return emptyList()

        val earliestStart = activeVaults.minOf { v ->
            listOfNotNull(v.trackingStartDate, startedOn).maxOrNull() ?: v.trackingStartDate
        }
        if (earliestStart.isAfter(today)) return emptyList()

        val suggestionsByDay = mutableMapOf<LocalDate, Map<String?, BigDecimal>>()
        var cursor = earliestStart
        while (!cursor.isAfter(today)) {
            val wear = if (settings?.wearProvisionEnabled != false) {
                CostCenterCalculator.wearProvisionForDay(
                    date = cursor,
                    parts = snapshot.parts,
                    expensesById = snapshot.expensesById,
                    routes = snapshot.routes,
                    dailyTotals = snapshot.dailyTotals,
                    zone = zone
                )
            } else {
                com.fernando.centraldomotorista.util.WearDayResult(
                    total = CostCenterCalculator.ZERO_6,
                    kmNaoInformado = false,
                    expiredParts = emptyList()
                )
            }
            val result = ReserveSuggestionCalculator.suggestForDay(
                date = cursor,
                fixedCosts = snapshot.fixedCosts,
                versionsByCost = snapshot.versionsByCost,
                settings = settings,
                wearResult = wear
            )
            if (result is ReserveSuggestionResult.Computed) {
                suggestionsByDay[cursor] = result.byVault
            }
            cursor = cursor.plusDays(1)
        }

        val entriesById = allLedgerEntries.associateBy { it.id }

        return activeVaults.map { vault ->
            val vaultStart = listOfNotNull(vault.trackingStartDate, startedOn).maxOrNull() ?: vault.trackingStartDate
            var dueSum = BigDecimal.ZERO
            var day = vaultStart
            while (!day.isAfter(today)) {
                val dayMap = suggestionsByDay[day]
                if (dayMap != null) {
                    dueSum = dueSum.add(dayMap[vault.id] ?: BigDecimal.ZERO)
                }
                day = day.plusDays(1)
            }

            val depositedSum = allLedgerEntries
                .asSequence()
                .filter { entry ->
                    entry.vaultId == vault.id &&
                        !entry.occurredAt.atZone(zone).toLocalDate().isBefore(vaultStart) &&
                        !entry.occurredAt.atZone(zone).toLocalDate().isAfter(today)
                }
                .filter { entry ->
                    when (entry.entryType) {
                        LedgerEntryType.APORTE -> true
                        LedgerEntryType.TRANSFERENCIA -> entry.amount > BigDecimal.ZERO
                        LedgerEntryType.ESTORNO -> {
                            val orig = entry.reversesEntryId?.let { entriesById[it] }
                            orig != null && (
                                orig.entryType == LedgerEntryType.APORTE ||
                                    (orig.entryType == LedgerEntryType.TRANSFERENCIA && orig.amount > BigDecimal.ZERO)
                                )
                        }
                        else -> false
                    }
                }
                .fold(BigDecimal.ZERO) { acc, entry -> acc.add(entry.amount) }

            val due = dueSum.setScale(2, RoundingMode.HALF_UP)
            val deposited = depositedSum.setScale(2, RoundingMode.HALF_UP)
            val missing = due.subtract(deposited).setScale(2, RoundingMode.HALF_UP)
            VaultReserveProgress(
                vault = vault,
                due = due,
                deposited = deposited,
                missing = missing
            )
        }
        }
    }
}
