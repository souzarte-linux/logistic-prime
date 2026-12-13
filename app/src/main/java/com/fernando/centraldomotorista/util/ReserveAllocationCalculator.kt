package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.BillingCycle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

data class VaultAllocationDayItem(
    val day: LocalDate,
    val platformId: String?,
    val suggestedAmount: BigDecimal
)

data class VaultAllocationPreviewItem(
    val vaultId: String,
    val vaultName: String,
    val accountName: String?,
    val suggestedAmount: BigDecimal,
    val amount: BigDecimal,
    val capApplied: Boolean,
    val selected: Boolean = true,
    val days: List<VaultAllocationDayItem> = emptyList()
)

object ReserveAllocationCalculator {

    private const val INTERMEDIATE_SCALE = 6
    private val ZERO_6: BigDecimal = BigDecimal.ZERO.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)

    fun preview(
        cycle: BillingCycle,
        platformNetByDay: Map<LocalDate, BigDecimal>,
        allPlatformsNetByDay: Map<LocalDate, BigDecimal>,
        reserveByDayAndVault: Map<LocalDate, Map<String?, BigDecimal>>,
        coveredDays: Set<Pair<LocalDate, String?>>,
        startedOn: LocalDate?,
        today: LocalDate,
        netCap: BigDecimal,
        vaultNames: Map<String, Pair<String, String?>>
    ): List<VaultAllocationPreviewItem> {
        val rawEnd = if (cycle.includeEndDate) cycle.periodEnd else cycle.periodEnd.minusDays(1)
        val start = maxOf(cycle.periodStart, startedOn ?: cycle.periodStart)
        val end = minOf(rawEnd, today)
        if (end.isBefore(start)) return emptyList()

        val daysByVault = mutableMapOf<String, MutableList<VaultAllocationDayItem>>()
        val sumByVault = mutableMapOf<String, BigDecimal>()

        var cursor = start
        while (!cursor.isAfter(end)) {
            val dayReserves = reserveByDayAndVault[cursor].orEmpty()
            if (dayReserves.isNotEmpty()) {
                val totalDayNet = allPlatformsNetByDay[cursor] ?: BigDecimal.ZERO
                if (totalDayNet > BigDecimal.ZERO) {
                    val key = cursor to cycle.platformId
                    if (key !in coveredDays) {
                        val platNet = platformNetByDay[cursor] ?: BigDecimal.ZERO
                        if (platNet > BigDecimal.ZERO) {
                            val ratio = platNet.divide(totalDayNet, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                            dayReserves.forEach { (vaultId, reserveAmt) ->
                                if (vaultId != null && reserveAmt > BigDecimal.ZERO) {
                                    val alloc = reserveAmt.multiply(ratio)
                                        .setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                                    if (alloc > BigDecimal.ZERO) {
                                        sumByVault[vaultId] = (sumByVault[vaultId] ?: ZERO_6).add(alloc)
                                        daysByVault.getOrPut(vaultId) { mutableListOf() }.add(
                                            VaultAllocationDayItem(
                                                day = cursor,
                                                platformId = cycle.platformId,
                                                suggestedAmount = alloc
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val noGainKey: Pair<LocalDate, String?> = cursor to null
                    if (noGainKey !in coveredDays) {
                        dayReserves.forEach { (vaultId, reserveAmt) ->
                            if (vaultId != null && reserveAmt > BigDecimal.ZERO) {
                                val alloc = reserveAmt.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                                sumByVault[vaultId] = (sumByVault[vaultId] ?: ZERO_6).add(alloc)
                                daysByVault.getOrPut(vaultId) { mutableListOf() }.add(
                                    VaultAllocationDayItem(
                                        day = cursor,
                                        platformId = null,
                                        suggestedAmount = alloc
                                    )
                                )
                            }
                        }
                    }
                }
            }
            cursor = cursor.plusDays(1)
        }

        val rawSuggestions = sumByVault.entries
            .mapNotNull { (vaultId, sum6) ->
                val rounded = sum6.setScale(2, RoundingMode.HALF_UP)
                if (rounded > BigDecimal.ZERO) vaultId to rounded else null
            }
            .sortedByDescending { it.second }

        if (rawSuggestions.isEmpty()) return emptyList()

        val safeCap = netCap.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val totalSuggested = rawSuggestions.fold(BigDecimal.ZERO) { acc, pair -> acc.add(pair.second) }
        val capApplied = totalSuggested > safeCap

        val finalAmounts: Map<String, BigDecimal> = if (!capApplied) {
            rawSuggestions.toMap()
        } else if (safeCap <= BigDecimal.ZERO) {
            rawSuggestions.associate { it.first to BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) }
        } else {
            val scaled = rawSuggestions.map { (vaultId, sug) ->
                val amt = sug.multiply(safeCap)
                    .divide(totalSuggested, 2, RoundingMode.HALF_UP)
                vaultId to amt
            }.toMap().toMutableMap()

            val currentSum = scaled.values.fold(BigDecimal.ZERO, BigDecimal::add)
            val diff = safeCap.subtract(currentSum)
            if (diff.compareTo(BigDecimal.ZERO) != 0) {
                val targetKey = rawSuggestions.first().first
                scaled[targetKey] = (scaled[targetKey] ?: BigDecimal.ZERO).add(diff).max(BigDecimal.ZERO)
            }
            scaled
        }

        return rawSuggestions.map { (vaultId, suggested) ->
            val names = vaultNames[vaultId]
            VaultAllocationPreviewItem(
                vaultId = vaultId,
                vaultName = names?.first ?: "Caixinha",
                accountName = names?.second,
                suggestedAmount = suggested,
                amount = finalAmounts[vaultId] ?: BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                capApplied = capApplied,
                selected = true,
                days = daysByVault[vaultId].orEmpty()
            )
        }
    }
}
