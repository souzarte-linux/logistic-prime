package com.fernando.centraldomotorista.data.repository.costcenter

import androidx.room.withTransaction
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.remote.dto.toDto
import com.fernando.centraldomotorista.sync.SyncScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FixedCostSeeder @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val templateRepository: FixedCostTemplateRepository,
    private val syncScheduler: SyncScheduler
) {
    suspend fun seedIfNeeded(
        today: LocalDate = LocalDate.now(ZoneId.systemDefault())
    ): Int {
        val userId = userSession.currentUserId() ?: return 0
        val catalog = templateRepository.loadCatalog()
        val db = localDatabaseProvider.current()
        val existingSettings = db.costCenterSettingsDao().getByUserId(userId)?.toDomain()

        val needsSeed = existingSettings == null ||
            catalog.catalogVersion > existingSettings.seededCatalogVersion ||
            existingSettings.costCenterStartedOn == null

        if (!needsSeed) return 0

        val now = Instant.now()
        val dismissed = existingSettings?.dismissedSeedKeys?.toSet().orEmpty()
        val toInsert = mutableListOf<FixedCost>()

        for (template in catalog.items) {
            if (!template.preseed) continue
            if (template.key in dismissed) continue
            val alreadyExists = db.fixedCostDao().getByCatalogKey(userId, template.key) != null
            if (alreadyExists) continue

            val deterministicId = UUID.nameUUIDFromBytes(
                "$userId|fixed_cost|${template.key}".toByteArray(Charsets.UTF_8)
            ).toString()

            toInsert += FixedCost(
                id = deterministicId,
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
                seeded = true,
                notes = template.hint,
                active = true,
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
                syncState = SyncState.PENDENTE
            )
        }

        val updatedSettings = (existingSettings ?: CostCenterSettings(
            userId = userId,
            createdAt = now,
            updatedAt = now
        )).let { base ->
            base.copy(
                seededCatalogVersion = maxOf(base.seededCatalogVersion, catalog.catalogVersion),
                costCenterStartedOn = base.costCenterStartedOn ?: today,
                updatedAt = now,
                syncState = SyncState.PENDENTE
            )
        }

        db.withTransaction {
            for (cost in toInsert) {
                db.fixedCostDao().upsert(cost.toEntity(SyncState.PENDENTE))
                db.outboxDao().insert(
                    buildOutboxEntity(
                        tableName = "fixed_costs",
                        rowId = cost.id,
                        operation = "UPSERT",
                        dto = cost.toDto()
                    )
                )
            }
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
        notifyAfterMutation(syncScheduler)
        return toInsert.size
    }
}
