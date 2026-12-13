package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.BillingCycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ReserveAllocationCalculatorTest {

    private fun cycle(
        id: String,
        platformId: String,
        start: LocalDate,
        end: LocalDate
    ) = BillingCycle(
        id = id,
        userId = "u1",
        platformId = platformId,
        periodStart = start,
        periodEnd = end,
        expectedPaymentDate = end.plusDays(3),
        status = "a_vencer",
        includeEndDate = true
    )

    @Test
    fun `dia 10 com 150 em A e 50 em B e reserva 8 produz 6,00 em A e 2,00 em B`() {
        val day10 = LocalDate.of(2026, 6, 10)
        val reserves = mapOf(day10 to mapOf<String?, BigDecimal>("v1" to BigDecimal("8.000000")))
        val allNet = mapOf(day10 to BigDecimal("200.00"))
        val vaultNames = mapOf("v1" to ("Fixos" to "Nubank"))

        val previewA = ReserveAllocationCalculator.preview(
            cycle = cycle("cA", "platA", day10, day10),
            platformNetByDay = mapOf(day10 to BigDecimal("150.00")),
            allPlatformsNetByDay = allNet,
            reserveByDayAndVault = reserves,
            coveredDays = emptySet(),
            startedOn = LocalDate.of(2026, 6, 1),
            today = LocalDate.of(2026, 6, 15),
            netCap = BigDecimal("150.00"),
            vaultNames = vaultNames
        )
        assertEquals(1, previewA.size)
        assertEquals(BigDecimal("6.00"), previewA[0].amount)
        assertFalse(previewA[0].capApplied)

        val previewB = ReserveAllocationCalculator.preview(
            cycle = cycle("cB", "platB", day10, day10),
            platformNetByDay = mapOf(day10 to BigDecimal("50.00")),
            allPlatformsNetByDay = allNet,
            reserveByDayAndVault = reserves,
            coveredDays = setOf(day10 to "platA"),
            startedOn = LocalDate.of(2026, 6, 1),
            today = LocalDate.of(2026, 6, 15),
            netCap = BigDecimal("50.00"),
            vaultNames = vaultNames
        )
        assertEquals(1, previewB.size)
        assertEquals(BigDecimal("2.00"), previewB[0].amount)
    }

    @Test
    fun `dia sem ganho entra na primeira baixa e nao se repete na segunda`() {
        val day10 = LocalDate.of(2026, 6, 10)
        val reserves = mapOf(day10 to mapOf<String?, BigDecimal>("v1" to BigDecimal("10.000000")))
        val vaultNames = mapOf("v1" to ("Fixos" to "Nubank"))

        val first = ReserveAllocationCalculator.preview(
            cycle = cycle("cA", "platA", day10, day10),
            platformNetByDay = emptyMap(),
            allPlatformsNetByDay = emptyMap(),
            reserveByDayAndVault = reserves,
            coveredDays = emptySet(),
            startedOn = LocalDate.of(2026, 6, 1),
            today = LocalDate.of(2026, 6, 15),
            netCap = BigDecimal("100.00"),
            vaultNames = vaultNames
        )
        assertEquals(BigDecimal("10.00"), first[0].amount)
        assertEquals(null, first[0].days[0].platformId)

        val second = ReserveAllocationCalculator.preview(
            cycle = cycle("cB", "platB", day10, day10),
            platformNetByDay = emptyMap(),
            allPlatformsNetByDay = emptyMap(),
            reserveByDayAndVault = reserves,
            coveredDays = setOf(day10 to null),
            startedOn = LocalDate.of(2026, 6, 1),
            today = LocalDate.of(2026, 6, 15),
            netCap = BigDecimal("100.00"),
            vaultNames = vaultNames
        )
        assertTrue(second.isEmpty())
    }

    @Test
    fun `teto no liquido reduz proporcionalmente entre caixinhas e ignora dias antes do inicio e futuros`() {
        val d1 = LocalDate.of(2026, 6, 5) // antes do startedOn (10)
        val d2 = LocalDate.of(2026, 6, 12) // válido
        val d3 = LocalDate.of(2026, 6, 20) // futuro (today = 15)
        val reserves = mapOf(
            d1 to mapOf<String?, BigDecimal>("v1" to BigDecimal("50.000000")),
            d2 to mapOf<String?, BigDecimal>("v1" to BigDecimal("20.000000"), "v2" to BigDecimal("10.000000")),
            d3 to mapOf<String?, BigDecimal>("v1" to BigDecimal("50.000000"))
        )
        val netByDay = mapOf(
            d1 to BigDecimal("100.00"),
            d2 to BigDecimal("100.00"),
            d3 to BigDecimal("100.00")
        )
        val vaultNames = mapOf(
            "v1" to ("Fixos" to "Nubank"),
            "v2" to ("Seguro" to "Nubank")
        )

        val preview = ReserveAllocationCalculator.preview(
            cycle = cycle("c1", "platA", d1, d3),
            platformNetByDay = netByDay,
            allPlatformsNetByDay = netByDay,
            reserveByDayAndVault = reserves,
            coveredDays = emptySet(),
            startedOn = LocalDate.of(2026, 6, 10),
            today = LocalDate.of(2026, 6, 15),
            netCap = BigDecimal("20.00"),
            vaultNames = vaultNames
        )
        assertEquals(2, preview.size)
        assertTrue(preview.all { it.capApplied })
        val total = preview.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
        assertEquals(BigDecimal("20.00"), total)
        // Proporcional: 20/30 * 20 = 13.33, 10/30 * 20 = 6.67
        val v1 = preview.first { it.vaultId == "v1" }
        val v2 = preview.first { it.vaultId == "v2" }
        assertEquals(BigDecimal("20.00"), v1.suggestedAmount)
        assertEquals(BigDecimal("10.00"), v2.suggestedAmount)
        assertEquals(BigDecimal("13.33"), v1.amount)
        assertEquals(BigDecimal("6.67"), v2.amount)
    }
}
