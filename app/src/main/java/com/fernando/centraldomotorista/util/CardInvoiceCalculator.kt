package com.fernando.centraldomotorista.util

import com.fernando.centraldomotorista.data.model.CardInvoicePayment
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class InvoiceStatus(val label: String) {
    ABERTA("Aberta"),
    FECHADA("Fechada"),
    VENCIDA("Vencida"),
    PAGA("Paga")
}

data class InvoiceItem(
    val expenseId: String,
    val date: LocalDate,
    val title: String,
    val installmentLabel: String?,
    val amount: BigDecimal
)

data class CardInvoice(
    val card: CreditCard,
    val referenceMonth: YearMonth,
    val closingDate: LocalDate,
    val dueDate: LocalDate,
    val totalAmount: BigDecimal,
    val paidAmount: BigDecimal,
    val remainingAmount: BigDecimal,
    val status: InvoiceStatus,
    val items: List<InvoiceItem>
)

data class DebitStatementItem(
    val expenseId: String,
    val date: LocalDate,
    val title: String,
    val amount: BigDecimal,
    val sourceLabel: String?
)

data class DebitStatement(
    val card: CreditCard,
    val month: YearMonth,
    val totalAmount: BigDecimal,
    val items: List<DebitStatementItem>
)

object CardInvoiceCalculator {

    fun invoiceMonthFor(purchaseDate: LocalDate, closingDay: Int): YearMonth {
        val safeClosing = minOf(closingDay.coerceIn(1, 31), purchaseDate.lengthOfMonth())
        return if (purchaseDate.dayOfMonth < safeClosing) {
            YearMonth.from(purchaseDate)
        } else {
            YearMonth.from(purchaseDate).plusMonths(1)
        }
    }

    fun closingDate(refMonth: YearMonth, closingDay: Int): LocalDate =
        refMonth.atDay(minOf(closingDay.coerceIn(1, 31), refMonth.lengthOfMonth()))

    fun dueDate(refMonth: YearMonth, closingDay: Int, dueDay: Int): LocalDate {
        val targetMonth = if (dueDay > closingDay) refMonth else refMonth.plusMonths(1)
        return targetMonth.atDay(minOf(dueDay.coerceIn(1, 31), targetMonth.lengthOfMonth()))
    }

    fun installmentSchedule(
        expense: Expense,
        closingDay: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Pair<YearMonth, InvoiceItem>> {
        val n = (expense.installmentTotal ?: 1).coerceAtLeast(1)
        val total = expense.amount.setScale(2, RoundingMode.HALF_UP)
        val base = total.divide(BigDecimal(n), 2, RoundingMode.HALF_UP)
        val last = total.subtract(base.multiply(BigDecimal(n - 1))).setScale(2, RoundingMode.HALF_UP)

        val purchaseDate = expense.occurredAt.atZoneSameInstant(zone).toLocalDate()
        val firstMonth = invoiceMonthFor(purchaseDate, closingDay)

        return (1..n).map { k ->
            val month = firstMonth.plusMonths((k - 1).toLong())
            val installmentAmount = if (k == n) last else base
            val label = if (n > 1) "$k/$n" else null
            month to InvoiceItem(
                expenseId = expense.id,
                date = purchaseDate,
                title = expense.title,
                installmentLabel = label,
                amount = installmentAmount
            )
        }
    }

    fun buildInvoices(
        card: CreditCard,
        expenses: List<Expense>,
        payments: List<CardInvoicePayment>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<CardInvoice> {
        if (!isCreditCard(card)) return emptyList()

        val itemsByMonth = mutableMapOf<YearMonth, MutableList<InvoiceItem>>()
        expenses
            .asSequence()
            .filter { it.cardId == card.id && it.paymentMethod.equals("cartao", ignoreCase = true) }
            .forEach { exp ->
                installmentSchedule(exp, card.closingDay, zone).forEach { (month, item) ->
                    itemsByMonth.getOrPut(month) { mutableListOf() }.add(item)
                }
            }

        val paidByMonth = payments
            .asSequence()
            .filter { it.cardId == card.id && it.deletedAt == null }
            .groupBy { YearMonth.from(it.referenceMonth) }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.amount) }.setScale(2, RoundingMode.HALF_UP)
            }

        val allMonths = (itemsByMonth.keys + paidByMonth.keys).sorted()
        return allMonths.map { month ->
            val items = itemsByMonth[month].orEmpty().sortedByDescending { it.date }
            val total = items.fold(BigDecimal.ZERO) { acc, i -> acc.add(i.amount) }.setScale(2, RoundingMode.HALF_UP)
            val paid = paidByMonth[month] ?: BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
            val remaining = total.subtract(paid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
            val closing = closingDate(month, card.closingDay)
            val due = dueDate(month, card.closingDay, card.dueDay)

            val status = when {
                total > BigDecimal.ZERO && paid >= total -> InvoiceStatus.PAGA
                today.isBefore(closing) -> InvoiceStatus.ABERTA
                !today.isAfter(due) -> InvoiceStatus.FECHADA
                else -> InvoiceStatus.VENCIDA
            }

            CardInvoice(
                card = card,
                referenceMonth = month,
                closingDate = closing,
                dueDate = due,
                totalAmount = total,
                paidAmount = paid,
                remainingAmount = remaining,
                status = status,
                items = items
            )
        }
    }

    fun buildDebitStatements(
        card: CreditCard,
        expenses: List<Expense>,
        settlements: List<ExpenseSettlement>,
        accountNamesById: Map<String, String> = emptyMap(),
        vaultNamesById: Map<String, String> = emptyMap(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<DebitStatement> {
        if (!card.cardType.equals("debito", ignoreCase = true)) return emptyList()

        val settlementByExpense = settlements.associateBy { it.expenseId }
        val itemsByMonth = mutableMapOf<YearMonth, MutableList<DebitStatementItem>>()

        expenses
            .asSequence()
            .filter { it.cardId == card.id && it.paymentMethod.equals("cartao", ignoreCase = true) }
            .forEach { exp ->
                val date = exp.occurredAt.atZoneSameInstant(zone).toLocalDate()
                val ym = YearMonth.from(date)
                val settlement = settlementByExpense[exp.id]
                val sourceLabel = if (settlement != null) {
                    val accName = settlement.accountId?.let { accountNamesById[it] }
                    val vName = settlement.vaultId?.let { vaultNamesById[it] }
                    when {
                        vName != null && accName != null -> "Caixinha $vName + $accName"
                        vName != null -> "Caixinha $vName"
                        accName != null -> accName
                        else -> null
                    }
                } else null

                itemsByMonth.getOrPut(ym) { mutableListOf() }.add(
                    DebitStatementItem(
                        expenseId = exp.id,
                        date = date,
                        title = exp.title,
                        amount = exp.amount.setScale(2, RoundingMode.HALF_UP),
                        sourceLabel = sourceLabel
                    )
                )
            }

        return itemsByMonth.entries
            .sortedByDescending { it.key }
            .map { (ym, items) ->
                val total = items.fold(BigDecimal.ZERO) { acc, i -> acc.add(i.amount) }
                    .setScale(2, RoundingMode.HALF_UP)
                DebitStatement(
                    card = card,
                    month = ym,
                    totalAmount = total,
                    items = items.sortedByDescending { it.date }
                )
            }
    }

    fun isCreditCard(card: CreditCard): Boolean =
        card.cardType.equals("credito", ignoreCase = true) ||
            card.cardType.equals("multiplo", ignoreCase = true)

    fun isDebitCard(card: CreditCard): Boolean =
        card.cardType.equals("debito", ignoreCase = true)
}
