package com.fernando.centraldomotorista.notification

import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.InvoiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class CardInvoiceReminderPlannerTest {

    private fun card(id: String = "c1", nickname: String = "Nubank", type: String = "credito") = CreditCard(
        id = id,
        userId = "u1",
        holderName = "Fernando",
        nickname = nickname,
        lastFour = "1234",
        dueDay = 10,
        closingDay = 3,
        cardType = type
    )

    private fun invoice(
        card: CreditCard = card(),
        remaining: String = "150.00",
        closing: LocalDate = LocalDate.of(2026, 11, 3),
        due: LocalDate = LocalDate.of(2026, 11, 10),
        status: InvoiceStatus = InvoiceStatus.FECHADA
    ) = CardInvoice(
        card = card,
        referenceMonth = YearMonth.of(2026, 11),
        closingDate = closing,
        dueDate = due,
        totalAmount = BigDecimal("150.00"),
        paidAmount = BigDecimal.ZERO,
        remainingAmount = BigDecimal(remaining),
        status = status,
        items = emptyList()
    )

    @Test
    fun `no fechamento e dia seguinte gera FECHAMENTO, e chave ja notificada nao repete`() {
        val inv = invoice()
        val e1 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 3), listOf(inv), emptySet())
        assertEquals(1, e1.size)
        assertEquals(ReminderEventType.FECHAMENTO, e1[0].type)

        // Dia seguinte sem notificação prévia ainda gera
        val e2 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 4), listOf(inv), emptySet())
        assertEquals(1, e2.size)

        // Com chave já notificada não repete
        val e3 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 4), listOf(inv), setOf(e1[0].key))
        assertTrue(e3.isEmpty())
    }

    @Test
    fun `fatura paga, restante zero e cartao de debito nao geram eventos`() {
        val paidInv = invoice(remaining = "0.00", status = InvoiceStatus.PAGA)
        val debitInv = invoice(card = card(id = "c-deb", type = "debito"))
        val events = CardInvoiceReminderPlanner.plan(
            today = LocalDate.of(2026, 11, 10),
            invoices = listOf(paidInv, debitInv),
            notifiedKeys = emptySet(),
            offsets = listOf(7, 3, 1, 0)
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun `offsets 7, 3, 1, 0 geram eventos nas datas certas e 4 dias apos vencimento nada`() {
        val inv = invoice()
        val notified = mutableSetOf<String>()

        // Vencimento - 7 (03/11) -> FECHAMENTO + D_MENOS_7
        val onMinus7 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 3), listOf(inv), notified, listOf(7, 3, 1, 0))
        assertTrue(onMinus7.any { it.type == ReminderEventType.FECHAMENTO })
        assertTrue(onMinus7.any { it.daysBeforeDue == 7 })
        notified += onMinus7.map { it.key }

        // Vencimento - 3 (07/11) -> D_MENOS_3
        val onMinus3 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 7), listOf(inv), notified, listOf(7, 3, 1, 0))
        assertEquals(listOf(3), onMinus3.map { it.daysBeforeDue })
        notified += onMinus3.map { it.key }

        // Vencimento - 1 (09/11) -> D_MENOS_1
        val onMinus1 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 9), listOf(inv), notified, listOf(7, 3, 1, 0))
        assertEquals(listOf(1), onMinus1.map { it.daysBeforeDue })
        notified += onMinus1.map { it.key }

        // Vencimento (10/11) -> D_MENOS_0
        val onDue = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 10), listOf(inv), notified, listOf(7, 3, 1, 0))
        assertEquals(listOf(0), onDue.map { it.daysBeforeDue })

        // 4 dias após vencimento (14/11) -> nada
        val after4 = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 14), listOf(inv), emptySet(), listOf(7, 3, 1, 0))
        assertTrue(after4.isEmpty())
    }

    @Test
    fun `dois cartoes geram eventos independentes`() {
        val inv1 = invoice(card = card("c1", "Nubank"))
        val inv2 = invoice(card = card("c2", "Inter"))
        val events = CardInvoiceReminderPlanner.plan(LocalDate.of(2026, 11, 7), listOf(inv1, inv2), emptySet(), listOf(3))
        assertEquals(4, events.size) // 2 FECHAMENTO + 2 D_MENOS_3
        assertEquals(setOf("c1", "c2"), events.map { it.cardId }.toSet())
    }
}
