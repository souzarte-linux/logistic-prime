package com.fernando.centraldomotorista.data.repository.costcenter

import androidx.room.withTransaction
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CardAccountLink
import com.fernando.centraldomotorista.data.model.CardInvoicePayment
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.LedgerRefType
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.data.remote.dto.toDomain
import com.fernando.centraldomotorista.data.remote.dto.toDto
import com.fernando.centraldomotorista.data.repository.CreditCardRepository
import com.fernando.centraldomotorista.sync.SyncScheduler
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.CardInvoiceCalculator
import com.fernando.centraldomotorista.util.DebitStatement
import com.fernando.centraldomotorista.util.InvoiceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CardOverviewItem(
    val card: CreditCard,
    val linkedAccount: BankAccount? = null,
    val openInvoice: CardInvoice? = null,
    val payableInvoices: List<CardInvoice> = emptyList(),
    val currentMonthDebitTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
)

data class CardDetailData(
    val card: CreditCard,
    val linkedAccount: BankAccount? = null,
    val invoices: List<CardInvoice> = emptyList(),
    val debitStatements: List<DebitStatement> = emptyList()
)

@Singleton
class CardInvoiceRepository @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val expenseApi: ExpenseApi,
    private val ledgerRepository: LedgerRepository,
    private val syncScheduler: SyncScheduler
) {
    private val creditCardRepository = CreditCardRepository()

    suspend fun loadOverview(
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<CardOverviewItem> = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext emptyList()
        val data = fetchRawData(userId)
        val currentMonth = YearMonth.from(today)

        data.cards.filter { it.active }.map { card ->
            when {
                CardInvoiceCalculator.isCreditCard(card) -> {
                    val invoices = CardInvoiceCalculator.buildInvoices(
                        card = card,
                        expenses = data.cardExpenses,
                        payments = data.payments,
                        today = today,
                        zone = zone
                    )
                    val openInv = invoices.firstOrNull { it.status == InvoiceStatus.ABERTA }
                    val payable = invoices.filter {
                        (it.status == InvoiceStatus.FECHADA || it.status == InvoiceStatus.VENCIDA) &&
                            it.remainingAmount > BigDecimal.ZERO
                    }
                    CardOverviewItem(
                        card = card,
                        openInvoice = openInv,
                        payableInvoices = payable
                    )
                }
                CardInvoiceCalculator.isDebitCard(card) -> {
                    val link = data.linksByCardId[card.id]
                    val linkedAcc = link?.let { data.accountsById[it.accountId] }
                    val statements = CardInvoiceCalculator.buildDebitStatements(
                        card = card,
                        expenses = data.cardExpenses,
                        settlements = data.settlements,
                        accountNamesById = data.accountsById.mapValues { it.value.name },
                        vaultNamesById = data.vaultNamesById,
                        zone = zone
                    )
                    val monthTotal = statements.firstOrNull { it.month == currentMonth }?.totalAmount
                        ?: BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                    CardOverviewItem(
                        card = card,
                        linkedAccount = linkedAcc,
                        currentMonthDebitTotal = monthTotal
                    )
                }
                else -> CardOverviewItem(card = card)
            }
        }
    }

    suspend fun loadCardDetail(
        cardId: String,
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault()
    ): CardDetailData? = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext null
        val data = fetchRawData(userId)
        val card = data.cards.firstOrNull { it.id == cardId } ?: return@withContext null

        if (CardInvoiceCalculator.isCreditCard(card)) {
            val invoices = CardInvoiceCalculator.buildInvoices(
                card = card,
                expenses = data.cardExpenses,
                payments = data.payments,
                today = today,
                zone = zone
            )
            CardDetailData(card = card, invoices = invoices)
        } else if (CardInvoiceCalculator.isDebitCard(card)) {
            val link = data.linksByCardId[card.id]
            val linkedAcc = link?.let { data.accountsById[it.accountId] }
            val statements = CardInvoiceCalculator.buildDebitStatements(
                card = card,
                expenses = data.cardExpenses,
                settlements = data.settlements,
                accountNamesById = data.accountsById.mapValues { it.value.name },
                vaultNamesById = data.vaultNamesById,
                zone = zone
            )
            CardDetailData(card = card, linkedAccount = linkedAcc, debitStatements = statements)
        } else {
            CardDetailData(card = card)
        }
    }

    suspend fun loadAllCreditInvoices(
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<CardInvoice> = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: return@withContext emptyList()
        val data = fetchRawData(userId)
        data.cards
            .filter { it.active && CardInvoiceCalculator.isCreditCard(it) }
            .flatMap { card ->
                CardInvoiceCalculator.buildInvoices(
                    card = card,
                    expenses = data.cardExpenses,
                    payments = data.payments,
                    today = today,
                    zone = zone
                )
            }
    }

    suspend fun payInvoice(
        cardId: String,
        referenceMonth: YearMonth,
        remainingAmount: BigDecimal,
        amount: BigDecimal,
        paidAt: Instant,
        paymentSource: PaymentSource,
        operationId: String,
        notes: String? = null
    ): CardInvoicePayment? = withContext(Dispatchers.IO) {
        val userId = userSession.currentUserId() ?: throw IllegalStateException("Sem sessão ativa")
        val normalized = amount.setScale(2, RoundingMode.HALF_UP)
        val safeRemaining = remainingAmount.setScale(2, RoundingMode.HALF_UP)
        require(normalized > BigDecimal.ZERO) { "Valor do pagamento deve ser maior que zero" }
        require(normalized <= safeRemaining) {
            "O valor não pode ultrapassar o saldo restante da fatura ($safeRemaining)"
        }

        val vaultPart = paymentSource.vaultAmount.setScale(2, RoundingMode.HALF_UP)
        val accountPart = paymentSource.accountAmount.setScale(2, RoundingMode.HALF_UP)
        require(vaultPart >= BigDecimal.ZERO && accountPart >= BigDecimal.ZERO) {
            "Partes do pagamento não podem ser negativas"
        }
        require(vaultPart.add(accountPart).compareTo(normalized) == 0) {
            "Soma das origens deve ser igual ao valor do pagamento"
        }

        val db = localDatabaseProvider.current()
        if (db.cardInvoicePaymentDao().existsByOperationId(operationId)) {
            return@withContext null
        }

        val now = Instant.now()
        val payment = CardInvoicePayment(
            id = UUID.randomUUID().toString(),
            userId = userId,
            cardId = cardId,
            referenceMonth = referenceMonth.atDay(1),
            amount = normalized,
            paidAt = paidAt,
            sourceAccountId = paymentSource.accountId,
            sourceVaultId = if (vaultPart > BigDecimal.ZERO) paymentSource.vaultId else null,
            vaultAmount = vaultPart,
            accountAmount = accountPart,
            operationId = operationId,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            updatedAt = now,
            syncState = SyncState.PENDENTE
        )

        db.withTransaction {
            if (vaultPart > BigDecimal.ZERO) {
                val vaultId = requireNotNull(paymentSource.vaultId) {
                    "Caixinha obrigatória quando parte da caixinha > 0"
                }
                ledgerRepository.registrarPagamentoInTransaction(
                    db = db,
                    userId = userId,
                    refType = LedgerRefType.FATURA,
                    refId = "$cardId|$referenceMonth",
                    vaultId = vaultId,
                    vaultAmount = vaultPart,
                    occurredAt = paidAt,
                    note = "Pagamento fatura $referenceMonth",
                    operationId = operationId
                )
            }
            db.cardInvoicePaymentDao().upsert(payment.toEntity(SyncState.PENDENTE))
            db.outboxDao().insert(
                buildOutboxEntity(
                    tableName = "card_invoice_payments",
                    rowId = payment.id,
                    operation = "UPSERT",
                    dto = payment.toDto()
                )
            )
        }
        notifyAfterMutation(syncScheduler)
        payment
    }

    private data class RawCardData(
        val cards: List<CreditCard>,
        val cardExpenses: List<Expense>,
        val payments: List<CardInvoicePayment>,
        val settlements: List<com.fernando.centraldomotorista.data.model.ExpenseSettlement>,
        val linksByCardId: Map<String, CardAccountLink>,
        val accountsById: Map<String, BankAccount>,
        val vaultNamesById: Map<String, String>
    )

    private suspend fun fetchRawData(userId: String): RawCardData = coroutineScope {
        val db = localDatabaseProvider.current()
        val cardsDef = async { runCatching { creditCardRepository.getCreditCards(userId) }.getOrDefault(emptyList()) }
        val expensesDef = async {
            runCatching {
                expenseApi.getExpenses("eq.$userId", "occurred_at.desc", mapOf("card_id" to "not.is.null"))
                    .map { it.toDomain() }
            }.getOrDefault(emptyList())
        }
        val paymentsDef = async {
            db.cardInvoicePaymentDao().observeAll(userId).first().map { it.toDomain() }
        }
        val settlementsDef = async {
            db.expenseSettlementDao().observeAll(userId).first().map { it.toDomain() }
        }
        val linksDef = async {
            db.cardAccountLinkDao().observeAll(userId).first().map { it.toDomain() }
                .filter { it.deletedAt == null }
                .associateBy { it.cardId }
        }
        val accountsDef = async {
            db.bankAccountDao().observeActive(userId).first().map { it.toDomain() }.associateBy { it.id }
        }
        val vaultsDef = async {
            db.vaultDao().observeActive(userId).first().associate { it.id to it.name }
        }

        RawCardData(
            cards = cardsDef.await(),
            cardExpenses = expensesDef.await(),
            payments = paymentsDef.await(),
            settlements = settlementsDef.await(),
            linksByCardId = linksDef.await(),
            accountsById = accountsDef.await(),
            vaultNamesById = vaultsDef.await()
        )
    }
}
