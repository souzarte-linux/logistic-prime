package com.fernando.centraldomotorista.data.repository.costcenter

import androidx.room.withTransaction
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostPayment
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.LedgerRefType
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.remote.dto.toDto
import com.fernando.centraldomotorista.sync.SyncScheduler
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

class DuplicateCompetenceException(message: String) : IllegalStateException(message)

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FixedCostRepository @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val ledgerRepository: LedgerRepository,
    private val syncScheduler: SyncScheduler
) {
    private fun requireUserId(): String =
        userSession.currentUserId() ?: throw IllegalStateException("Sem sessão ativa")

    fun observeActive(): Flow<List<FixedCost>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostDao().observeActive(userId)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observeAll(): Flow<List<FixedCost>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostDao().observeAll(userId)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observeVersions(fixedCostId: String): Flow<List<FixedCostVersion>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostVersionDao().observeByFixedCost(fixedCostId)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observeAllVersions(): Flow<List<FixedCostVersion>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostVersionDao().observeAll(userId)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observePayments(fixedCostId: String): Flow<List<FixedCostPayment>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostPaymentDao().observeByFixedCost(fixedCostId)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observeAllPayments(): Flow<List<FixedCostPayment>> =
        userSession.userIdFlow.flatMapLatest { userId ->
            if (userId.isNullOrBlank()) flowOf(emptyList())
            else localDatabaseProvider.current().fixedCostPaymentDao().observeAll(userId)
                .map { list -> list.map { it.toDomain() } }
        }

    suspend fun getById(id: String): FixedCost? =
        localDatabaseProvider.current().fixedCostDao().getById(id)?.toDomain()

    suspend fun saveFixedCost(fixedCost: FixedCost): FixedCost {
        val userId = requireUserId()
        val now = Instant.now()
        val toSave = fixedCost.copy(
            userId = userId,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        val db = localDatabaseProvider.current()
        db.withTransaction {
            db.fixedCostDao().upsert(toSave.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_costs",
                    rowId = toSave.id,
                    operation = "UPSERT",
                    dto = toSave.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return toSave
    }

    suspend fun saveVersion(version: FixedCostVersion): FixedCostVersion {
        val userId = requireUserId()
        val now = Instant.now()
        val toSave = version.copy(
            userId = userId,
            amount = version.amount.setScale(2, RoundingMode.HALF_UP),
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        val db = localDatabaseProvider.current()
        db.withTransaction {
            db.fixedCostVersionDao().upsert(toSave.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_versions",
                    rowId = toSave.id,
                    operation = "UPSERT",
                    dto = toSave.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return toSave
    }

    suspend fun savePayment(payment: FixedCostPayment): FixedCostPayment {
        val userId = requireUserId()
        val now = Instant.now()
        val toSave = payment.copy(
            userId = userId,
            amount = payment.amount.setScale(2, RoundingMode.HALF_UP),
            vaultAmount = payment.vaultAmount.setScale(2, RoundingMode.HALF_UP),
            accountAmount = payment.accountAmount.setScale(2, RoundingMode.HALF_UP),
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        val db = localDatabaseProvider.current()
        db.withTransaction {
            db.fixedCostPaymentDao().upsert(toSave.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_payments",
                    rowId = toSave.id,
                    operation = "UPSERT",
                    dto = toSave.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return toSave
    }

    /**
     * Custo fixo excluído/arquivado NUNCA remove fixed_cost_versions nem fixed_cost_payments.
     */
    suspend fun archiveOrDelete(id: String): FixedCost? {
        requireUserId()
        val db = localDatabaseProvider.current()
        val existing = db.fixedCostDao().getById(id)?.toDomain() ?: return null
        val hasReference = db.fixedCostVersionDao().existsByFixedCostId(id) ||
            db.fixedCostPaymentDao().existsByFixedCostId(id)

        val now = Instant.now()
        val updated = if (hasReference) {
            existing.copy(active = false, updatedAt = now, syncState = SyncState.PENDENTE)
        } else {
            existing.copy(active = false, deletedAt = now, updatedAt = now, syncState = SyncState.PENDENTE)
        }

        db.withTransaction {
            db.fixedCostDao().upsert(updated.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_costs",
                    rowId = updated.id,
                    operation = "UPSERT",
                    dto = updated.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return updated
    }

    suspend fun setInitialValue(
        fixedCostId: String,
        amount: BigDecimal,
        periodicity: FixedCostPeriodicity,
        dueDay: Int?,
        dueMonth: Int?,
        effectiveFrom: LocalDate,
        vaultId: String?
    ): FixedCostVersion {
        val userId = requireUserId()
        val normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP)
        require(normalizedAmount > BigDecimal.ZERO) { "Valor deve ser maior que zero" }
        val db = localDatabaseProvider.current()
        val existing = db.fixedCostDao().getById(fixedCostId)?.toDomain()
            ?: throw IllegalArgumentException("Custo fixo não encontrado")

        val now = Instant.now()
        val updatedCost = existing.copy(
            periodicity = periodicity,
            dueDay = dueDay,
            dueMonth = dueMonth,
            startDate = existing.startDate ?: effectiveFrom,
            vaultId = vaultId,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        val version = FixedCostVersion(
            id = UUID.randomUUID().toString(),
            userId = userId,
            fixedCostId = fixedCostId,
            amount = normalizedAmount,
            effectiveFrom = effectiveFrom,
            createdAt = now,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        db.withTransaction {
            db.fixedCostDao().upsert(updatedCost.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_costs",
                    rowId = updatedCost.id,
                    operation = "UPSERT",
                    dto = updatedCost.toDto()
                )
            )
            db.fixedCostVersionDao().upsert(version.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_versions",
                    rowId = version.id,
                    operation = "UPSERT",
                    dto = version.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return version
    }

    suspend fun addNewVersion(
        fixedCostId: String,
        amount: BigDecimal,
        effectiveFrom: LocalDate
    ): FixedCostVersion {
        val userId = requireUserId()
        val normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP)
        require(normalizedAmount > BigDecimal.ZERO) { "Valor deve ser maior que zero" }
        val db = localDatabaseProvider.current()
        val existingOnDate = db.fixedCostVersionDao()
            .getByFixedCostAndEffectiveFrom(fixedCostId, effectiveFrom)
            ?.toDomain()
        val now = Instant.now()
        val version = existingOnDate?.copy(
            amount = normalizedAmount,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        ) ?: FixedCostVersion(
            id = UUID.randomUUID().toString(),
            userId = userId,
            fixedCostId = fixedCostId,
            amount = normalizedAmount,
            effectiveFrom = effectiveFrom,
            createdAt = now,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        db.withTransaction {
            db.fixedCostVersionDao().upsert(version.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_versions",
                    rowId = version.id,
                    operation = "UPSERT",
                    dto = version.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return version
    }

    suspend fun correctVersion(
        versionId: String,
        newAmount: BigDecimal
    ): FixedCostVersion {
        requireUserId()
        val normalizedAmount = newAmount.setScale(2, RoundingMode.HALF_UP)
        require(normalizedAmount > BigDecimal.ZERO) { "Valor deve ser maior que zero" }
        val db = localDatabaseProvider.current()
        val existing = db.fixedCostVersionDao().getById(versionId)?.toDomain()
            ?: throw IllegalArgumentException("Versão não encontrada")
        val updated = existing.copy(
            amount = normalizedAmount,
            updatedAt = Instant.now(),
            syncState = SyncState.PENDENTE
        )
        db.withTransaction {
            db.fixedCostVersionDao().upsert(updated.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_versions",
                    rowId = updated.id,
                    operation = "UPSERT",
                    dto = updated.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return updated
    }

    /**
     * Exclusão lógica: mantém versões e pagamentos para preservar o histórico.
     * Se era pré-cadastrado (seeded), registra a chave em dismissed_seed_keys.
     */
    suspend fun softDelete(fixedCostId: String): FixedCost? {
        val userId = requireUserId()
        val db = localDatabaseProvider.current()
        val existing = db.fixedCostDao().getById(fixedCostId)?.toDomain() ?: return null
        val now = Instant.now()
        val updated = existing.copy(
            active = false,
            deletedAt = now,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )
        val settings = db.costCenterSettingsDao().getByUserId(userId)?.toDomain()
        val catalogKey = existing.catalogKey
        val updatedSettings = if (existing.seeded && !catalogKey.isNullOrBlank()) {
            val base = settings ?: CostCenterSettings(userId = userId, createdAt = now, updatedAt = now)
            if (catalogKey in base.dismissedSeedKeys) null
            else base.copy(
                dismissedSeedKeys = base.dismissedSeedKeys + catalogKey,
                updatedAt = now,
                syncState = SyncState.PENDENTE
            )
        } else {
            null
        }

        db.withTransaction {
            db.fixedCostDao().upsert(updated.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_costs",
                    rowId = updated.id,
                    operation = "UPSERT",
                    dto = updated.toDto()
                )
            )
            if (updatedSettings != null) {
                db.costCenterSettingsDao().upsert(updatedSettings.toEntity(SyncState.PENDENTE))
                db.outboxDao().insert(
                    buildOutboxEntity(
                        tableName = "cost_center_settings",
                        rowId = updatedSettings.userId,
                        operation = "UPSERT",
                        dto = updatedSettings.toDto()
                    )
                )
            }
        }
        notifyAfterMutation(syncScheduler)
        return updated
    }

    suspend fun addFromCatalog(template: FixedCostTemplate): FixedCost {
        val userId = requireUserId()
        val db = localDatabaseProvider.current()
        val now = Instant.now()
        val existingByKey = db.fixedCostDao().getByCatalogKey(userId, template.key)?.toDomain()
        val cost = if (existingByKey != null && template.key != "outro") {
            existingByKey.copy(
                name = template.name,
                category = template.categoryEnum(),
                periodicity = template.periodicityEnum(),
                analytical = template.analytical,
                active = true,
                deletedAt = null,
                updatedAt = now,
                syncState = SyncState.PENDENTE
            )
        } else {
            FixedCost(
                id = UUID.randomUUID().toString(),
                userId = userId,
                name = template.name,
                category = template.categoryEnum(),
                catalogKey = template.key,
                periodicity = template.periodicityEnum(),
                dueDay = null,
                dueMonth = null,
                startDate = null,
                endDate = null,
                vaultId = null,
                isVehicleRelated = template.category.startsWith("veiculo") || template.category == "garagem",
                analytical = template.analytical,
                seeded = template.preseed,
                notes = template.hint,
                active = true,
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
                syncState = SyncState.PENDENTE
            )
        }

        val settings = db.costCenterSettingsDao().getByUserId(userId)?.toDomain()
        val updatedSettings = if (settings != null && template.key in settings.dismissedSeedKeys) {
            settings.copy(
                dismissedSeedKeys = settings.dismissedSeedKeys - template.key,
                updatedAt = now,
                syncState = SyncState.PENDENTE
            )
        } else null

        db.withTransaction {
            db.fixedCostDao().upsert(cost.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_costs",
                    rowId = cost.id,
                    operation = "UPSERT",
                    dto = cost.toDto()
                )
            )
            if (updatedSettings != null) {
                db.costCenterSettingsDao().upsert(updatedSettings.toEntity(SyncState.PENDENTE))
                db.outboxDao().insert(
                    buildOutboxEntity(
                        tableName = "cost_center_settings",
                        rowId = updatedSettings.userId,
                        operation = "UPSERT",
                        dto = updatedSettings.toDto()
                    )
                )
            }
        }
        notifyAfterMutation(syncScheduler)
        return cost
    }

    suspend fun payFixedCost(
        cost: FixedCost,
        competenceDate: LocalDate,
        amount: BigDecimal,
        paidAt: Instant,
        paymentSource: PaymentSource,
        operationId: String,
        notes: String? = null
    ): FixedCostPayment {
        val userId = requireUserId()
        val total = amount.setScale(2, RoundingMode.HALF_UP)
        val vaultPart = paymentSource.vaultAmount.setScale(2, RoundingMode.HALF_UP)
        val accountPart = paymentSource.accountAmount.setScale(2, RoundingMode.HALF_UP)
        require(total > BigDecimal.ZERO) { "Valor do pagamento deve ser maior que zero" }
        require(vaultPart >= BigDecimal.ZERO && accountPart >= BigDecimal.ZERO) {
            "Partes do pagamento não podem ser negativas"
        }
        require(vaultPart.add(accountPart).compareTo(total) == 0) {
            "Soma das origens deve ser igual ao valor do pagamento"
        }

        val db = localDatabaseProvider.current()
        if (db.fixedCostPaymentDao().existsByCompetence(cost.id, competenceDate)) {
            throw DuplicateCompetenceException("Já existe um pagamento registrado para esta competência")
        }

        val now = Instant.now()
        val paymentId = UUID.randomUUID().toString()
        val payment = FixedCostPayment(
            id = paymentId,
            userId = userId,
            fixedCostId = cost.id,
            competenceDate = competenceDate,
            paidAt = paidAt,
            amount = total,
            sourceAccountId = paymentSource.accountId,
            sourceVaultId = if (vaultPart > BigDecimal.ZERO) paymentSource.vaultId else null,
            vaultAmount = vaultPart,
            accountAmount = accountPart,
            operationId = operationId,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            syncState = SyncState.PENDENTE
        )

        db.withTransaction {
            if (vaultPart > BigDecimal.ZERO) {
                val vaultId = requireNotNull(paymentSource.vaultId) {
                    "Caixinha obrigatória quando parte da caixinha > 0"
                }
                ledgerRepository.registrarPagamentoInTransaction(
                    db = db,
                    userId = userId,
                    refType = LedgerRefType.CUSTO_FIXO,
                    refId = paymentId,
                    vaultId = vaultId,
                    vaultAmount = vaultPart,
                    occurredAt = paidAt,
                    note = "Pagamento: ${cost.name}",
                    operationId = operationId
                )
            }
            db.fixedCostPaymentDao().upsert(payment.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "fixed_cost_payments",
                    rowId = payment.id,
                    operation = "UPSERT",
                    dto = payment.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        return payment
    }
}
