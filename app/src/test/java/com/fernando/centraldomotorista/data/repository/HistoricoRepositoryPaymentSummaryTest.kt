package com.fernando.centraldomotorista.data.repository

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.costcenter.FakeLocalDatabaseProvider
import com.fernando.centraldomotorista.costcenter.FakeUserSession
import com.fernando.centraldomotorista.costcenter.createInMemoryCostCenterDb
import com.fernando.centraldomotorista.costcenter.createTestSyncScheduler
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import com.fernando.centraldomotorista.data.model.SettlementKind
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.remote.api.BillingCycleApi
import com.fernando.centraldomotorista.data.remote.dto.BillingCycleDto
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HistoricoRepositoryPaymentSummaryTest {

    private lateinit var context: Context
    private lateinit var db: CostCenterDatabase
    private lateinit var bankAccountRepo: BankAccountRepository
    private lateinit var vaultRepo: VaultRepository
    private lateinit var settlementRepo: SettlementRepository
    private val userId = "usr-hist-1"

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = createInMemoryCostCenterDb(context)
        val dbProvider = FakeLocalDatabaseProvider(db)
        val session = FakeUserSession(userId)
        val syncScheduler = createTestSyncScheduler(context)
        bankAccountRepo = BankAccountRepository(dbProvider, session, syncScheduler)
        vaultRepo = VaultRepository(dbProvider, session, syncScheduler)
        settlementRepo = SettlementRepository(dbProvider, session, syncScheduler)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `loadHistoricoData preenche paymentSummary para settlement ativo e ignora ABORTADA`() = runBlocking {
        val now = Instant.now()
        bankAccountRepo.save(
            BankAccount(
                id = "acc-1",
                userId = userId,
                name = "Nubank",
                accountType = AccountType.PAGAMENTO,
                createdAt = now,
                updatedAt = now
            )
        )
        vaultRepo.save(
            Vault(
                id = "vlt-1",
                userId = userId,
                accountId = "acc-1",
                name = "Reserva Peças",
                purpose = VaultPurpose.MANUTENCAO,
                trackingStartDate = LocalDate.now(),
                createdAt = now,
                updatedAt = now
            )
        )
        settlementRepo.save(
            ExpenseSettlement(
                id = "set-active",
                userId = userId,
                expenseId = "exp-split",
                kind = SettlementKind.PIX,
                accountId = "acc-1",
                vaultId = "vlt-1",
                amount = BigDecimal("100.00"),
                vaultAmount = BigDecimal("60.00"),
                accountAmount = BigDecimal("40.00"),
                status = SettlementStatus.CONFIRMADA,
                operationId = "op-1",
                createdAt = now,
                updatedAt = now
            )
        )
        settlementRepo.save(
            ExpenseSettlement(
                id = "set-aborted",
                userId = userId,
                expenseId = "exp-aborted",
                kind = SettlementKind.PIX,
                accountId = "acc-1",
                vaultId = "vlt-1",
                amount = BigDecimal("80.00"),
                vaultAmount = BigDecimal("80.00"),
                accountAmount = BigDecimal.ZERO,
                status = SettlementStatus.ABORTADA,
                operationId = "op-2",
                createdAt = now,
                updatedAt = now
            )
        )

        val fakeExpenseRepo = object : ExpenseRepository() {
            override suspend fun getExpenses(userId: String): List<Expense> = listOf(
                Expense(
                    id = "exp-split",
                    userId = userId,
                    category = "manutencao",
                    title = "Pastilha de freio",
                    amount = BigDecimal("100.00"),
                    paymentMethod = "pix",
                    occurredAt = OffsetDateTime.now()
                ),
                Expense(
                    id = "exp-aborted",
                    userId = userId,
                    category = "manutencao",
                    title = "Troca de óleo",
                    amount = BigDecimal("80.00"),
                    paymentMethod = "pix",
                    occurredAt = OffsetDateTime.now()
                )
            )
        }
        val fakeBillingApi = object : BillingCycleApi {
            override suspend fun getBillingCycles(
                userIdFilter: String,
                statusFilter: String?,
                platformFilter: String?,
                order: String
            ): List<BillingCycleDto> = emptyList()
            override suspend fun createBillingCycle(cycle: BillingCycleDto): List<BillingCycleDto> = emptyList()
            override suspend fun updateBillingCycle(idFilter: String, body: Map<String, @JvmSuppressWildcards Any?>): List<BillingCycleDto> = emptyList()
            override suspend fun updateBillingCycleRaw(idFilter: String, body: okhttp3.RequestBody): List<BillingCycleDto> = emptyList()
            override suspend fun deleteBillingCycle(idFilter: String) = Unit
        }

        val repo = HistoricoRepository(
            expenseRepository = fakeExpenseRepo,
            billingCycleApi = fakeBillingApi,
            settlementRepositoryParam = settlementRepo,
            bankAccountRepositoryParam = bankAccountRepo,
            vaultRepositoryParam = vaultRepo
        )

        val (_, transactions) = repo.loadHistoricoData(userId)

        val splitTx = transactions.find { it.id == "exp-split" }
        assertNotNull(splitTx)
        assertNotNull(splitTx?.paymentSummary)
        assertEquals(0, BigDecimal("60.00").compareTo(splitTx!!.paymentSummary!!.vaultAmount))
        assertEquals(0, BigDecimal("40.00").compareTo(splitTx.paymentSummary!!.accountAmount))
        assertEquals("Reserva Peças", splitTx.paymentSummary!!.vaultName)
        assertEquals("Nubank", splitTx.paymentSummary!!.accountName)

        val abortedTx = transactions.find { it.id == "exp-aborted" }
        assertNotNull(abortedTx)
        assertNull(abortedTx?.paymentSummary)
    }
}
