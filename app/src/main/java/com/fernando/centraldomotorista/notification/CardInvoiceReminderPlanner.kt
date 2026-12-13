package com.fernando.centraldomotorista.notification

import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.CardInvoiceCalculator
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

enum class ReminderEventType {
    FECHAMENTO,
    D_MENOS_N
}

data class ReminderEvent(
    val key: String,
    val cardId: String,
    val cardNickname: String,
    val referenceMonth: YearMonth,
    val type: ReminderEventType,
    val daysBeforeDue: Int?,
    val remainingAmount: BigDecimal,
    val dueDate: LocalDate
)

object CardInvoiceReminderPlanner {

    private val ALLOWED_OFFSETS = setOf(7, 3, 1, 0)

    fun plan(
        today: LocalDate,
        invoices: List<CardInvoice>,
        notifiedKeys: Set<String>,
        offsets: List<Int> = listOf(3, 0)
    ): List<ReminderEvent> {
        val validOffsets = offsets.filter { it in ALLOWED_OFFSETS }.distinct().sortedDescending()
        val events = mutableListOf<ReminderEvent>()

        for (inv in invoices) {
            if (!CardInvoiceCalculator.isCreditCard(inv.card)) continue
            if (inv.remainingAmount <= BigDecimal.ZERO) continue

            // FECHAMENTO: janela [fechamento, vencimento]
            if (!today.isBefore(inv.closingDate) && !today.isAfter(inv.dueDate)) {
                val key = "${inv.card.id}|${inv.referenceMonth}|FECHAMENTO"
                if (key !in notifiedKeys) {
                    events += ReminderEvent(
                        key = key,
                        cardId = inv.card.id,
                        cardNickname = inv.card.nickname,
                        referenceMonth = inv.referenceMonth,
                        type = ReminderEventType.FECHAMENTO,
                        daysBeforeDue = null,
                        remainingAmount = inv.remainingAmount,
                        dueDate = inv.dueDate
                    )
                }
            }

            // D_MENOS_n: [vencimento - n, vencimento] (para n = 0: [vencimento, vencimento + 3])
            for (n in validOffsets) {
                val windowStart = if (n == 0) inv.dueDate else inv.dueDate.minusDays(n.toLong())
                val windowEnd = if (n == 0) inv.dueDate.plusDays(3) else inv.dueDate
                if (!today.isBefore(windowStart) && !today.isAfter(windowEnd)) {
                    val key = "${inv.card.id}|${inv.referenceMonth}|D_MENOS_$n"
                    if (key !in notifiedKeys) {
                        events += ReminderEvent(
                            key = key,
                            cardId = inv.card.id,
                            cardNickname = inv.card.nickname,
                            referenceMonth = inv.referenceMonth,
                            type = ReminderEventType.D_MENOS_N,
                            daysBeforeDue = n,
                            remainingAmount = inv.remainingAmount,
                            dueDate = inv.dueDate
                        )
                    }
                }
            }
        }

        return events
    }
}
