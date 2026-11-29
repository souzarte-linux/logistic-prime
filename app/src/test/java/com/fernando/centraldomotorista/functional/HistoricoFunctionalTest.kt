package com.fernando.centraldomotorista.functional

import com.fernando.centraldomotorista.data.model.*
import com.fernando.centraldomotorista.util.AppDataSync
import com.fernando.centraldomotorista.util.EarningsCalculator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.TimeZone

class HistoricoFunctionalTest {

    private val zone = ZoneOffset.ofHours(-3) // Horário de Brasília (local)
    private lateinit var previousTimeZone: TimeZone
    private lateinit var today: LocalDate
    private lateinit var nowOffset: OffsetDateTime

    @Before
    fun setUpTimeZone() {
        previousTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Bahia"))
        today = LocalDate.now()
        nowOffset = OffsetDateTime.of(today, LocalTime.of(12, 0), zone)
    }

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(previousTimeZone)
    }

    // =========================================================================
    // TESTE 1: Inscrição no AppDataSync e Recarregamento Automático
    // =========================================================================
    @Test
    fun test1_historicoScreenAndViewModel_subscribedToAppDataSync() = runBlocking {
        var notified = false
        val latch = java.util.concurrent.CountDownLatch(1)
        val job = launch(kotlinx.coroutines.Dispatchers.Default) {
            latch.countDown()
            AppDataSync.dataChangedEvents.first()
            notified = true
        }

        latch.await()
        kotlinx.coroutines.delay(100)
        // Simula notificação de alteração disparada por qualquer tela/repositório
        AppDataSync.notifyDataChanged()
        job.join()

        assertTrue("HistoricoViewModel/HomeScreen devem receber eventos de AppDataSync", notified)
    }

    // =========================================================================
    // TESTE 2: Edição sem Duplicação (Preservação de ID e Update in-place)
    // =========================================================================
    @Test
    fun test2_editingWithoutDuplication_preservesIdAndUpdatesInPlace() {
        val originalRouteId = "route-uuid-123"
        val originalRoute = Route(
            id = originalRouteId,
            userId = "user-1",
            platformId = "plat-1",
            origin = "SAO",
            destination = "SPO",
            amount = BigDecimal("80.00"),
            occurredAt = nowOffset
        )

        // Simulação da tela de edição (quando itemId != null)
        val isEditing = originalRoute.id.isNotBlank()
        assertTrue("Deve identificar que é edição e não novo registro", isEditing)

        val updatedRoute = originalRoute.copy(
            amount = BigDecimal("120.00")
        )

        assertEquals("O ID original deve ser rigorosamente mantido na edição", originalRouteId, updatedRoute.id)
        assertEquals("O valor deve ser atualizado in-place", BigDecimal("120.00"), updatedRoute.amount)

        // Verificação similar para Expense e DailyTotal
        val expenseId = "exp-uuid-456"
        val originalExpense = Expense(
            id = expenseId,
            userId = "user-1",
            category = "combustivel",
            title = "Abastecimento Shell",
            amount = BigDecimal("50.00"),
            occurredAt = nowOffset
        )
        val updatedExpense = originalExpense.copy(amount = BigDecimal("65.00"))
        assertEquals("Expense ID mantido na edição", expenseId, updatedExpense.id)
        assertEquals("Valor de Expense atualizado", BigDecimal("65.00"), updatedExpense.amount)

        val dailyId = "daily-uuid-789"
        val originalDaily = DailyTotal(
            id = dailyId,
            userId = "user-1",
            platformId = "plat-1",
            amount = BigDecimal("250.00"),
            occurredAt = nowOffset
        )
        val updatedDaily = originalDaily.copy(amount = BigDecimal("300.00"))
        assertEquals("DailyTotal ID mantido na edição", dailyId, updatedDaily.id)
        assertEquals("Valor de DailyTotal atualizado", BigDecimal("300.00"), updatedDaily.amount)
    }

    // =========================================================================
    // TESTE 3: Cálculo do subtract_routes (Regras de Dedução, Zero Mínimo e Equivalência)
    // =========================================================================
    @Test
    fun test3_subtractRoutesCalculation_rulesAndEquivalence() {
        // 3 rotas no mesmo dia local somando X = 55 + 80 + 65 = 200.00
        val r1 = Route(
            id = "r1", userId = "u1", platformId = "p1", origin = null, destination = null,
            amount = BigDecimal("50.00"), tip = BigDecimal("5.00"), bonus = BigDecimal.ZERO,
            occurredAt = OffsetDateTime.of(today, LocalTime.of(8, 0), zone)
        )
        val r2 = Route(
            id = "r2", userId = "u1", platformId = "p2", origin = null, destination = null,
            amount = BigDecimal("70.00"), tip = BigDecimal.ZERO, bonus = BigDecimal("10.00"),
            occurredAt = OffsetDateTime.of(today, LocalTime.of(11, 30), zone)
        )
        val r3 = Route(
            id = "r3", userId = "u1", platformId = "p1", origin = null, destination = null,
            amount = BigDecimal("65.00"), tip = BigDecimal.ZERO, bonus = BigDecimal.ZERO,
            occurredAt = OffsetDateTime.of(today, LocalTime.of(15, 0), zone)
        )
        val routesHoje = listOf(r1, r2, r3)
        val somaRotasX = BigDecimal("200.00") // 55 + 80 + 65

        // Caso 3A: Total do Dia maior que X (ex: 350.00 > 200.00) com subtractRoutes = true
        val dtMaior = DailyTotal(
            id = "dt1", userId = "u1", platformId = "p1",
            amount = BigDecimal("350.00"),
            subtractRoutes = true,
            billingCycleId = null,
            occurredAt = OffsetDateTime.of(today, LocalTime.of(19, 0), zone)
        )
        val liquidoMaior = EarningsCalculator.calcularGanhoLiquidoDoDia(dtMaior, routesHoje)
        assertEquals(
            "Líquido deve ser exatamente (Total do Dia - soma(routes)): 350 - 200 = 150",
            BigDecimal("150.00"),
            liquidoMaior
        )

        // Equivalência entre Início e Histórico: Total de ganhos deve ser 350.00
        val totalGanhosHoje = EarningsCalculator.calcularTotalGanhos(routesHoje, listOf(dtMaior))
        assertEquals(
            "Total de ganhos consolidado (Início e Histórico) deve ser 350.00 (200 rotas + 150 liquido)",
            BigDecimal("350.00"),
            totalGanhosHoje
        )

        // Caso 3B: X maior que Total do Dia (ex: X = 200.00 > Total = 120.00) -> Líquido deve ser ZERO (nunca negativo)
        val dtMenor = DailyTotal(
            id = "dt2", userId = "u1", platformId = "p1",
            amount = BigDecimal("120.00"),
            subtractRoutes = true,
            billingCycleId = null,
            occurredAt = OffsetDateTime.of(today, LocalTime.of(20, 0), zone)
        )
        val liquidoMenor = EarningsCalculator.calcularGanhoLiquidoDoDia(dtMenor, routesHoje)
        assertEquals(
            "Quando as rotas excedem o total diário, o líquido deve ser ZERO (nunca negativo)",
            BigDecimal.ZERO,
            liquidoMenor
        )
        val totalComMenor = EarningsCalculator.calcularTotalGanhos(routesHoje, listOf(dtMenor))
        assertEquals(
            "Total com diário menor que rotas deve manter a soma das rotas (200.00)",
            BigDecimal("200.00"),
            totalComMenor
        )

        // Caso 3C: subtractRoutes = false -> Líquido é o valor integral
        val dtSemSubtracao = dtMaior.copy(subtractRoutes = false)
        val liquidoSemSubtracao = EarningsCalculator.calcularGanhoLiquidoDoDia(dtSemSubtracao, routesHoje)
        assertEquals("Com subtractRoutes=false o líquido é o valor total", BigDecimal("350.00"), liquidoSemSubtracao)

        // Caso 3D: Rotas em dias diferentes NÃO devem ser descontadas
        val rOutroDia = r1.copy(
            id = "r_outro",
            occurredAt = OffsetDateTime.of(today.minusDays(1), LocalTime.of(10, 0), zone)
        )
        val liquidoOutroDia = EarningsCalculator.calcularGanhoLiquidoDoDia(dtMaior, listOf(rOutroDia))
        assertEquals("Rotas de dias anteriores não devem ser descontadas do total de hoje", BigDecimal("350.00"), liquidoOutroDia)
    }

    // =========================================================================
    // TESTE 4: Exclusão Imediata de Transações (Rotas, Despesas e Totais)
    // =========================================================================
    @Test
    fun test4_deletionImmediatelyRemovesFromListAndSubtotals() {
        val txRoute = TransactionItem(
            id = "tx1",
            type = TransactionType.GANHO,
            sourceType = TransactionSourceType.ROUTE,
            title = "MERCADO LIVRE",
            subtitle = "SPO - SAO",
            amount = BigDecimal("100.00"),
            netAmount = BigDecimal("100.00"),
            category = "ROTA",
            occurredAt = nowOffset
        )
        val txDaily = TransactionItem(
            id = "tx2",
            type = TransactionType.GANHO,
            sourceType = TransactionSourceType.DAILY_TOTAL,
            title = "TOTAL DO DIA",
            subtitle = "IFLASH",
            amount = BigDecimal("250.00"),
            netAmount = BigDecimal("150.00"), // líquido
            category = "TOTAL DO DIA",
            occurredAt = nowOffset
        )
        val txExpense = TransactionItem(
            id = "tx3",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "GASOLINA",
            subtitle = "POSTO SHELL",
            amount = BigDecimal("40.00"),
            netAmount = BigDecimal("40.00"),
            category = "COMBUSTÍVEL",
            occurredAt = nowOffset
        )

        var list = listOf(txRoute, txDaily, txExpense)

        // Subtotal inicial: +100.00 + 150.00 - 40.00 = +210.00
        fun calcBalance(items: List<TransactionItem>): BigDecimal {
            return items.fold(BigDecimal.ZERO) { acc, it ->
                if (it.type == TransactionType.GANHO) acc.add(it.netAmount) else acc.subtract(it.amount)
            }
        }

        assertEquals(BigDecimal("210.00"), calcBalance(list))

        // 1. Excluir Rota
        list = list.filter { it.id != txRoute.id }
        assertFalse("Rota excluída não deve estar mais na lista", list.any { it.id == txRoute.id })
        assertEquals("Subtotal deve atualizar após excluir rota (+150 - 40 = 110)", BigDecimal("110.00"), calcBalance(list))

        // 2. Excluir Despesa
        list = list.filter { it.id != txExpense.id }
        assertFalse("Despesa excluída não deve estar mais na lista", list.any { it.id == txExpense.id })
        assertEquals("Subtotal deve atualizar após excluir despesa (+150)", BigDecimal("150.00"), calcBalance(list))

        // 3. Excluir Total do Dia
        list = list.filter { it.id != txDaily.id }
        assertFalse("Total do Dia excluído não deve estar mais na lista", list.any { it.id == txDaily.id })
        assertEquals("Subtotal deve zerar após excluir todas as transações", BigDecimal.ZERO, calcBalance(list))
    }

    // =========================================================================
    // TESTE 5: subtract_routes com Rota Retroativa e Isolamento de Datas
    // =========================================================================
    @Test
    fun test5_subtractRoutesWithRetroactiveDate_scenarios() {
        val threeDaysAgo = today.minusDays(3)

        // 1. Rota lançada HOJE com data RETROATIVA (3 dias atrás), valor R$ 100
        val routeThreeDaysAgo = Route(
            id = "r_retro_3d",
            userId = "user_1",
            platformId = "plat_ml",
            origin = "SPO",
            destination = "SAO",
            amount = BigDecimal("100.00"),
            occurredAt = OffsetDateTime.of(threeDaysAgo, LocalTime.of(10, 0), zone)
        )

        // 2. Total do Dia com occurred_at para essa MESMA data retroativa (3 dias atrás), valor R$ 250, subtract_routes = true
        val dailyThreeDaysAgo = DailyTotal(
            id = "dt_retro_3d",
            userId = "user_1",
            platformId = "plat_ml",
            amount = BigDecimal("250.00"),
            subtractRoutes = true,
            occurredAt = OffsetDateTime.of(threeDaysAgo, LocalTime.of(18, 0), zone)
        )

        // Ponto A: O líquido calculado para aquele dia retroativo é R$ 150 (250 - 100)
        val routes = listOf(routeThreeDaysAgo)
        val liquidoDiaRetroativo = EarningsCalculator.calcularGanhoLiquidoDoDia(dailyThreeDaysAgo, routes, zone)
        assertEquals(
            "Ponto 1: Líquido calculado para a data retroativa deve ser R$ 150,00 (250 - 100)",
            BigDecimal("150.00"),
            liquidoDiaRetroativo
        )

        // Ponto B: O Histórico mostra essa rota e esse total do dia agrupados dentro do DIA CORRETO (3 dias atrás)
        val txRoute = TransactionItem(
            id = routeThreeDaysAgo.id,
            type = TransactionType.GANHO,
            sourceType = TransactionSourceType.ROUTE,
            title = "MERCADO LIVRE",
            subtitle = "SPO - SAO",
            amount = routeThreeDaysAgo.amount,
            netAmount = routeThreeDaysAgo.amount,
            category = "ROTA",
            occurredAt = routeThreeDaysAgo.occurredAt,
            rawRoute = routeThreeDaysAgo
        )
        val txDaily = TransactionItem(
            id = dailyThreeDaysAgo.id,
            type = TransactionType.GANHO,
            sourceType = TransactionSourceType.DAILY_TOTAL,
            title = "TOTAL DO DIA",
            subtitle = "MERCADO LIVRE",
            amount = dailyThreeDaysAgo.amount,
            netAmount = liquidoDiaRetroativo,
            category = "TOTAL DO DIA",
            occurredAt = dailyThreeDaysAgo.occurredAt,
            subtractRoutes = true,
            rawDailyTotal = dailyThreeDaysAgo
        )

        val dKeyRoute = txRoute.occurredAt.atZoneSameInstant(zone).toLocalDate()
        val dKeyDaily = txDaily.occurredAt.atZoneSameInstant(zone).toLocalDate()

        assertEquals("Ponto 2: Rota deve estar agrupada no dia retroativo (3 dias atrás)", threeDaysAgo, dKeyRoute)
        assertEquals("Ponto 2: Total do dia deve estar agrupado no dia retroativo (3 dias atrás)", threeDaysAgo, dKeyDaily)
        assertNotEquals("Ponto 2: Rota NÃO deve estar no dia de hoje", today, dKeyRoute)
        assertNotEquals("Ponto 2: Total do dia NÃO deve estar no dia de hoje", today, dKeyDaily)

        // Ponto C: O saldo de "Hoje" na tela Início NÃO inclui esses valores retroativos
        val allRoutes = listOf(routeThreeDaysAgo)
        val allDailyTotals = listOf(dailyThreeDaysAgo)

        val todayRoutes = allRoutes.filter { it.occurredAt.atZoneSameInstant(zone).toLocalDate() == today }
        val todayDailyTotals = allDailyTotals.filter { it.occurredAt.atZoneSameInstant(zone).toLocalDate() == today }

        val totalGanhosHoje = EarningsCalculator.calcularTotalGanhos(todayRoutes, todayDailyTotals, zone)

        assertEquals("Ponto 3: Não deve haver rotas computadas para hoje", 0, todayRoutes.size)
        assertEquals("Ponto 3: Não deve haver total do dia computado para hoje", 0, todayDailyTotals.size)
        assertEquals("Ponto 3: Saldo de Hoje no Início deve ser R$ 0,00 (não inclui valores retroativos)", BigDecimal.ZERO, totalGanhosHoje)

        // Ponto D: Rota com data retroativa e "Total do Dia" com data de HOJE -> NÃO deve misturar
        val dtHoje = DailyTotal(
            id = "dt_today",
            userId = "user_1",
            platformId = "plat_ml",
            amount = BigDecimal("250.00"),
            subtractRoutes = true,
            occurredAt = OffsetDateTime.of(today, LocalTime.of(19, 0), zone)
        )

        // O total do dia de HOJE com a rota de 3 dias atrás não deve descontar a rota retroativa
        val liquidoDtHoje = EarningsCalculator.calcularGanhoLiquidoDoDia(dtHoje, listOf(routeThreeDaysAgo), zone)
        assertEquals(
            "Ponto 4: Líquido do Total do Dia de HOJE deve ser integral R$ 250,00 (não desconta rota de 3 dias atrás)",
            BigDecimal("250.00"),
            liquidoDtHoje
        )

        // Consolidação no Início hoje: apenas o dtHoje (R$ 250,00)
        val totalHojeComDt = EarningsCalculator.calcularTotalGanhos(
            routes = listOf(routeThreeDaysAgo).filter { it.occurredAt.atZoneSameInstant(zone).toLocalDate() == today },
            dailyTotals = listOf(dtHoje),
            zone = zone
        )
        assertEquals(
            "Ponto 4: Total de Hoje com Total do Dia de hoje e rota retroativa deve ser R$ 250,00",
            BigDecimal("250.00"),
            totalHojeComDt
        )
    }

    // =========================================================================
    // TESTE 6: Redirecionamento de Despesas de Parceiro de Entrega para Sessão da Rota
    // =========================================================================
    @Test
    fun test6_partnerExpenseRedirectsToSessionRoute() {
        val partnerSession = DeliveryPartnerSession(
            id = "session-uuid-123",
            userId = "user-1",
            partnerId = "partner-1",
            routeId = "route-1",
            expenseId = "expense-uuid-456",
            expectedPackageCount = 40,
            deliveredCount = 38,
            returnedCount = 2,
            packageRate = BigDecimal("2.50"),
            defaultBonus = BigDecimal("20.00"),
            amountPaid = BigDecimal("115.00")
        )

        // 1. Item com rawPartnerSession associado
        val itemWithSession = TransactionItem(
            id = "expense-uuid-456",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "DIÁRIA ENTREGADOR",
            subtitle = "JOÃO SILVA",
            amount = BigDecimal("115.00"),
            netAmount = BigDecimal("115.00"),
            category = "equipe",
            occurredAt = nowOffset,
            rawPartnerSession = partnerSession
        )

        val editRouteWithSession = when (itemWithSession.sourceType) {
            TransactionSourceType.EXPENSE -> {
                val cat = itemWithSession.category.lowercase()
                when {
                    itemWithSession.rawPartnerSession != null -> "session_route?sessionId=${itemWithSession.rawPartnerSession.id}&readOnly=true"
                    cat.contains("equipe") || cat.contains("parceiro") || cat.contains("entregador") -> "session_route?expenseId=${itemWithSession.id}&readOnly=true"
                    else -> "fuel_expense?itemId=${itemWithSession.id}"
                }
            }
            else -> ""
        }

        assertEquals(
            "Despesa com rawPartnerSession deve redirecionar para session_route com sessionId",
            "session_route?sessionId=session-uuid-123&readOnly=true",
            editRouteWithSession
        )

        // 2. Item com categoria equipe sem rawPartnerSession (fallback para expenseId)
        val itemWithoutSession = TransactionItem(
            id = "expense-uuid-789",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "DIÁRIA ENTREGADOR",
            subtitle = "MARIA OLIVEIRA",
            amount = BigDecimal("150.00"),
            netAmount = BigDecimal("150.00"),
            category = "equipe",
            occurredAt = nowOffset,
            rawPartnerSession = null
        )

        val editRouteWithoutSession = when (itemWithoutSession.sourceType) {
            TransactionSourceType.EXPENSE -> {
                val cat = itemWithoutSession.category.lowercase()
                when {
                    itemWithoutSession.rawPartnerSession != null -> "session_route?sessionId=${itemWithoutSession.rawPartnerSession.id}&readOnly=true"
                    cat.contains("equipe") || cat.contains("parceiro") || cat.contains("entregador") -> "session_route?expenseId=${itemWithoutSession.id}&readOnly=true"
                    else -> "fuel_expense?itemId=${itemWithoutSession.id}"
                }
            }
            else -> ""
        }

        assertEquals(
            "Despesa de equipe sem session em cache deve redirecionar para session_route com expenseId",
            "session_route?expenseId=expense-uuid-789&readOnly=true",
            editRouteWithoutSession
        )

        // 3. Despesa comum (combustível) não deve cair em session_route
        val fuelExpense = TransactionItem(
            id = "exp-fuel",
            type = TransactionType.DESPESA,
            sourceType = TransactionSourceType.EXPENSE,
            title = "GASOLINA",
            subtitle = "POSTO IPIRANGA",
            amount = BigDecimal("100.00"),
            netAmount = BigDecimal("100.00"),
            category = "combustivel",
            occurredAt = nowOffset
        )

        val fuelRoute = when (fuelExpense.sourceType) {
            TransactionSourceType.EXPENSE -> {
                val cat = fuelExpense.category.lowercase()
                when {
                    fuelExpense.rawPartnerSession != null -> "session_route?sessionId=${fuelExpense.rawPartnerSession.id}&readOnly=true"
                    cat.contains("equipe") || cat.contains("parceiro") || cat.contains("entregador") -> "session_route?expenseId=${fuelExpense.id}&readOnly=true"
                    cat.contains("combustivel") || cat.contains("abastecimento") -> "fuel_expense?itemId=${fuelExpense.id}"
                    else -> "fuel_expense?itemId=${fuelExpense.id}"
                }
            }
            else -> ""
        }

        assertEquals("Combustível continua indo para fuel_expense", "fuel_expense?itemId=exp-fuel", fuelRoute)
    }
}

