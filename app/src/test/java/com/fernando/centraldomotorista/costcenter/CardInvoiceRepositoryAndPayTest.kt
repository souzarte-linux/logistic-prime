package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.data.remote.dto.ExpenseDto
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CardInvoiceRepositoryAndPayTest {

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var cardInvoiceRepository: CardInvoiceRepository

    private val userId = "usr-card-1"
    private val now = Instant.parse("2026-11-15T12:00:00Z")

    private val fakeExpenseApi = object : ExpenseApi {
        override suspend fun getExpenses(userIdFilter: String, order: String, filters: Map<String, String>): List<ExpenseDto> = emptyList()
        override suspend fun createExpense(expense: ExpenseDto): List<ExpenseDto> = emptyList()
        override suspend fun updateExpense(idFilter: String, expense: ExpenseDto): List<ExpenseDto> = emptyList()
        override suspend fun deleteExpense(idFilter: String) {}
        override suspend fun getExpenseById(idFilter: String): List<ExpenseDto> = emptyList()
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        dbExecutor = Executors.newSingleThreadExecutor()
        db = createInMemoryCostCenterDb(context, dbExecutor, dbExecutor)
        db.openHelper.writableDatabase

        val session = FakeUserSession(userId)
        val dbProvider = FakeLocalDatabaseProvider(db)
        val syncScheduler = createTestSyncScheduler(context)

        bankAccountRepository = BankAccountRepository(dbProvider, session, syncScheduler)
        vaultRepository = VaultRepository(dbProvider, session, syncScheduler)
        ledgerRepository = LedgerRepository(dbProvider, session, syncScheduler)
        cardInvoiceRepository = CardInvoiceRepository(
            localDatabaseProvider = dbProvider,
            userSession = session,
            expenseApi = fakeExpenseApi,
            ledgerRepository = ledgerRepository,
            syncScheduler = syncScheduler
        )
    }

    @After
    fun tearDown() {
        runCatching {
            dbExecutor.shutdown()
            dbExecutor.awaitTermination(2, TimeUnit.SECONDS)
        }
        runCatching { db.close() }
    }

    @Test
    fun `pagar fatura parcial e integral debita caixinha pelo R13, e idempotente e rejeita acima do restante`() = runTest {
        val acc = bankAccountRepository.save(
            BankAccount("acc1", userId, "Nubank", null, null, null, AccountType.CORRENTE, createdAt = now, updatedAt = now)
        )
        val vault = vaultRepository.save(
            Vault("v1", userId, acc.id, "Custos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal("60.00"), LocalDate.of(2026, 11, 1), true, 0, now, now)
        )

        // Pagamento parcial R$ 50,00 saindo da caixinha
        val p1 = cardInvoiceRepository.payInvoice(
            cardId = "card-1",
            referenceMonth = YearMonth.of(2026, 11),
            remainingAmount = BigDecimal("100.00"),
            amount = BigDecimal("50.00"),
            paidAt = now,
            paymentSource = PaymentSource(acc.id, vault.id, BigDecimal("50.00"), BigDecimal.ZERO),
            operationId = "op-pay-1"
        )
        assertNotNull(p1)
        assertEquals(BigDecimal("10.00"), ledgerRepository.getVaultBalance(vault.id))

        // Reenvio com o mesmo operationId não duplica
        val p1Dup = cardInvoiceRepository.payInvoice(
            cardId = "card-1",
            referenceMonth = YearMonth.of(2026, 11),
            remainingAmount = BigDecimal("100.00"),
            amount = BigDecimal("50.00"),
            paidAt = now,
            paymentSource = PaymentSource(acc.id, vault.id, BigDecimal("50.00"), BigDecimal.ZERO),
            operationId = "op-pay-1"
        )
        assertNull(p1Dup)
        assertEquals(BigDecimal("10.00"), ledgerRepository.getVaultBalance(vault.id))

        // Pagamento restante R$ 50,00 dividido: R$ 10 caixinha (zera) + R$ 40 conta
        val p2 = cardInvoiceRepository.payInvoice(
            cardId = "card-1",
            referenceMonth = YearMonth.of(2026, 11),
            remainingAmount = BigDecimal("50.00"),
            amount = BigDecimal("50.00"),
            paidAt = now,
            paymentSource = PaymentSource(acc.id, vault.id, BigDecimal("10.00"), BigDecimal("40.00")),
            operationId = "op-pay-2"
        )
        assertNotNull(p2)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance(vault.id))

        // Pagamento acima do restante é rejeitado
        var failed = false
        try {
            cardInvoiceRepository.payInvoice(
                cardId = "card-1",
                referenceMonth = YearMonth.of(2026, 11),
                remainingAmount = BigDecimal("50.00"),
                amount = BigDecimal("60.00"),
                paidAt = now,
                paymentSource = PaymentSource(acc.id, null, BigDecimal.ZERO, BigDecimal("60.00")),
                operationId = "op-pay-over"
            )
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }
}
