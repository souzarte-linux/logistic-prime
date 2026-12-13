package com.fernando.centraldomotorista.data.repository.costcenter

import androidx.room.withTransaction
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.AllocationStatus
import com.fernando.centraldomotorista.data.model.BillingCycle
import com.fernando.centraldomotorista.data.model.LedgerRefType
import com.fernando.centraldomotorista.data.model.ReserveAllocation
import com.fernando.centraldomotorista.data.model.ReserveAllocationDay
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.remote.dto.toDto
import com.fernando.centraldomotorista.data.repository.BillingCycleRepository
import com.fernando.centraldomotorista.sync.SyncScheduler
import com.fernando.centraldomotorista.util.CostCenterCalculator
import com.fernando.centraldomotorista.util.EarningsCalculator
import com.fernando.centraldomotorista.util.ReserveAllocationCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionResult
import com.fernando.centraldomotorista.util.VaultAllocationPreviewItem
import com.fernando.centraldomotorista.util.WearDayResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReserveAllocationService @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val snapshotProvider: CostCenterSnapshotProvider,
    private val ledgerRepository: LedgerRepository,
    private val syncScheduler: SyncScheduler
) : ReserveAllocationPort {

    internal var todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) }
    internal var zoneProvider: () -> ZoneId = { ZoneId.systemDefault() }

    override suspend fun buildPreview(
        cycle: BillingCycle,
        netTotalAmount: BigDecimal
    ): List<VaultAllocationPreviewItem> = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext emptyList()
        val snapshot = snapshotProvider.loadSnapshot(userId)
        buildPreviewFromSnapshot(cycle, netTotalAmount, snapshot, userId)
    }

    internal suspend fun buildPreviewFromSnapshot(
        cycle: BillingCycle,
        netTotalAmount: BigDecimal,
        snapshot: CostCenterSnapshot,
        userId: String
    ): List<VaultAllocationPreviewItem> {
        val today = todayProvider()
        val zone = zoneProvider()
        val settings = snapshot.settings
        val startedOn = settings?.costCenterStartedOn

        val rawEnd = if (cycle.includeEndDate) cycle.periodEnd else cycle.periodEnd.minusDays(1)
        val start = maxOf(cycle.periodStart, startedOn ?: cycle.periodStart)
        val end = minOf(rawEnd, today)
        if (end.isBefore(start)) return emptyList()

        val db = localDatabaseProvider.current()
        val accountsById = db.bankAccountDao().observeActive(userId).first().associateBy { it.id }
        val vaultNames = snapshot.vaultsById.mapValues { (_, vault) ->
            vault.name to accountsById[vault.accountId]?.name
        }

        val activeAllocations = db.reserveAllocationDao().observeAll(userId).first()
            .filter { it.status == AllocationStatus.ATIVA.key && it.deletedAt == null }
        val coveredDays = mutableSetOf<Pair<LocalDate, String?>>()
        for (alloc in activeAllocations) {
            db.reserveAllocationDayDao().getByAllocation(alloc.id).forEach { dayEntity ->
                coveredDays += dayEntity.day to dayEntity.platformId
            }
        }

        val platformNetByDay = mutableMapOf<LocalDate, BigDecimal>()
        val allPlatformsNetByDay = mutableMapOf<LocalDate, BigDecimal>()

        snapshot.routes.forEach { route ->
            val d = route.occurredAt.atZoneSameInstant(zone).toLocalDate()
            if (!d.isBefore(start) && !d.isAfter(end)) {
                val net = route.amount.add(route.tip).add(route.bonus)
                allPlatformsNetByDay[d] = (allPlatformsNetByDay[d] ?: BigDecimal.ZERO).add(net)
                if (route.platformId == cycle.platformId) {
                    platformNetByDay[d] = (platformNetByDay[d] ?: BigDecimal.ZERO).add(net)
                }
            }
        }
        snapshot.dailyTotals.forEach { dt ->
            val d = dt.occurredAt.atZoneSameInstant(zone).toLocalDate()
            if (!d.isBefore(start) && !d.isAfter(end)) {
                val net = EarningsCalculator.calcularGanhoLiquidoDoDia(dt, snapshot.routes, zone)
                allPlatformsNetByDay[d] = (allPlatformsNetByDay[d] ?: BigDecimal.ZERO).add(net)
                if (dt.platformId == cycle.platformId) {
                    platformNetByDay[d] = (platformNetByDay[d] ?: BigDecimal.ZERO).add(net)
                }
            }
        }

        val reserveByDayAndVault = mutableMapOf<LocalDate, Map<String?, BigDecimal>>()
        var cursor = start
        while (!cursor.isAfter(end)) {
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
                WearDayResult(CostCenterCalculator.ZERO_6, false, emptyList())
            }
            val result = ReserveSuggestionCalculator.suggestForDay(
                date = cursor,
                fixedCosts = snapshot.fixedCosts,
                versionsByCost = snapshot.versionsByCost,
                settings = settings,
                wearResult = wear
            )
            if (result is ReserveSuggestionResult.Computed) {
                reserveByDayAndVault[cursor] = result.byVault
            }
            cursor = cursor.plusDays(1)
        }

        return ReserveAllocationCalculator.preview(
            cycle = cycle,
            platformNetByDay = platformNetByDay,
            allPlatformsNetByDay = allPlatformsNetByDay,
            reserveByDayAndVault = reserveByDayAndVault,
            coveredDays = coveredDays,
            startedOn = startedOn,
            today = today,
            netCap = netTotalAmount,
            vaultNames = vaultNames
        )
    }

    override suspend fun confirm(
        cycleId: String,
        cycleNetTotal: BigDecimal,
        preview: List<VaultAllocationPreviewItem>
    ): ReserveConfirmResult = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: throw IllegalStateException("Sem sessão ativa")
        val selectedTotal = preview
            .filter { it.selected && it.amount > BigDecimal.ZERO }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
            .setScale(2, RoundingMode.HALF_UP)

        val safeCap = cycleNetTotal.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        require(selectedTotal <= safeCap) {
            "O total dos aportes ($selectedTotal) não pode ultrapassar o líquido da fatura ($safeCap)"
        }

        val db = localDatabaseProvider.current()
        val now = Instant.now()
        val existingForCycle = db.reserveAllocationDao().getByCycle(cycleId)
            .filter { it.status == AllocationStatus.ATIVA.key || it.status == AllocationStatus.DISPENSADA.key }
        val existingVaults = existingForCycle.map { it.vaultId }.toSet()

        val applied = mutableListOf<VaultAllocationPreviewItem>()
        var totalDeposited = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

        db.withTransaction {
            for (item in preview) {
                if (item.vaultId in existingVaults) continue

                val opId = deterministicOperationId(cycleId, item.vaultId)
                val isApplied = item.selected && item.amount > BigDecimal.ZERO
                val status = if (isApplied) AllocationStatus.ATIVA else AllocationStatus.DISPENSADA
                val finalAmount = if (isApplied) item.amount.setScale(2, RoundingMode.HALF_UP) else BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

                val allocation = ReserveAllocation(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    billingCycleId = cycleId,
                    vaultId = item.vaultId,
                    suggestedAmount = item.suggestedAmount.setScale(2, RoundingMode.HALF_UP),
                    amount = finalAmount,
                    netCapApplied = item.capApplied,
                    status = status,
                    operationId = opId,
                    createdAt = now,
                    updatedAt = now,
                    syncState = SyncState.PENDENTE
                )

                db.reserveAllocationDao().upsert(allocation.toEntity(SyncState.PENDENTE))
                db.outboxDao().insert(
                    buildOutboxEntity(
                        tableName = "reserve_allocations",
                        rowId = allocation.id,
                        operation = "UPSERT",
                        dto = allocation.toDto()
                    )
                )

                if (isApplied) {
                    val dayEntities = item.days.map { dayItem ->
                        ReserveAllocationDay(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            allocationId = allocation.id,
                            day = dayItem.day,
                            platformId = dayItem.platformId,
                            suggestedAmount = dayItem.suggestedAmount.setScale(6, RoundingMode.HALF_UP),
                            createdAt = now,
                            updatedAt = now,
                            syncState = SyncState.PENDENTE
                        )
                    }
                    if (dayEntities.isNotEmpty()) {
                        db.reserveAllocationDayDao().upsertAll(dayEntities.map { it.toEntity(SyncState.PENDENTE) })
                        db.outboxDao().insertAll(
                            dayEntities.map { dayModel ->
                                buildOutboxEntity(
                                    tableName = "reserve_allocation_days",
                                    rowId = dayModel.id,
                                    operation = "UPSERT",
                                    dto = dayModel.toDto()
                                )
                            }
                        )
                    }

                    ledgerRepository.aportarInTransaction(
                        db = db,
                        userId = userId,
                        vaultId = item.vaultId,
                        amount = finalAmount,
                        occurredAt = now,
                        refType = LedgerRefType.BAIXA_FATURA,
                        refId = cycleId,
                        note = "Aporte automático — baixa de fatura",
                        operationId = opId
                    )

                    applied += item.copy(amount = finalAmount)
                    totalDeposited = totalDeposited.add(finalAmount)
                }
            }
        }
        notifyAfterMutation(syncScheduler)
        ReserveConfirmResult(
            appliedItems = applied,
            totalDeposited = totalDeposited
        )
    }

    override suspend fun undo(cycleId: String): ReserveUndoResult = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext ReserveUndoResult(0, emptyList())
        val db = localDatabaseProvider.current()
        val now = Instant.now()
        val allocations = db.reserveAllocationDao().getByCycle(cycleId)
            .map { it.toDomain() }
            .filter { it.status == AllocationStatus.ATIVA || it.status == AllocationStatus.DISPENSADA }

        if (allocations.isEmpty()) {
            return@withContext ReserveUndoResult(0, emptyList())
        }

        val negativeVaultNames = mutableListOf<String>()
        var undoneCount = 0

        db.withTransaction {
            val activeVaultIds = allocations.filter { it.status == AllocationStatus.ATIVA }.map { it.vaultId }.distinct()
            if (activeVaultIds.isNotEmpty()) {
                val undoOpId = UUID.nameUUIDFromBytes("undo|$cycleId|${now.toEpochMilli()}".toByteArray(Charsets.UTF_8)).toString()
                ledgerRepository.estornarPorReferenciaInTransaction(
                    db = db,
                    userId = userId,
                    refType = LedgerRefType.BAIXA_FATURA,
                    refId = cycleId,
                    occurredAt = now,
                    note = "Estorno por desfazer baixa de fatura",
                    operationId = undoOpId
                )
                for (vaultId in activeVaultIds) {
                    val balance = ledgerRepository.computeVaultBalance(db, vaultId)
                    if (balance < BigDecimal.ZERO) {
                        val vaultName = db.vaultDao().getById(vaultId)?.name ?: "Caixinha"
                        negativeVaultNames += vaultName
                    }
                }
            }

            for (alloc in allocations) {
                val updated = alloc.copy(
                    status = AllocationStatus.DESFEITA,
                    undoneAt = now,
                    updatedAt = now,
                    syncState = SyncState.PENDENTE
                )
                db.reserveAllocationDao().upsert(updated.toEntity(SyncState.PENDENTE))
                db.outboxDao().insert(
                    buildOutboxEntity(
                        tableName = "reserve_allocations",
                        rowId = updated.id,
                        operation = "UPSERT",
                        dto = updated.toDto()
                    )
                )
                undoneCount++
            }
        }
        notifyAfterMutation(syncScheduler)
        ReserveUndoResult(
            undoneCount = undoneCount,
            negativeBalanceVaultNames = negativeVaultNames
        )
    }

    override suspend fun getAllocatedTotalForCycle(cycleId: String): BigDecimal = withContext(Dispatchers.IO) {
        val db = localDatabaseProvider.current()
        db.reserveAllocationDao().getByCycle(cycleId)
            .filter { it.status == AllocationStatus.ATIVA.key && it.deletedAt == null }
            .fold(BigDecimal.ZERO) { acc, e -> acc.add(e.amount) }
            .setScale(2, RoundingMode.HALF_UP)
    }

    suspend fun reconcile(
        billingCycleRepository: BillingCycleRepository = BillingCycleRepository()
    ): Int = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext 0
        val db = localDatabaseProvider.current()
        val settings = db.costCenterSettingsDao().getByUserId(userId)?.toDomain()
        val startedOn = settings?.costCenterStartedOn

        val cyclesWithTotals = billingCycleRepository.getBillingCyclesWithTotals(userId)
        val cyclesById = cyclesWithTotals.associateBy { it.cycle.id }
        val existingAllocations = db.reserveAllocationDao().observeAll(userId).first()
        val allocationsByCycle = existingAllocations.groupBy { it.billingCycleId }

        var actions = 0

        // (a) Ciclos pagos >= cost_center_started_on sem nenhuma alocação
        for (cycleWithTotals in cyclesWithTotals) {
            val cycle = cycleWithTotals.cycle
            if (cycle.status != "pago") continue
            val receivedDate = cycle.paymentReceivedDate ?: continue
            if (startedOn != null && receivedDate.isBefore(startedOn)) continue
            if (!allocationsByCycle[cycle.id].isNullOrEmpty()) continue

            val preview = buildPreview(cycle, cycleWithTotals.totalAmount)
            if (preview.isNotEmpty()) {
                confirm(cycle.id, cycleWithTotals.totalAmount, preview)
                actions++
            }
        }

        // (b) Alocações ATIVA cujo ciclo não está mais pago -> estorna e marca DESFEITA
        for ((cycleId, allocs) in allocationsByCycle) {
            val hasActive = allocs.any { it.status == AllocationStatus.ATIVA.key }
            if (!hasActive) continue
            val cycle = cyclesById[cycleId]?.cycle
            if (cycle == null || cycle.status != "pago") {
                undo(cycleId)
                actions++
            }
        }

        actions
    }

    companion object {
        fun deterministicOperationId(cycleId: String, vaultId: String): String =
            UUID.nameUUIDFromBytes("$cycleId|$vaultId|v1".toByteArray(Charsets.UTF_8)).toString()
    }
}
