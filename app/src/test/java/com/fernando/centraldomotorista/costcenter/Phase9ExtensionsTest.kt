package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.SettlementKind
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultBalance
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardAccountLinkRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshot
import com.fernando.centraldomotorista.data.repository.costcenter.ExpenseSettlementCoordinator
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementExecutionResult
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultReserveProgress
import com.fernando.centraldomotorista.ui.screens.costcenter.CentroCustosTab
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.summary.CostCenterSummaryViewModel
import com.fernando.centraldomotorista.ui.screens.home.HomeViewModel
import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.InvoiceStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class Phase9ExtensionsTest {

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var settlementRepository: SettlementRepository
    private lateinit var coordinator: ExpenseSettlementCoordinator

    private val userId = "usr-f9-1"
    private val now = Instant.parse("2026-06-15T12:00:00Z")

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
        settlementRepository = SettlementRepository(dbProvider, session, syncScheduler)
        val linkRepo = CardAccountLinkRepository(dbProvider, session, syncScheduler)
        val saga = MaintenancePaymentSaga(dbProvider, session, ledgerRepository, settlementRepository, syncScheduler)
        coordinator = ExpenseSettlementCoordinator(
            bankAccountRepository = bankAccountRepository,
            vaultRepository = vaultRepository,
            ledgerRepository = ledgerRepository,
            settlementRepository = settlementRepository,
            cardAccountLinkRepository = linkRepo,
            saga = saga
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
    fun `combustivel e alimentacao sem conta ativa salva normal e com conta ativa exige origem e divide R13`() = runTest {
        val dummyExpense = Expense(
            id = "exp-no-acc",
            userId = userId,
            category = "combustivel",
            title = "Posto",
            amount = BigDecimal("50.00"),
            paymentMethod = "pix",
            occurredAt = OffsetDateTime.now()
        )
        // Sem conta ativa -> salva direto
        val resNoAcc = coordinator.executeWithSettlement(
            isNewExpense = true,
            existingExpenseId = null,
            pendingExpenseId = null,
            pendingOperationId = null,
            totalAmount = BigDecimal("50.00"),
            paymentMethod = "pix",
            selectedCard = null,
            paymentSource = null,
            originalSettlement = null,
            note = "Posto",
            persistRemote = { dummyExpense }
        )
        assertTrue(resNoAcc is SettlementExecutionResult.Success)

        // Com conta ativa e sem paymentSource -> NeedPaymentSource
        val acc = bankAccountRepository.save(
            BankAccount("acc1", userId, "Nubank", null, null, null, AccountType.CORRENTE, createdAt = now, updatedAt = now)
        )
        val vault = vaultRepository.save(
            Vault("v1", userId, acc.id, "Custos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal("60.00"), LocalDate.of(2026, 6, 1), true, 0, now, now)
        )

        val needSource = coordinator.executeWithSettlement(
            isNewExpense = true,
            existingExpenseId = null,
            pendingExpenseId = null,
            pendingOperationId = null,
            totalAmount = BigDecimal("100.00"),
            paymentMethod = "pix",
            selectedCard = null,
            paymentSource = null,
            originalSettlement = null,
            note = "Posto",
            persistRemote = { dummyExpense }
        )
        assertTrue(needSource is SettlementExecutionResult.NeedPaymentSource)

        // Pagamento dividido: 60 caixinha + 40 conta -> caixinha vai a 0
        val splitRes = coordinator.executeWithSettlement(
            isNewExpense = true,
            existingExpenseId = null,
            pendingExpenseId = null,
            pendingOperationId = null,
            totalAmount = BigDecimal("100.00"),
            paymentMethod = "pix",
            selectedCard = null,
            paymentSource = PaymentSource(acc.id, vault.id, BigDecimal("60.00"), BigDecimal("40.00")),
            originalSettlement = null,
            note = "Posto",
            persistRemote = { expId -> dummyExpense.copy(id = expId, amount = BigDecimal("100.00")) }
        )
        assertTrue(splitRes is SettlementExecutionResult.Success)
        val savedExp = (splitRes as SettlementExecutionResult.Success).savedExpense
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance(vault.id))

        // Edição PIX -> Cartão crédito estorna os 60
        val origSettlement = settlementRepository.getByExpenseId(savedExp.id)
        val creditCard = CreditCard("c1", userId, "F", "Nu", lastFour = "1234", dueDay = 10, closingDay = 3, cardType = "credito")
        val editToCredit = coordinator.executeWithSettlement(
            isNewExpense = false,
            existingExpenseId = savedExp.id,
            pendingExpenseId = null,
            pendingOperationId = null,
            totalAmount = BigDecimal("100.00"),
            paymentMethod = "cartao",
            selectedCard = creditCard,
            paymentSource = null,
            originalSettlement = origSettlement,
            note = "Posto",
            persistRemote = { savedExp.copy(paymentMethod = "cartao") }
        )
        assertTrue(editToCredit is SettlementExecutionResult.Success)
        assertEquals(BigDecimal("60.00"), ledgerRepository.getVaultBalance(vault.id))
        assertEquals(SettlementStatus.ABORTADA, settlementRepository.getByExpenseId(savedExp.id)?.status)

        // Compra no débito grava SettlementKind.DEBITO
        val debitCard = CreditCard("c-deb", userId, "F", "Inter", lastFour = "9999", dueDay = 1, closingDay = 1, cardType = "debito")
        val debRes = coordinator.executeWithSettlement(
            isNewExpense = true,
            existingExpenseId = null,
            pendingExpenseId = null,
            pendingOperationId = null,
            totalAmount = BigDecimal("30.00"),
            paymentMethod = "cartao",
            selectedCard = debitCard,
            paymentSource = PaymentSource(acc.id, vault.id, BigDecimal("30.00"), BigDecimal.ZERO),
            originalSettlement = null,
            note = "Almoço",
            persistRemote = { expId -> dummyExpense.copy(id = expId, category = "alimentacao", amount = BigDecimal("30.00")) }
        )
        assertTrue(debRes is SettlementExecutionResult.Success)
        val debSaved = (debRes as SettlementExecutionResult.Success).savedExpense
        assertEquals(SettlementKind.DEBITO, settlementRepository.getByExpenseId(debSaved.id)?.kind)
    }

    @Test
    fun `aba Resumo monta alertas para caixinha negativa, falta aportar, fatura vencida e erro de sync`() {
        val today = LocalDate.of(2026, 6, 15)
        val vault = Vault("v1", userId, "acc1", "Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, today, true, 0, now, now)
        val card = CreditCard("c1", userId, "F", "Nu", lastFour = "1234", dueDay = 10, closingDay = 3, cardType = "credito")
        val overdueInv = CardInvoice(
            card = card,
            referenceMonth = YearMonth.of(2026, 6),
            closingDate = LocalDate.of(2026, 6, 3),
            dueDate = LocalDate.of(2026, 6, 10),
            totalAmount = BigDecimal("200.00"),
            paidAmount = BigDecimal.ZERO,
            remainingAmount = BigDecimal("200.00"),
            status = InvoiceStatus.VENCIDA,
            items = emptyList()
        )
        val summary = CostCenterSummaryViewModel.buildSummary(
            today = today,
            vaultBalances = listOf(VaultBalance("v1", userId, "acc1", BigDecimal("-10.00"))),
            fixedCosts = listOf(
                FixedCost("fc1", userId, "Seguro", FixedCostCategory.VEICULO_PROTECAO, periodicity = FixedCostPeriodicity.MENSAL, startDate = null, createdAt = now, updatedAt = now)
            ),
            versionsByCost = emptyMap(),
            invoices = listOf(overdueInv),
            reserveProgress = listOf(VaultReserveProgress(vault, BigDecimal("50.00"), BigDecimal("10.00"), BigDecimal("40.00"))),
            syncFailureCount = 1
        )
        assertEquals(BigDecimal("-10.00"), summary.totalInVaults)
        assertEquals(1, summary.pendingValueCount)
        assertEquals(4, summary.alerts.size)
        assertTrue(summary.alerts.any { it.targetTab == CentroCustosTab.CARTOES })
        assertTrue(summary.alerts.any { it.targetTab == CentroCustosTab.CONTAS })
    }

    @Test
    fun `chip Reserva de hoje na Home some sem custos e aparece com custo cadastrado`() {
        val today = LocalDate.of(2026, 6, 15)
        assertNull(HomeViewModel.computeTodayReserve(CostCenterSnapshot(), today, ZoneOffset.UTC))

        val fc = FixedCost("fc1", userId, "Internet", FixedCostCategory.COMUNICACAO, periodicity = FixedCostPeriodicity.MENSAL, startDate = LocalDate.of(2026, 6, 1), createdAt = now, updatedAt = now)
        val ver = FixedCostVersion("v1", userId, "fc1", BigDecimal("120.00"), LocalDate.of(2026, 6, 1), now, now)
        val snapshot = CostCenterSnapshot(fixedCosts = listOf(fc), versionsByCost = mapOf("fc1" to listOf(ver)))
        assertEquals(BigDecimal("4.00"), HomeViewModel.computeTodayReserve(snapshot, today, ZoneOffset.UTC))
    }
}
