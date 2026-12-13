package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

object FixedCostCalculator {

    private const val INTERMEDIATE_SCALE = 6
    val ZERO_6: BigDecimal = BigDecimal.ZERO.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)

    fun activeVersion(versions: List<FixedCostVersion>, date: LocalDate): FixedCostVersion? =
        versions
            .filter { !it.effectiveFrom.isAfter(date) }
            .maxByOrNull { it.effectiveFrom }

    fun periodicityMonths(periodicity: FixedCostPeriodicity): Int = when (periodicity) {
        FixedCostPeriodicity.SEMANAL -> 0
        FixedCostPeriodicity.MENSAL -> 1
        FixedCostPeriodicity.BIMESTRAL -> 2
        FixedCostPeriodicity.TRIMESTRAL -> 3
        FixedCostPeriodicity.SEMESTRAL -> 6
        FixedCostPeriodicity.ANUAL -> 12
    }

    /**
     * Retorna os limites do ciclo [inicioInclusivo, fimExclusivo) para a [date].
     * Ciclos de meses são ancorados no mês de start_date; semanal é ancorado em start_date.
     */
    fun cycleBounds(cost: FixedCost, date: LocalDate): Pair<LocalDate, LocalDate> {
        val anchor = cost.startDate ?: date
        if (cost.periodicity == FixedCostPeriodicity.SEMANAL) {
            val daysBetween = ChronoUnit.DAYS.between(anchor, date)
            val cycleIdx = Math.floorDiv(daysBetween, 7L)
            val start = anchor.plusDays(cycleIdx * 7L)
            return start to start.plusDays(7L)
        }
        val months = periodicityMonths(cost.periodicity).toLong()
        val anchorYm = YearMonth.from(anchor)
        val dateYm = YearMonth.from(date)
        val monthsDiff = ChronoUnit.MONTHS.between(anchorYm, dateYm)
        val cycleIdx = Math.floorDiv(monthsDiff, months)
        val start = anchorYm.plusMonths(cycleIdx * months).atDay(1)
        val end = anchorYm.plusMonths((cycleIdx + 1) * months).atDay(1)
        return start to end
    }

    /**
     * Quota diária em escala 6. O último dia do ciclo absorve o resíduo de arredondamento.
     */
    fun dailyQuota(
        cost: FixedCost,
        versions: List<FixedCostVersion>,
        date: LocalDate
    ): BigDecimal {
        if (!isCostEligibleOn(cost, date)) return ZERO_6
        val version = activeVersion(versions, date) ?: return ZERO_6
        if (version.amount <= BigDecimal.ZERO) return ZERO_6

        val (cycleStart, cycleEnd) = cycleBounds(cost, date)
        val totalDays = ChronoUnit.DAYS.between(cycleStart, cycleEnd).toInt()
        if (totalDays <= 0) return ZERO_6

        val baseQuota = version.amount.divide(BigDecimal(totalDays), INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
        return if (date == cycleEnd.minusDays(1)) {
            val priorSum = baseQuota.multiply(BigDecimal(totalDays - 1))
            version.amount.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP).subtract(priorSum)
        } else {
            baseQuota
        }
    }

    fun monthlyEquivalent(
        cost: FixedCost,
        versions: List<FixedCostVersion>,
        date: LocalDate
    ): BigDecimal {
        if (!isCostEligibleOn(cost, date)) return ZERO_6
        val version = activeVersion(versions, date) ?: return ZERO_6
        if (version.amount <= BigDecimal.ZERO) return ZERO_6

        return if (cost.periodicity == FixedCostPeriodicity.SEMANAL) {
            version.amount
                .multiply(BigDecimal("52"))
                .divide(BigDecimal("12"), INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
        } else {
            val months = periodicityMonths(cost.periodicity)
            version.amount.divide(BigDecimal(months), INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
        }
    }

    fun nextDueDate(cost: FixedCost, today: LocalDate): LocalDate? {
        val startDate = cost.startDate ?: return null
        if (!cost.active || cost.deletedAt != null) return null
        if (cost.endDate != null && today.isAfter(cost.endDate)) return null

        val refDate = if (today.isBefore(startDate)) startDate else today
        val candidate = when (cost.periodicity) {
            FixedCostPeriodicity.SEMANAL -> {
                val targetDow = startDate.dayOfWeek
                val diff = (targetDow.value - refDate.dayOfWeek.value + 7) % 7
                refDate.plusDays(diff.toLong())
            }
            FixedCostPeriodicity.MENSAL -> {
                val dueDay = (cost.dueDay ?: startDate.dayOfMonth).coerceIn(1, 31)
                var ym = YearMonth.from(refDate)
                var d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                if (d.isBefore(refDate)) {
                    ym = ym.plusMonths(1)
                    d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                }
                d
            }
            FixedCostPeriodicity.BIMESTRAL,
            FixedCostPeriodicity.TRIMESTRAL,
            FixedCostPeriodicity.SEMESTRAL -> {
                val step = periodicityMonths(cost.periodicity).toLong()
                val dueDay = (cost.dueDay ?: startDate.dayOfMonth).coerceIn(1, 31)
                val anchorYm = YearMonth.from(startDate)
                val refYm = YearMonth.from(refDate)
                val diffMonths = ChronoUnit.MONTHS.between(anchorYm, refYm).coerceAtLeast(0L)
                var cycleIdx = diffMonths / step
                var ym = anchorYm.plusMonths(cycleIdx * step)
                var d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                if (d.isBefore(refDate)) {
                    cycleIdx++
                    ym = anchorYm.plusMonths(cycleIdx * step)
                    d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                }
                d
            }
            FixedCostPeriodicity.ANUAL -> {
                val dueMonth = (cost.dueMonth ?: startDate.monthValue).coerceIn(1, 12)
                val dueDay = (cost.dueDay ?: startDate.dayOfMonth).coerceIn(1, 31)
                var year = refDate.year
                var ym = YearMonth.of(year, dueMonth)
                var d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                if (d.isBefore(refDate)) {
                    year++
                    ym = YearMonth.of(year, dueMonth)
                    d = ym.atDay(minOf(dueDay, ym.lengthOfMonth()))
                }
                d
            }
        }
        return if (cost.endDate != null && candidate.isAfter(cost.endDate)) null else candidate
    }

    private fun isCostEligibleOn(cost: FixedCost, date: LocalDate): Boolean {
        val startDate = cost.startDate ?: return false
        if (!cost.active || cost.deletedAt != null) return false
        if (date.isBefore(startDate)) return false
        if (cost.endDate != null && date.isAfter(cost.endDate)) return false
        return true
    }
}
