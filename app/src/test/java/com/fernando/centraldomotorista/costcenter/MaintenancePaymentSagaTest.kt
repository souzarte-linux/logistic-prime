package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.data.remote.dto.ExpenseDto
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LocalStepResult
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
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
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MaintenancePaymentSagaTest {

    private lateinit var context: Context
    private lateinit var db: CostCenterDatabase
    private lateinit var userSession: FakeUserSession
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var settlementRepository: SettlementRepository
    private lateinit var saga: MaintenancePaymentSaga

    private val userId = "usr-saga-1"
    private var currentNow: Instant = Instant.parse("2026-11-20T10:00:00Z")

    private class ReconcileFakeExpenseApi(
        private val existingIds: Set<String> = emptySet(),
        private val throwNetworkError: Boolean = false
    ) : ExpenseApi {
        override suspend fun getExpenses(userIdFilter: String, order: String, filters: Map<String, String>): List<ExpenseDto> = emptyList()
        override suspend fun createExpense(expense: ExpenseDto): List<ExpenseDto> = listOf(expense)
        override suspend fun updateExpense(idFilter: String, expense: ExpenseDto): List<ExpenseDto> = listOf(expense)
        override suspend fun deleteExpense(idFilter: String) {}
        override suspend fun getExpenseById(idFilter: String): List<ExpenseDto> {
            if (throwNetworkError) throw IOException("Sem conexão")
            val id = idFilter.removePrefix("eq.")
            return if (id in existingIds) {
                listOf(
                    ExpenseDto(
                        id = id,
                        userId = "usr-saga-1",
                        category = "manutencao",
                        title = "Manutenção: Óleo",
                        amount = BigDecimal("100.00"),
                        occurredAt = "2026-11-20T10:00:00Z"
                    )
                )
            } else {
                emptyList()
            }
        }
    }

    @Before
    fun setup() = runTest {
        context = ApplicationProvider.getApplicationContext()
        db = createInMemoryCostCenterDb(context)
        userSession = FakeUserSession(userId)
        val syncScheduler = createTestSyncScheduler(context)
        val dbProvider = FakeLocalDatabaseProvider(db)
        ledgerRepository = LedgerRepository(dbProvider, userSession, syncScheduler)
        settlementRepository = SettlementRepository(dbProvider, userSession, syncScheduler)
        saga = MaintenancePaymentSaga(dbProvider, userSession, ledgerRepository, settlementRepository, syncScheduler)
        saga.nowProvider = { currentNow }

        db.vaultDao().upsert(
            Vault(
                id = "vault-1",
                userId = userId,
                accountId = "acc-1",
                name = "Manutenção",
                purpose = VaultPurpose.MANUTENCAO,
                initialBalance = BigDecimal("60.00"),
                trackingStartDate = LocalDate.of(2026, 11, 1),
                createdAt = currentNow,
                updatedAt = currentNow,
                syncState = SyncState.SINCRONIZADO
            ).toEntity()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun falhaNoPassoLocalPorSaldoInsuficienteNaoGravaNada() = runTest {
        val result = saga.beginLocalPixPayment(
            expenseId = "exp-fail-local",
            operationId = "op-fail-local",
            totalAmount = BigDecimal("100.00"),
            source = PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("80.00"), // saldo é 60.00
                accountAmount = BigDecimal("20.00")
            )
        )

        assertTrue(result is LocalStepResult.InsufficientBalance)
        assertNull(settlementRepository.getByExpenseId("exp-fail-local"))
        assertTrue(db.vaultLedgerDao().getEntriesForVault("vault-1").isEmpty())
        assertTrue(db.outboxDao().getPendingItems().isEmpty())
        assertEquals(BigDecimal("60.00"), ledgerRepository.getVaultBalance("vault-1"))
    }

    @Test
    fun reenvioComMesmosIdsNaoDuplicaSettlementNemLinhaDaRazao() = runTest {
        val source = PaymentSource(
            accountId = "acc-1",
            vaultId = "vault-1",
            vaultAmount = BigDecimal("60.00"),
            accountAmount = BigDecimal("40.00")
        )
        val first = saga.beginLocalPixPayment("exp-idem", "op-idem", BigDecimal("100.00"), source)
        val second = saga.beginLocalPixPayment("exp-idem", "op-idem", BigDecimal("100.00"), source)

        assertTrue(first is LocalStepResult.Recorded)
        assertTrue(second is LocalStepResult.Recorded)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertEquals(1, db.vaultLedgerDao().getEntriesForVault("vault-1").size)
    }

    @Test
    fun conciliadorEstornaSettlementAntigoSemDespesaEConfirmaComDespesaEIdempotente() = runTest {
        val source = PaymentSource(
            accountId = "acc-1",
            vaultId = "vault-1",
            vaultAmount = BigDecimal("25.00"),
            accountAmount = BigDecimal("75.00")
        )
        // exp-old-missing criado em t=0
        saga.beginLocalPixPayment("exp-old-missing", "op-1", BigDecimal("100.00"), source)
        // exp-old-exists criado em t=0
        saga.beginLocalPixPayment("exp-old-exists", "op-2", BigDecimal("100.00"), source)
        assertEquals(BigDecimal("10.00"), ledgerRepository.getVaultBalance("vault-1"))

        // Avança 5 min -> ainda não expirou (< 10 min)
        currentNow = currentNow.plusSeconds(300)
        val recentResult = saga.reconcilePending(ReconcileFakeExpenseApi(existingIds = setOf("exp-old-exists")))
        assertEquals(0, recentResult.checked)

        // Avança mais 6 min (total 11 min) -> ambos com > 10 min
        currentNow = currentNow.plusSeconds(360)
        val api = ReconcileFakeExpenseApi(existingIds = setOf("exp-old-exists"))
        val res1 = saga.reconcilePending(api)

        assertEquals(2, res1.checked)
        assertEquals(1, res1.confirmed)
        assertEquals(1, res1.aborted)
        assertEquals(0, res1.networkErrors)

        assertEquals(SettlementStatus.CONFIRMADA, settlementRepository.getByExpenseId("exp-old-exists")?.status)
        assertEquals(SettlementStatus.ABORTADA, settlementRepository.getByExpenseId("exp-old-missing")?.status)
        // Saldo: 60 - 25 - 25 + 25 (estorno do missing) = 35.00
        assertEquals(BigDecimal("35.00"), ledgerRepository.getVaultBalance("vault-1"))

        // Rodar duas vezes não duplica nada
        val ledgerCountBefore = db.vaultLedgerDao().getEntriesForVault("vault-1").size
        val res2 = saga.reconcilePending(api)
        assertEquals(0, res2.checked)
        assertEquals(ledgerCountBefore, db.vaultLedgerDao().getEntriesForVault("vault-1").size)
        assertEquals(BigDecimal("35.00"), ledgerRepository.getVaultBalance("vault-1"))
    }
}
