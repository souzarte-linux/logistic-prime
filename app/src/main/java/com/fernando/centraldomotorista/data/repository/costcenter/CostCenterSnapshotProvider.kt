package com.fernando.centraldomotorista.data.repository.costcenter

import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.DailyTotal
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.model.Route
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.repository.DailyTotalRepository
import com.fernando.centraldomotorista.data.repository.ExpenseRepository
import com.fernando.centraldomotorista.data.repository.PartMaintenanceRepository
import com.fernando.centraldomotorista.data.repository.RouteRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class CostCenterSnapshot(
    val fixedCosts: List<FixedCost> = emptyList(),
    val versionsByCost: Map<String, List<FixedCostVersion>> = emptyMap(),
    val settings: CostCenterSettings? = null,
    val parts: List<PartMaintenance> = emptyList(),
    val expensesById: Map<String, Expense> = emptyMap(),
    val routes: List<Route> = emptyList(),
    val dailyTotals: List<DailyTotal> = emptyList(),
    val vaultsById: Map<String, Vault> = emptyMap()
) {
    val hasConfiguredCosts: Boolean
        get() = fixedCosts.any { cost ->
            cost.active && cost.deletedAt == null && !versionsByCost[cost.id].isNullOrEmpty()
        } || parts.any { part ->
            val exp = part.expenseId?.let { expensesById[it] }
            exp != null && exp.amount > java.math.BigDecimal.ZERO && part.lifeKm > java.math.BigDecimal.ZERO
        }
}

@Singleton
class CostCenterSnapshotProvider @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession
) {
    private val partMaintenanceRepository = PartMaintenanceRepository()
    private val expenseRepository = ExpenseRepository()
    private val routeRepository = RouteRepository()
    private val dailyTotalRepository = DailyTotalRepository()

    suspend fun loadSnapshot(userIdOverride: String? = null): CostCenterSnapshot = withContext(Dispatchers.IO) {
        val userId = userIdOverride ?: userSession.currentUserId()
        if (userId.isNullOrBlank()) return@withContext CostCenterSnapshot()

        runCatching {
            coroutineScope {
                val db = localDatabaseProvider.current()
                val costsDeferred = async { db.fixedCostDao().observeActive(userId).first().map { it.toDomain() } }
                val versionsDeferred = async {
                    db.fixedCostVersionDao().observeAll(userId).first().map { it.toDomain() }
                        .groupBy { it.fixedCostId }
                }
                val settingsDeferred = async { db.costCenterSettingsDao().getByUserId(userId)?.toDomain() }
                val vaultsDeferred = async {
                    db.vaultDao().observeActive(userId).first().map { it.toDomain() }.associateBy { it.id }
                }
                val partsDeferred = async { runCatching { partMaintenanceRepository.getPartMaintenances(userId) }.getOrDefault(emptyList()) }
                val expensesDeferred = async { runCatching { expenseRepository.getExpenses(userId) }.getOrDefault(emptyList()) }
                val routesDeferred = async { runCatching { routeRepository.getRoutes(userId) }.getOrDefault(emptyList()) }
                val dailiesDeferred = async { runCatching { dailyTotalRepository.getDailyTotals(userId) }.getOrDefault(emptyList()) }

                CostCenterSnapshot(
                    fixedCosts = costsDeferred.await(),
                    versionsByCost = versionsDeferred.await(),
                    settings = settingsDeferred.await(),
                    parts = partsDeferred.await(),
                    expensesById = expensesDeferred.await().associateBy { it.id },
                    routes = routesDeferred.await(),
                    dailyTotals = dailiesDeferred.await(),
                    vaultsById = vaultsDeferred.await()
                )
            }
        }.getOrElse {
            CostCenterSnapshot()
        }
    }
}
