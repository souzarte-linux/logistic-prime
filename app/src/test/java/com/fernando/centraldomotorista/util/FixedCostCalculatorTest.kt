package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate

class FixedCostCalculatorTest {

    private val now = Instant.parse("2026-01-01T00:00:00Z")

    private fun cost(
        periodicity: FixedCostPeriodicity,
        startDate: LocalDate? = LocalDate.of(2026, 1, 1),
        endDate: LocalDate? = null,
        dueDay: Int? = null,
        dueMonth: Int? = null,
        active: Boolean = true,
        deletedAt: Instant? = null
    ) = FixedCost(
        id = "c1",
        userId = "u1",
        name = "Teste",
        category = FixedCostCategory.COMUNICACAO,
        periodicity = periodicity,
        dueDay = dueDay,
        dueMonth = dueMonth,
        startDate = startDate,
        endDate = endDate,
        active = active,
        createdAt = now,
        updatedAt = now,
        deletedAt = deletedAt
    )

    private fun version(
        amount: String,
        effectiveFrom: LocalDate = LocalDate.of(2026, 1, 1),
        id: String = "v1"
    ) = FixedCostVersion(
        id = id,
        userId = "u1",
        fixedCostId = "c1",
        amount = BigDecimal(amount),
        effectiveFrom = effectiveFrom,
        createdAt = now,
        updatedAt = now
    )

    @Test
    fun `mensal 120 em junho 2026 resulta 4,000000 e em julho 2026 resulta 3,870968`() {
        val c = cost(FixedCostPeriodicity.MENSAL)
        val v = listOf(version("120.00"))
        assertEquals(
            BigDecimal("4.000000"),
            FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 6, 15))
        )
        assertEquals(
            BigDecimal("3.870968"),
            FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 7, 15))
        )
    }

    @Test
    fun `mensal 120 em fevereiro 2027 (28 dias) e fevereiro 2028 (29 dias) soma exata 120,00`() {
        val c = cost(FixedCostPeriodicity.MENSAL)
        val v = listOf(version("120.00"))

        val sum2027 = (1..28).fold(BigDecimal.ZERO) { acc, day ->
            acc.add(FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2027, 2, day)))
        }.setScale(2, RoundingMode.HALF_UP)
        assertEquals(BigDecimal("120.00"), sum2027)

        val sum2028 = (1..29).fold(BigDecimal.ZERO) { acc, day ->
            acc.add(FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2028, 2, day)))
        }.setScale(2, RoundingMode.HALF_UP)
        assertEquals(BigDecimal("120.00"), sum2028)
    }

    @Test
    fun `anual 600 em 2026 resulta 1,643836 e anual 366 em 2028 resulta 1,000000`() {
        val c2026 = cost(FixedCostPeriodicity.ANUAL, startDate = LocalDate.of(2026, 1, 1))
        val v2026 = listOf(version("600.00", LocalDate.of(2026, 1, 1)))
        assertEquals(
            BigDecimal("1.643836"),
            FixedCostCalculator.dailyQuota(c2026, v2026, LocalDate.of(2026, 6, 15))
        )

        val c2028 = cost(FixedCostPeriodicity.ANUAL, startDate = LocalDate.of(2028, 1, 1))
        val v2028 = listOf(version("366.00", LocalDate.of(2028, 1, 1)))
        assertEquals(
            BigDecimal("1.000000"),
            FixedCostCalculator.dailyQuota(c2028, v2028, LocalDate.of(2028, 6, 15))
        )
    }

    @Test
    fun `semanal 70 resulta 10,000000 por dia`() {
        val c = cost(FixedCostPeriodicity.SEMANAL, startDate = LocalDate.of(2026, 6, 1))
        val v = listOf(version("70.00", LocalDate.of(2026, 6, 1)))
        assertEquals(
            BigDecimal("10.000000"),
            FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 6, 15))
        )
    }

    @Test
    fun `bimestral 240 em jan-fev 2026 (59 dias) resulta 4,067797`() {
        val c = cost(FixedCostPeriodicity.BIMESTRAL, startDate = LocalDate.of(2026, 1, 1))
        val v = listOf(version("240.00", LocalDate.of(2026, 1, 1)))
        assertEquals(
            BigDecimal("4.067797"),
            FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 2, 10))
        )
    }

    @Test
    fun `dia fora da vigencia, inativo, excluido ou sem versao retorna zero`() {
        val v = listOf(version("120.00", LocalDate.of(2026, 2, 1)))
        val c = cost(
            FixedCostPeriodicity.MENSAL,
            startDate = LocalDate.of(2026, 2, 1),
            endDate = LocalDate.of(2026, 3, 31)
        )
        assertEquals(FixedCostCalculator.ZERO_6, FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 1, 31)))
        assertEquals(FixedCostCalculator.ZERO_6, FixedCostCalculator.dailyQuota(c, v, LocalDate.of(2026, 4, 1)))
        assertEquals(
            FixedCostCalculator.ZERO_6,
            FixedCostCalculator.dailyQuota(c.copy(active = false), v, LocalDate.of(2026, 2, 15))
        )
        assertEquals(
            FixedCostCalculator.ZERO_6,
            FixedCostCalculator.dailyQuota(c.copy(deletedAt = now), v, LocalDate.of(2026, 2, 15))
        )
        assertEquals(
            FixedCostCalculator.ZERO_6,
            FixedCostCalculator.dailyQuota(c, emptyList(), LocalDate.of(2026, 2, 15))
        )
    }

    @Test
    fun `duas versoes preservam dias passados e aplicam novo valor a partir da vigencia`() {
        val c = cost(FixedCostPeriodicity.MENSAL, startDate = LocalDate.of(2026, 1, 1))
        val versions = listOf(
            version("120.00", LocalDate.of(2026, 1, 1), id = "v1"),
            version("150.00", LocalDate.of(2026, 6, 15), id = "v2")
        )
        assertEquals(
            BigDecimal("4.000000"),
            FixedCostCalculator.dailyQuota(c, versions, LocalDate.of(2026, 6, 14))
        )
        assertEquals(
            BigDecimal("5.000000"),
            FixedCostCalculator.dailyQuota(c, versions, LocalDate.of(2026, 6, 15))
        )
    }

    @Test
    fun `nextDueDate respeita mes curto, virada anual e end_date passada`() {
        val mensalDia31 = cost(
            FixedCostPeriodicity.MENSAL,
            startDate = LocalDate.of(2026, 1, 1),
            dueDay = 31
        )
        assertEquals(
            LocalDate.of(2026, 2, 28),
            FixedCostCalculator.nextDueDate(mensalDia31, LocalDate.of(2026, 2, 1))
        )

        val anual = cost(
            FixedCostPeriodicity.ANUAL,
            startDate = LocalDate.of(2026, 1, 1),
            dueDay = 10,
            dueMonth = 12
        )
        assertEquals(
            LocalDate.of(2027, 12, 10),
            FixedCostCalculator.nextDueDate(anual, LocalDate.of(2026, 12, 11))
        )

        val encerrado = cost(
            FixedCostPeriodicity.MENSAL,
            startDate = LocalDate.of(2026, 1, 1),
            endDate = LocalDate.of(2026, 5, 31),
            dueDay = 10
        )
        assertNull(FixedCostCalculator.nextDueDate(encerrado, LocalDate.of(2026, 6, 1)))
    }
}
