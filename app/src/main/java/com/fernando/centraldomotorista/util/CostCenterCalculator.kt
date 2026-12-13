package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.DailyTotal
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.model.Route
import com.fernando.centraldomotorista.data.model.TransactionItem
import com.fernando.centraldomotorista.data.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

data class KmDay(
    val km: BigDecimal,
    val informed: Boolean
)

data class WearDayResult(
    val total: BigDecimal,
    val kmNaoInformado: Boolean,
    val expiredParts: List<String>
)

data class DayCost(
    val date: LocalDate,
    val fixedCostsTotal: BigDecimal,
    val fixedCostsByVault: Map<String?, BigDecimal>,
    val wearTotal: BigDecimal,
    val analyticalInfo: BigDecimal,
    val kmNaoInformado: Boolean,
    val expiredParts: List<String>
)

data class DayProfit(
    val date: LocalDate,
    val netEarnings: BigDecimal,
    val variableCosts: BigDecimal,
    val allocatedCosts: BigDecimal,
    val realProfit: BigDecimal,
    val kmNaoInformado: Boolean
)

object CostCenterCalculator {

    private const val INTERMEDIATE_SCALE = 6
    val ZERO_6: BigDecimal = BigDecimal.ZERO.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)

    fun kmForDay(
        routes: List<Route>,
        dailyTotals: List<DailyTotal>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): KmDay {
        val routeKm = routes
            .asSequence()
            .filter { it.occurredAt.atZoneSameInstant(zone).toLocalDate() == date }
            .fold(BigDecimal.ZERO) { acc, r -> acc.add(r.distanceKm) }

        val dailyKm = dailyTotals
            .asSequence()
            .filter { it.occurredAt.atZoneSameInstant(zone).toLocalDate() == date }
            .fold(BigDecimal.ZERO) { acc, d -> acc.add(d.distanceKm) }

        val total = routeKm.add(dailyKm)
        return KmDay(
            km = total,
            informed = total > BigDecimal.ZERO
        )
    }

    fun wearCostPerKm(
        part: PartMaintenance,
        linkedExpense: Expense?
    ): BigDecimal {
        if (linkedExpense == null || linkedExpense.amount <= BigDecimal.ZERO || part.lifeKm <= BigDecimal.ZERO) {
            return ZERO_6
        }
        return linkedExpense.amount.divide(part.lifeKm, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
    }

    fun wearProvisionForDay(
        date: LocalDate,
        parts: List<PartMaintenance>,
        expensesById: Map<String, Expense>,
        routes: List<Route>,
        dailyTotals: List<DailyTotal>,
        zone: ZoneId = ZoneId.systemDefault()
    ): WearDayResult {
        if (parts.isEmpty()) {
            return WearDayResult(ZERO_6, kmNaoInformado = false, expiredParts = emptyList())
        }

        val kmCache = mutableMapOf<LocalDate, KmDay>()
        fun kmOn(d: LocalDate): KmDay = kmCache.getOrPut(d) {
            kmForDay(routes, dailyTotals, d, zone)
        }

        val todayKm = kmOn(date)
        var totalWear = ZERO_6
        var anyKmMissing = false
        val expired = mutableListOf<String>()

        for (part in parts) {
            val changeDate = part.lastChangeAt.atZoneSameInstant(zone).toLocalDate()
            if (date.isBefore(changeDate)) continue

            val linkedExpense = part.expenseId?.let { expensesById[it] }
            val costPerKm = wearCostPerKm(part, linkedExpense)
            if (costPerKm <= BigDecimal.ZERO) continue

            val cap = linkedExpense!!.amount.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)

            var accumulatedBefore = ZERO_6
            var cursor = changeDate
            while (cursor.isBefore(date)) {
                val dayKm = kmOn(cursor)
                if (dayKm.informed) {
                    val raw = costPerKm.multiply(dayKm.km).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                    accumulatedBefore = minOf(cap, accumulatedBefore.add(raw))
                }
                cursor = cursor.plusDays(1)
            }

            if (accumulatedBefore >= cap) {
                expired += part.partName
                continue
            }

            if (!todayKm.informed) {
                anyKmMissing = true
                continue
            }

            val rawToday = costPerKm.multiply(todayKm.km).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
            val remaining = cap.subtract(accumulatedBefore).max(ZERO_6)
            val provisionedToday = minOf(rawToday, remaining)
            totalWear = totalWear.add(provisionedToday)
        }

        return WearDayResult(
            total = totalWear,
            kmNaoInformado = anyKmMissing,
            expiredParts = expired
        )
    }

    fun economicCostForDay(
        date: LocalDate,
        fixedCosts: List<FixedCost>,
        versionsByCost: Map<String, List<FixedCostVersion>>,
        settings: CostCenterSettings?,
        parts: List<PartMaintenance>,
        expensesById: Map<String, Expense>,
        routes: List<Route>,
        dailyTotals: List<DailyTotal>,
        zone: ZoneId = ZoneId.systemDefault()
    ): DayCost {
        val fixedEnabled = settings?.fixedCostProvisionEnabled ?: true
        val wearEnabled = settings?.wearProvisionEnabled ?: true

        var fixedTotal = ZERO_6
        var analyticalTotal = ZERO_6
        val byVault = mutableMapOf<String?, BigDecimal>()

        if (fixedEnabled) {
            for (cost in fixedCosts) {
                val versions = versionsByCost[cost.id].orEmpty()
                val quota = FixedCostCalculator.dailyQuota(cost, versions, date)
                if (quota > BigDecimal.ZERO) {
                    if (cost.analytical) {
                        analyticalTotal = analyticalTotal.add(quota)
                    } else {
                        fixedTotal = fixedTotal.add(quota)
                        byVault[cost.vaultId] = (byVault[cost.vaultId] ?: ZERO_6).add(quota)
                    }
                }
            }
        }

        val wear = if (wearEnabled) {
            wearProvisionForDay(date, parts, expensesById, routes, dailyTotals, zone)
        } else {
            WearDayResult(ZERO_6, kmNaoInformado = false, expiredParts = emptyList())
        }

        return DayCost(
            date = date,
            fixedCostsTotal = fixedTotal,
            fixedCostsByVault = byVault,
            wearTotal = wear.total,
            analyticalInfo = analyticalTotal,
            kmNaoInformado = wear.kmNaoInformado,
            expiredParts = wear.expiredParts
        )
    }

    fun computeRealProfit(
        date: LocalDate,
        items: List<TransactionItem>,
        dayCost: DayCost,
        zone: ZoneId = ZoneId.systemDefault()
    ): DayProfit {
        var netEarnings = ZERO_6
        var variableCosts = ZERO_6

        for (tx in items) {
            val txDate = tx.occurredAt.atZoneSameInstant(zone).toLocalDate()
            if (txDate != date) continue
            when (tx.type) {
                TransactionType.GANHO -> {
                    netEarnings = netEarnings.add(tx.netAmount.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP))
                }
                TransactionType.DESPESA -> {
                    val isMaintenance = tx.rawExpense?.category.equals("manutencao", ignoreCase = true) ||
                        tx.category.equals("MANUTENÇÃO", ignoreCase = true) ||
                        tx.category.equals("MANUTENCAO", ignoreCase = true)
                    if (!isMaintenance) {
                        variableCosts = variableCosts.add(tx.amount.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP))
                    }
                }
            }
        }

        val allocated = dayCost.fixedCostsTotal.add(dayCost.wearTotal)
        val realProfit = netEarnings.subtract(variableCosts).subtract(allocated)

        return DayProfit(
            date = date,
            netEarnings = netEarnings,
            variableCosts = variableCosts,
            allocatedCosts = allocated,
            realProfit = realProfit,
            kmNaoInformado = dayCost.kmNaoInformado
        )
    }
}
