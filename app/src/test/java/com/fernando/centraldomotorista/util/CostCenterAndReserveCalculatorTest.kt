package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.DailyTotal
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.LedgerEntry
import com.fernando.centraldomotorista.data.model.LedgerEntryType
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.model.ReserveMode
import com.fernando.centraldomotorista.data.model.Route
import com.fernando.centraldomotorista.data.model.TransactionItem
import com.fernando.centraldomotorista.data.model.TransactionSourceType
import com.fernando.centraldomotorista.data.model.TransactionType
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshot
import com.fernando.centraldomotorista.data.repository.costcenter.ReserveProgressRepository
import com.fernando.centraldomotorista.ui.common.period.PeriodFilter
import com.fernando.centraldomotorista.ui.common.period.PeriodPreset
import com.fernando.centraldomotorista.ui.screens.historico.HistoricoViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

class CostCenterAndReserveCalculatorTest {

    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-06-15T12:00:00Z")
    private val targetDay = LocalDate.of(2026, 6, 15)
    private val targetOdt = OffsetDateTime.of(2026, 6, 15, 12, 0, 0, 0, ZoneOffset.UTC)

    private fun buildExampleSnapshot(): CostCenterSnapshot {
        val internet = FixedCost(
            id = "fc-internet",
            userId = "u1",
            name = "Internet",
            category = FixedCostCategory.COMUNICACAO,
            periodicity = FixedCostPeriodicity.MENSAL,
            startDate = LocalDate.of(2026, 1, 1),
            vaultId = "v-fixos",
            createdAt = now,
            updatedAt = now
        )
        val seguro = FixedCost(
            id = "fc-seguro",
            userId = "u1",
            name = "Seguro",
            category = FixedCostCategory.VEICULO_PROTECAO,
            periodicity = FixedCostPeriodicity.ANUAL,
            startDate = LocalDate.of(2026, 1, 1),
            vaultId = "v-seguro",
            createdAt = now,
            updatedAt = now
        )
        val versions = mapOf(
            "fc-internet" to listOf(
                FixedCostVersion("v-int", "u1", "fc-internet", BigDecimal("120.00"), LocalDate.of(2026, 1, 1), now, now)
            ),
            "fc-seguro" to listOf(
                FixedCostVersion("v-seg", "u1", "fc-seguro", BigDecimal("600.00"), LocalDate.of(2026, 1, 1), now, now)
            )
        )
        val expOil = Expense(
            id = "exp-oil",
            userId = "u1",
            category = "manutencao",
            title = "Óleo",
            amount = BigDecimal("60.00"),
            occurredAt = targetOdt.minusDays(10)
        )
        val expTire = Expense(
            id = "exp-tire",
            userId = "u1",
            category = "manutencao",
            title = "Pneu",
            amount = BigDecimal("400.00"),
            occurredAt = targetOdt.minusDays(10)
        )
        val oilPart = PartMaintenance(
            id = "p-oil",
            userId = "u1",
            partName = "Óleo",
            lifeKm = BigDecimal("3000"),
            lastChangeKm = BigDecimal("10000"),
            lastChangeAt = targetOdt.minusDays(10),
            expenseId = "exp-oil"
        )
        val tirePart = PartMaintenance(
            id = "p-tire",
            userId = "u1",
            partName = "Pneu",
            lifeKm = BigDecimal("20000"),
            lastChangeKm = BigDecimal("10000"),
            lastChangeAt = targetOdt.minusDays(10),
            expenseId = "exp-tire"
        )
        val route = Route(
            id = "r1",
            userId = "u1",
            platformId = "plat-a",
            origin = null,
            destination = null,
            distanceKm = BigDecimal("100"),
            amount = BigDecimal("200.00"),
            occurredAt = targetOdt
        )
        val vaults = mapOf(
            "v-fixos" to Vault("v-fixos", "u1", "acc1", "Custos Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 0, now, now),
            "v-seguro" to Vault("v-seguro", "u1", "acc1", "Seguro", VaultPurpose.SEGURO, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 1, now, now),
            "v-manut" to Vault("v-manut", "u1", "acc1", "Manutenção", VaultPurpose.MANUTENCAO, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 2, now, now)
        )
        val settings = CostCenterSettings(
            userId = "u1",
            maintenanceVaultId = "v-manut",
            wearProvisionEnabled = true,
            fixedCostProvisionEnabled = true,
            reserveMode = ReserveMode.CALENDAR,
            costCenterStartedOn = LocalDate.of(2026, 6, 1),
            createdAt = now,
            updatedAt = now
        )
        return CostCenterSnapshot(
            fixedCosts = listOf(internet, seguro),
            versionsByCost = versions,
            settings = settings,
            parts = listOf(oilPart, tirePart),
            expensesById = mapOf("exp-oil" to expOil, "exp-tire" to expTire),
            routes = listOf(route),
            dailyTotals = emptyList(),
            vaultsById = vaults
        )
    }

    private fun exampleTransactions(): List<TransactionItem> = listOf(
        TransactionItem(
            id = "r1",
            type = TransactionType.GANHO,
            sourceType = TransactionSourceType.ROUTE,
            title = "Rota",
            subtitle = "Plat A",
            amount = BigDecimal("200.00"),
            netAmount = BigDecimal("200.00"),
            category = "ROTA",
            occurredAt = targetOdt
        ),
        TransactionItem(
            id = "e-fuel",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "Gasolina",
            subtitle = "Posto",
            amount = BigDecimal("30.00"),
            netAmount = BigDecimal("30.00"),
            category = "COMBUSTÍVEL",
            occurredAt = targetOdt,
            rawExpense = Expense("e-fuel", "u1", "combustivel", "Gasolina", amount = BigDecimal("30.00"), occurredAt = targetOdt)
        )
    )

    @Test
    fun `exemplo da secao 6 produz custos alocados 9,643836 (9,64) e lucro real 160,356164 (160,36)`() {
        val snapshot = buildExampleSnapshot()
        val items = exampleTransactions()

        val dayCost = CostCenterCalculator.economicCostForDay(
            date = targetDay,
            fixedCosts = snapshot.fixedCosts,
            versionsByCost = snapshot.versionsByCost,
            settings = snapshot.settings,
            parts = snapshot.parts,
            expensesById = snapshot.expensesById,
            routes = snapshot.routes,
            dailyTotals = snapshot.dailyTotals,
            zone = zone
        )
        val dayProfit = CostCenterCalculator.computeRealProfit(targetDay, items, dayCost, zone)

        assertEquals(BigDecimal("9.643836"), dayProfit.allocatedCosts)
        assertEquals(BigDecimal("9.64"), dayProfit.allocatedCosts.setScale(2, RoundingMode.HALF_UP))
        assertEquals(BigDecimal("160.356164"), dayProfit.realProfit)
        assertEquals(BigDecimal("160.36"), dayProfit.realProfit.setScale(2, RoundingMode.HALF_UP))
    }

    @Test
    fun `despesa manutencao nao altera lucro real mas altera saldo de caixa`() {
        val snapshot = buildExampleSnapshot()
        val maintItem = TransactionItem(
            id = "e-maint",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "Manutenção",
            subtitle = "Oficina",
            amount = BigDecimal("300.00"),
            netAmount = BigDecimal("300.00"),
            category = "MANUTENÇÃO",
            occurredAt = targetOdt,
            rawExpense = Expense("e-maint", "u1", "manutencao", "Manutenção", amount = BigDecimal("300.00"), occurredAt = targetOdt)
        )
        val items = exampleTransactions() + maintItem

        val vm = HistoricoViewModel(autoLoad = false, observeDataSync = false)
        val filter = PeriodFilter(PeriodPreset.DIA, targetDay, targetDay)
        val cashMetrics = vm.calculatePeriodMetrics(items, filter, BigDecimal("200"), targetDay, zone)
        val (realMetrics, _) = vm.calculateRealProfitAndReserves(items, snapshot, filter, targetDay, zone)

        // Saldo de caixa = 200 - 30 - 300 = -130.00
        assertEquals(BigDecimal("-130.00"), cashMetrics.saldoPeriodo)
        // Lucro real continua 160.36
        assertEquals(BigDecimal("160.36"), realMetrics.lucroRealPeriodo)
    }

    @Test
    fun `custo sem versao e custo analitico nao entram no lucro real nem na reserva`() {
        val snapshot = buildExampleSnapshot()
        val noVersion = FixedCost("fc-nov", "u1", "Sem valor", FixedCostCategory.OUTRO, periodicity = FixedCostPeriodicity.MENSAL, startDate = null, createdAt = now, updatedAt = now)
        val analytical = FixedCost("fc-dep", "u1", "Depreciação", FixedCostCategory.OUTRO, periodicity = FixedCostPeriodicity.MENSAL, startDate = LocalDate.of(2026, 1, 1), analytical = true, createdAt = now, updatedAt = now)
        val versions = snapshot.versionsByCost + ("fc-dep" to listOf(
            FixedCostVersion("v-dep", "u1", "fc-dep", BigDecimal("300.00"), LocalDate.of(2026, 1, 1), now, now)
        ))
        val updated = snapshot.copy(fixedCosts = snapshot.fixedCosts + noVersion + analytical, versionsByCost = versions)

        val dayCost = CostCenterCalculator.economicCostForDay(
            date = targetDay,
            fixedCosts = updated.fixedCosts,
            versionsByCost = updated.versionsByCost,
            settings = updated.settings,
            parts = updated.parts,
            expensesById = updated.expensesById,
            routes = updated.routes,
            dailyTotals = updated.dailyTotals,
            zone = zone
        )
        assertEquals(BigDecimal("5.643836"), dayCost.fixedCostsTotal)
        assertEquals(BigDecimal("10.000000"), dayCost.analyticalInfo)
    }

    @Test
    fun `dia sem km marca kmNaoInformado e teto da peca impede ultrapassar valor da despesa`() {
        val snapshot = buildExampleSnapshot()
        val noKmCost = CostCenterCalculator.wearProvisionForDay(
            date = targetDay.plusDays(1),
            parts = snapshot.parts,
            expensesById = snapshot.expensesById,
            routes = snapshot.routes,
            dailyTotals = emptyList(),
            zone = zone
        )
        assertEquals(CostCenterCalculator.ZERO_6, noKmCost.total)
        assertTrue(noKmCost.kmNaoInformado)

        // Peça com despesa de 60,00 / 3000 km: 4000 km acumulados antes de hoje -> vencida e provisão 0
        val hugeRouteBefore = Route(
            id = "r-huge",
            userId = "u1",
            platformId = "p",
            origin = null,
            destination = null,
            distanceKm = BigDecimal("4000"),
            occurredAt = targetOdt.minusDays(1)
        )
        val wearAfterCap = CostCenterCalculator.wearProvisionForDay(
            date = targetDay,
            parts = listOf(snapshot.parts.first()),
            expensesById = snapshot.expensesById,
            routes = listOf(hugeRouteBefore, snapshot.routes.first()),
            dailyTotals = emptyList(),
            zone = zone
        )
        assertEquals(CostCenterCalculator.ZERO_6, wearAfterCap.total)
        assertTrue("Óleo" in wearAfterCap.expiredParts)
    }

    @Test
    fun `periodo futuro nao e provisionado e flags desligadas zeram parcelas`() {
        val snapshot = buildExampleSnapshot()
        val vm = HistoricoViewModel(autoLoad = false, observeDataSync = false)
        val futureFilter = PeriodFilter(PeriodPreset.PERSONALIZADO, targetDay, targetDay.plusDays(10))
        val (metrics, dayReserves) = vm.calculateRealProfitAndReserves(exampleTransactions(), snapshot, futureFilter, targetDay, zone)
        assertEquals(BigDecimal("9.64"), metrics.reservaSugeridaPeriodo)
        assertFalse(dayReserves.containsKey(targetDay.plusDays(1)))

        val disabledSettings = snapshot.settings!!.copy(
            fixedCostProvisionEnabled = false,
            wearProvisionEnabled = false
        )
        val dayCost = CostCenterCalculator.economicCostForDay(
            date = targetDay,
            fixedCosts = snapshot.fixedCosts,
            versionsByCost = snapshot.versionsByCost,
            settings = disabledSettings,
            parts = snapshot.parts,
            expensesById = snapshot.expensesById,
            routes = snapshot.routes,
            dailyTotals = snapshot.dailyTotals,
            zone = zone
        )
        assertEquals(CostCenterCalculator.ZERO_6, dayCost.fixedCostsTotal)
        assertEquals(CostCenterCalculator.ZERO_6, dayCost.wearTotal)
    }

    @Test
    fun `modo WORKING_DAYS 600 em 25 dias resulta 24,00 por dia planejado, 0 em folga e Pending com zero dias`() {
        val cost = FixedCost(
            id = "fc1",
            userId = "u1",
            name = "Seguro",
            category = FixedCostCategory.VEICULO_PROTECAO,
            periodicity = FixedCostPeriodicity.MENSAL,
            startDate = LocalDate.of(2026, 6, 1),
            vaultId = "v1",
            createdAt = now,
            updatedAt = now
        )
        val versions = mapOf(
            "fc1" to listOf(
                FixedCostVersion("v1", "u1", "fc1", BigDecimal("600.00"), LocalDate.of(2026, 6, 1), now, now)
            )
        )
        // Junho 2026 tem 30 dias; removendo 5 folgas ficam 25 dias planejados
        val daysOff = listOf("2026-06-07", "2026-06-14", "2026-06-21", "2026-06-28", "2026-06-29")
        val settings = CostCenterSettings(
            userId = "u1",
            reserveMode = ReserveMode.WORKING_DAYS,
            plannedWeekdays = 127,
            daysOff = daysOff,
            wearProvisionEnabled = false,
            createdAt = now,
            updatedAt = now
        )
        val noWear = WearDayResult(CostCenterCalculator.ZERO_6, false, emptyList())

        val plannedResult = ReserveSuggestionCalculator.suggestForDay(
            date = LocalDate.of(2026, 6, 15),
            fixedCosts = listOf(cost),
            versionsByCost = versions,
            settings = settings,
            wearResult = noWear
        ) as ReserveSuggestionResult.Computed
        assertEquals(BigDecimal("24.000000"), plannedResult.total)

        val dayOffResult = ReserveSuggestionCalculator.suggestForDay(
            date = LocalDate.of(2026, 6, 14),
            fixedCosts = listOf(cost),
            versionsByCost = versions,
            settings = settings,
            wearResult = noWear
        ) as ReserveSuggestionResult.Computed
        assertEquals(CostCenterCalculator.ZERO_6, dayOffResult.total)

        val zeroDaysSettings = settings.copy(plannedWeekdays = 0)
        val pending = ReserveSuggestionCalculator.suggestForDay(
            date = LocalDate.of(2026, 6, 15),
            fixedCosts = listOf(cost),
            versionsByCost = versions,
            settings = zeroDaysSettings,
            wearResult = noWear
        )
        assertTrue(pending is ReserveSuggestionResult.Pending)
    }

    @Test
    fun `ReserveProgress calcula devida 120,00 menos aportes 50,00 igual falta 70,00`() {
        val vault = Vault("v-fixos", "u1", "acc1", "Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 0, now, now)
        val internet = FixedCost("fc1", "u1", "Internet", FixedCostCategory.COMUNICACAO, periodicity = FixedCostPeriodicity.MENSAL, startDate = LocalDate.of(2026, 6, 1), vaultId = "v-fixos", createdAt = now, updatedAt = now)
        val versions = mapOf("fc1" to listOf(FixedCostVersion("v1", "u1", "fc1", BigDecimal("120.00"), LocalDate.of(2026, 6, 1), now, now)))
        val settings = CostCenterSettings(
            userId = "u1",
            reserveMode = ReserveMode.CALENDAR,
            wearProvisionEnabled = false,
            costCenterStartedOn = LocalDate.of(2026, 6, 1),
            createdAt = now,
            updatedAt = now
        )
        val snapshot = CostCenterSnapshot(
            fixedCosts = listOf(internet),
            versionsByCost = versions,
            settings = settings,
            vaultsById = mapOf("v-fixos" to vault)
        )
        val ledger = listOf(
            LedgerEntry(
                id = "l1",
                userId = "u1",
                vaultId = "v-fixos",
                operationId = "op1",
                entryType = LedgerEntryType.APORTE,
                amount = BigDecimal("50.00"),
                occurredAt = Instant.parse("2026-06-10T10:00:00Z"),
                createdAt = now
            )
        )
        val progress = ReserveProgressRepository.computeProgressFromData(
            snapshot = snapshot,
            allLedgerEntries = ledger,
            today = LocalDate.of(2026, 6, 30),
            zone = zone
        )
        assertEquals(1, progress.size)
        assertEquals(BigDecimal("120.00"), progress[0].due)
        assertEquals(BigDecimal("50.00"), progress[0].deposited)
        assertEquals(BigDecimal("70.00"), progress[0].missing)
    }
}
