package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.CardInvoicePayment
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import com.fernando.centraldomotorista.data.model.SettlementKind
import com.fernando.centraldomotorista.data.model.SettlementStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class CardInvoiceCalculatorTest {

    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-11-15T12:00:00Z")

    private fun creditCard(closingDay: Int, dueDay: Int) = CreditCard(
        id = "card-1",
        userId = "u1",
        holderName = "Fernando",
        nickname = "Nubank",
        lastFour = "1234",
        dueDay = dueDay,
        closingDay = closingDay,
        cardType = "credito"
    )

    private fun debitCard() = CreditCard(
        id = "card-deb",
        userId = "u1",
        holderName = "Fernando",
        nickname = "Débito Inter",
        lastFour = "5678",
        dueDay = 1,
        closingDay = 1,
        cardType = "debito"
    )

    private fun expense(
        id: String,
        date: LocalDate,
        amount: String,
        cardId: String = "card-1",
        paymentMethod: String = "cartao",
        installmentTotal: Int? = null
    ) = Expense(
        id = id,
        userId = "u1",
        category = "combustivel",
        title = "Compra $id",
        amount = BigDecimal(amount),
        paymentMethod = paymentMethod,
        occurredAt = OffsetDateTime.of(date.year, date.monthValue, date.dayOfMonth, 10, 0, 0, 0, ZoneOffset.UTC),
        cardId = cardId,
        installmentTotal = installmentTotal
    )

    @Test
    fun `regras de fechamento e vencimento com compra antes e no dia do fechamento`() {
        val c1 = creditCard(closingDay = 3, dueDay = 10)
        assertEquals(YearMonth.of(2026, 11), CardInvoiceCalculator.invoiceMonthFor(LocalDate.of(2026, 11, 2), 3))
        assertEquals(LocalDate.of(2026, 11, 3), CardInvoiceCalculator.closingDate(YearMonth.of(2026, 11), 3))
        assertEquals(LocalDate.of(2026, 11, 10), CardInvoiceCalculator.dueDate(YearMonth.of(2026, 11), 3, 10))
        assertEquals(YearMonth.of(2026, 12), CardInvoiceCalculator.invoiceMonthFor(LocalDate.of(2026, 11, 3), 3))

        val c2 = creditCard(closingDay = 25, dueDay = 5)
        assertEquals(YearMonth.of(2026, 11), CardInvoiceCalculator.invoiceMonthFor(LocalDate.of(2026, 11, 10), 25))
        assertEquals(LocalDate.of(2026, 11, 25), CardInvoiceCalculator.closingDate(YearMonth.of(2026, 11), 25))
        assertEquals(LocalDate.of(2026, 12, 5), CardInvoiceCalculator.dueDate(YearMonth.of(2026, 11), 25, 5))
        assertEquals(YearMonth.of(2026, 12), CardInvoiceCalculator.invoiceMonthFor(LocalDate.of(2026, 11, 25), 25))
        assertEquals(LocalDate.of(2027, 1, 5), CardInvoiceCalculator.dueDate(YearMonth.of(2026, 12), 25, 5))

        // closingDay 31 em fevereiro de 2027 -> dia 28 sem exceção
        assertEquals(LocalDate.of(2027, 2, 28), CardInvoiceCalculator.closingDate(YearMonth.of(2027, 2), 31))
        assertEquals(YearMonth.of(2027, 3), CardInvoiceCalculator.invoiceMonthFor(LocalDate.of(2027, 2, 28), 31))
    }

    @Test
    fun `parcelamento 100,00 em 3x e 100,01 em 3x fecha soma exata`() {
        val card = creditCard(closingDay = 3, dueDay = 10)
        val exp100 = expense("e1", LocalDate.of(2026, 11, 16), "100.00", installmentTotal = 3)
        val sched100 = CardInvoiceCalculator.installmentSchedule(exp100, card.closingDay, zone)
        assertEquals(
            listOf(
                YearMonth.of(2026, 12) to BigDecimal("33.33"),
                YearMonth.of(2027, 1) to BigDecimal("33.33"),
                YearMonth.of(2027, 2) to BigDecimal("33.34")
            ),
            sched100.map { it.first to it.second.amount }
        )

        val exp10001 = expense("e2", LocalDate.of(2026, 11, 16), "100.01", installmentTotal = 3)
        val sched10001 = CardInvoiceCalculator.installmentSchedule(exp10001, card.closingDay, zone)
        assertEquals(
            listOf(BigDecimal("33.34"), BigDecimal("33.34"), BigDecimal("33.33")),
            sched10001.map { it.second.amount }
        )
        assertEquals(
            BigDecimal("100.01"),
            sched10001.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.second.amount) }
        )
    }

    @Test
    fun `status ABERTA, FECHADA, VENCIDA, PAGA, pagamento parcial e PIX ignorado`() {
        val card = creditCard(closingDay = 3, dueDay = 10)
        val expNov = expense("e1", LocalDate.of(2026, 11, 1), "100.00")
        val expDec = expense("e2", LocalDate.of(2026, 11, 15), "50.00")
        val expPix = expense("e3", LocalDate.of(2026, 11, 1), "999.00", paymentMethod = "pix")

        // Hoje 02/11 -> fatura 11/2026 ABERTA
        val aberta = CardInvoiceCalculator.buildInvoices(card, listOf(expNov, expPix), emptyList(), LocalDate.of(2026, 11, 2), zone)
        assertEquals(1, aberta.size)
        assertEquals(InvoiceStatus.ABERTA, aberta[0].status)
        assertEquals(BigDecimal("100.00"), aberta[0].totalAmount)

        // Hoje 05/11 -> fatura 11/2026 FECHADA; pagamento parcial 40,00 mantém FECHADA com restante 60,00
        val partialPay = CardInvoicePayment(
            id = "p1", userId = "u1", cardId = card.id, referenceMonth = LocalDate.of(2026, 11, 1),
            amount = BigDecimal("40.00"), paidAt = now, operationId = "op1", createdAt = now, updatedAt = now
        )
        val fechada = CardInvoiceCalculator.buildInvoices(card, listOf(expNov), listOf(partialPay), LocalDate.of(2026, 11, 5), zone)
        assertEquals(InvoiceStatus.FECHADA, fechada[0].status)
        assertEquals(BigDecimal("60.00"), fechada[0].remainingAmount)

        // Hoje 11/11 -> VENCIDA
        val vencida = CardInvoiceCalculator.buildInvoices(card, listOf(expNov), listOf(partialPay), LocalDate.of(2026, 11, 11), zone)
        assertEquals(InvoiceStatus.VENCIDA, vencida[0].status)

        // Pagamento restante -> PAGA
        val fullPay = partialPay.copy(id = "p2", amount = BigDecimal("60.00"), operationId = "op2")
        val paga = CardInvoiceCalculator.buildInvoices(card, listOf(expNov, expDec), listOf(partialPay, fullPay), LocalDate.of(2026, 11, 11), zone)
        assertEquals(InvoiceStatus.PAGA, paga.first { it.referenceMonth == YearMonth.of(2026, 11) }.status)
        assertEquals(InvoiceStatus.ABERTA, paga.first { it.referenceMonth == YearMonth.of(2026, 12) }.status)
    }

    @Test
    fun `cartao de debito gera extrato mensal separado por mes com origem e sem fatura`() {
        val card = debitCard()
        assertTrue(CardInvoiceCalculator.buildInvoices(card, emptyList(), emptyList()).isEmpty())

        val eOct = expense("e-oct", LocalDate.of(2026, 10, 20), "80.00", cardId = card.id)
        val eNov = expense("e-nov", LocalDate.of(2026, 11, 5), "120.00", cardId = card.id)
        val settlement = ExpenseSettlement(
            id = "s1", userId = "u1", expenseId = "e-nov", kind = SettlementKind.DEBITO,
            accountId = "acc1", vaultId = "v1", amount = BigDecimal("120.00"),
            vaultAmount = BigDecimal("50.00"), accountAmount = BigDecimal("70.00"),
            status = SettlementStatus.CONFIRMADA, operationId = "op1", createdAt = now, updatedAt = now
        )
        val statements = CardInvoiceCalculator.buildDebitStatements(
            card = card,
            expenses = listOf(eOct, eNov),
            settlements = listOf(settlement),
            accountNamesById = mapOf("acc1" to "Inter"),
            vaultNamesById = mapOf("v1" to "Manutenção"),
            zone = zone
        )
        assertEquals(2, statements.size)
        assertEquals(YearMonth.of(2026, 11), statements[0].month)
        assertEquals(BigDecimal("120.00"), statements[0].totalAmount)
        assertEquals("Caixinha Manutenção + Inter", statements[0].items[0].sourceLabel)
        assertEquals(YearMonth.of(2026, 10), statements[1].month)
        assertEquals(BigDecimal("80.00"), statements[1].totalAmount)
    }
}
