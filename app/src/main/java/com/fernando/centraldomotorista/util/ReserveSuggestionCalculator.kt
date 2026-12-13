package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.ReserveMode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

sealed interface ReserveSuggestionResult {
    data class Computed(
        val total: BigDecimal,
        val byVault: Map<String?, BigDecimal>
    ) : ReserveSuggestionResult

    data class Pending(
        val reason: String
    ) : ReserveSuggestionResult
}

object ReserveSuggestionCalculator {

    private const val INTERMEDIATE_SCALE = 6
    val ZERO_6: BigDecimal = BigDecimal.ZERO.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)

    fun plannedDaysInMonth(
        yearMonth: YearMonth,
        plannedWeekdays: Int,
        daysOff: Set<LocalDate>
    ): Set<LocalDate> {
        val result = linkedSetOf<LocalDate>()
        for (day in 1..yearMonth.lengthOfMonth()) {
            val date = yearMonth.atDay(day)
            val bit = 1 shl (date.dayOfWeek.value - 1)
            if ((plannedWeekdays and bit) != 0 && date !in daysOff) {
                result += date
            }
        }
        return result
    }

    fun parseDaysOff(daysOff: List<String>): Set<LocalDate> =
        daysOff.mapNotNull { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }.toSet()

    fun suggestForDay(
        date: LocalDate,
        fixedCosts: List<FixedCost>,
        versionsByCost: Map<String, List<FixedCostVersion>>,
        settings: CostCenterSettings?,
        wearResult: WearDayResult
    ): ReserveSuggestionResult {
        val mode = settings?.reserveMode ?: ReserveMode.CALENDAR
        val fixedEnabled = settings?.fixedCostProvisionEnabled ?: true
        val wearEnabled = settings?.wearProvisionEnabled ?: true
        val maintenanceVaultId = settings?.maintenanceVaultId

        val byVault = mutableMapOf<String?, BigDecimal>()

        if (fixedEnabled) {
            if (mode == ReserveMode.WORKING_DAYS) {
                val daysOffSet = parseDaysOff(settings?.daysOff.orEmpty())
                val plannedDays = plannedDaysInMonth(
                    yearMonth = YearMonth.from(date),
                    plannedWeekdays = settings?.plannedWeekdays ?: 127,
                    daysOff = daysOffSet
                )
                if (plannedDays.isEmpty()) {
                    return ReserveSuggestionResult.Pending(
                        "Nenhum dia de trabalho planejado neste mês"
                    )
                }
                if (date in plannedDays) {
                    val divisor = BigDecimal(plannedDays.size)
                    for (cost in fixedCosts) {
                        if (cost.analytical) continue
                        val monthlyEq = FixedCostCalculator.monthlyEquivalent(
                            cost = cost,
                            versions = versionsByCost[cost.id].orEmpty(),
                            date = date
                        )
                        if (monthlyEq > BigDecimal.ZERO) {
                            val quota = monthlyEq.divide(divisor, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                            byVault[cost.vaultId] = (byVault[cost.vaultId] ?: ZERO_6).add(quota)
                        }
                    }
                }
            } else {
                for (cost in fixedCosts) {
                    if (cost.analytical) continue
                    val quota = FixedCostCalculator.dailyQuota(
                        cost = cost,
                        versions = versionsByCost[cost.id].orEmpty(),
                        date = date
                    )
                    if (quota > BigDecimal.ZERO) {
                        byVault[cost.vaultId] = (byVault[cost.vaultId] ?: ZERO_6).add(quota)
                    }
                }
            }
        }

        if (wearEnabled && wearResult.total > BigDecimal.ZERO) {
            byVault[maintenanceVaultId] = (byVault[maintenanceVaultId] ?: ZERO_6).add(wearResult.total)
        }

        val total = byVault.values.fold(ZERO_6) { acc, v -> acc.add(v) }
        return ReserveSuggestionResult.Computed(
            total = total,
            byVault = byVault
        )
    }
}
