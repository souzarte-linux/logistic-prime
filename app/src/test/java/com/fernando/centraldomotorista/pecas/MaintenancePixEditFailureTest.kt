package com.fernando.centraldomotorista.pecas

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.costcenter.FakeLocalDatabaseProvider
import com.fernando.centraldomotorista.costcenter.FakeUserSession
import com.fernando.centraldomotorista.costcenter.createInMemoryCostCenterDb
import com.fernando.centraldomotorista.costcenter.createTestSyncScheduler
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.model.SyncState
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.data.remote.api.PartMaintenanceApi
import com.fernando.centraldomotorista.data.remote.dto.ExpenseDto
import com.fernando.centraldomotorista.data.remote.dto.PartMaintenanceDto
import com.fernando.centraldomotorista.data.repository.ExpenseDeletionHooks
import com.fernando.centraldomotorista.data.repository.ExpenseRepository
import com.fernando.centraldomotorista.data.repository.PartMaintenanceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementReverter
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.pecas.PartMaintenanceViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MaintenancePixEditFailureTest {

    private lateinit var context: Context
    private lateinit var db: CostCenterDatabase
    private lateinit var userSession: FakeUserSession
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var settlementRepository: SettlementRepository
    private lateinit var saga: MaintenancePaymentSaga
    private lateinit var settlementReverter: SettlementReverter
    private lateinit var fakeExpenseApi: FakeExpenseApi
    private lateinit var fakePartApi: FakePartMaintenanceApi

    private val userId = "usr-pix-edit-fail-1"
    private val now = Instant.parse("2026-11-20T10:00:00Z")
    private lateinit var vmScope: CoroutineScope

    private class FakeExpenseApi : ExpenseApi {
        val expenses = linkedMapOf<String, ExpenseDto>()
        var nextCreateError: Throwable? = null
        var nextUpdateError: Throwable? = null

        override suspend fun getExpenses(userIdFilter: String, order: String, filters: Map<String, String>): List<ExpenseDto> =
            expenses.values.toList()

        override suspend fun createExpense(expense: ExpenseDto): List<ExpenseDto> {
            nextCreateError?.let { err ->
                nextCreateError = null
                throw err
            }
            val id = expense.id ?: UUID.randomUUID().toString()
            val saved = expense.copy(id = id)
            expenses[id] = saved
            return listOf(saved)
        }

        override suspend fun updateExpense(idFilter: String, expense: ExpenseDto): List<ExpenseDto> {
            nextUpdateError?.let { err ->
                nextUpdateError = null
                throw err
            }
            val id = idFilter.removePrefix("eq.")
            val saved = expense.copy(id = id)
            expenses[id] = saved
            return listOf(saved)
        }

        override suspend fun deleteExpense(idFilter: String) {
            expenses.remove(idFilter.removePrefix("eq."))
        }

        override suspend fun getExpenseById(idFilter: String): List<ExpenseDto> {
            val id = idFilter.removePrefix("eq.")
            return expenses[id]?.let { listOf(it) } ?: emptyList()
        }
    }

    private class FakePartMaintenanceApi : PartMaintenanceApi {
        val parts = linkedMapOf<String, PartMaintenanceDto>()
        var failOnSave: Boolean = false

        override suspend fun getPartMaintenances(userIdFilter: String, order: String): List<PartMaintenanceDto> =
            parts.values.toList()

        override suspend fun createPartMaintenance(part: PartMaintenanceDto): List<PartMaintenanceDto> {
            if (failOnSave) throw IOException("Erro ao salvar peça")
            val id = part.id ?: UUID.randomUUID().toString()
            val saved = part.copy(id = id)
            parts[id] = saved
            return listOf(saved)
        }

        override suspend fun updatePartMaintenance(idFilter: String, part: PartMaintenanceDto): List<PartMaintenanceDto> {
            if (failOnSave) throw IOException("Erro ao atualizar peça")
            val id = idFilter.removePrefix("eq.")
            val saved = part.copy(id = id)
            parts[id] = saved
            return listOf(saved)
        }

        override suspend fun deletePartMaintenance(idFilter: String) {
            parts.remove(idFilter.removePrefix("eq."))
        }
    }

    @Before
    fun setup() = runTest {
        ExpenseDeletionHooks.clear()
        context = ApplicationProvider.getApplicationContext()
        db = createInMemoryCostCenterDb(context)
        userSession = FakeUserSession(userId)
        val syncScheduler = createTestSyncScheduler(context)
        val dbProvider = FakeLocalDatabaseProvider(db)

        bankAccountRepository = BankAccountRepository(dbProvider, userSession, syncScheduler)
        vaultRepository = VaultRepository(dbProvider, userSession, syncScheduler)
        ledgerRepository = LedgerRepository(dbProvider, userSession, syncScheduler)
        settlementRepository = SettlementRepository(dbProvider, userSession, syncScheduler)
        saga = MaintenancePaymentSaga(dbProvider, userSession, ledgerRepository, settlementRepository, syncScheduler)
        settlementReverter = SettlementReverter(dbProvider, userSession, ledgerRepository, syncScheduler)
        ExpenseDeletionHooks.register(settlementReverter)

        fakeExpenseApi = FakeExpenseApi()
        fakePartApi = FakePartMaintenanceApi()
        vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        vmScope.cancel()
        ExpenseDeletionHooks.clear()
        db.close()
    }

    private suspend fun seedAccountAndVault(balance: String = "100.00") {
        db.bankAccountDao().upsert(
            BankAccount(
                id = "acc-1",
                userId = userId,
                name = "Nubank",
                createdAt = now,
                updatedAt = now,
                syncState = SyncState.SINCRONIZADO
            ).toEntity()
        )
        db.vaultDao().upsert(
            Vault(
                id = "vault-1",
                userId = userId,
                accountId = "acc-1",
                name = "Manutenção",
                purpose = VaultPurpose.MANUTENCAO,
                initialBalance = BigDecimal(balance),
                trackingStartDate = LocalDate.of(2026, 11, 1),
                createdAt = now,
                updatedAt = now,
                syncState = SyncState.SINCRONIZADO
            ).toEntity()
        )
    }

    private fun createVm(): PartMaintenanceViewModel {
        return PartMaintenanceViewModel(
            partRepository = PartMaintenanceRepository(fakePartApi),
            expenseRepository = ExpenseRepository(fakeExpenseApi),
            externalScope = vmScope,
            loadOnInit = false,
            userIdProvider = { userId },
            bankAccountRepositoryParam = bankAccountRepository,
            vaultRepositoryParam = vaultRepository,
            ledgerRepositoryParam = ledgerRepository,
            settlementRepositoryParam = settlementRepository,
            maintenancePaymentSagaParam = saga
        )
    }

    private suspend fun awaitNotSaving(vm: PartMaintenanceViewModel) {
        withContext(Dispatchers.Default) {
            withTimeout(5000) {
                vm.uiState.first { !it.isSaving && !it.isLoading }
            }
        }
    }

    private suspend fun awaitEditingLoaded(vm: PartMaintenanceViewModel, expectedAmount: String) {
        withContext(Dispatchers.Default) {
            withTimeout(5000) {
                vm.uiState.first { it.totalAmountText == expectedAmount }
            }
        }
    }

    private fun httpError(code: Int): HttpException {
        return HttpException(
            Response.error<List<ExpenseDto>>(
                code,
                """{"message":"Erro de validação"}""".toResponseBody("application/json".toMediaType())
            )
        )
    }

    /**
     * Cria uma manutenção PIX de R$ 100,00 (R$ 60,00 caixinha + R$ 40,00 conta)
     * com saldo inicial de R$ 100,00 na caixinha -> saldo após criação = R$ 40,00.
     * Retorna Pair(part, expenseId).
     */
    private suspend fun createInitialPixMaintenance(vm: PartMaintenanceViewModel): Pair<PartMaintenance, String> {
        vm.refreshCostCenterSources()
        vm.onPartNameChanged("Pastilha de Freio")
        vm.onLifeKmChanged("10000")
        vm.onLastChangeKmChanged("50000")
        vm.onTotalAmountChanged("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("60.00"),
                accountAmount = BigDecimal("40.00")
            )
        )

        val done = CompletableDeferred<Unit>()
        vm.savePartMaintenance { done.complete(Unit) }
        withContext(Dispatchers.Default) { withTimeout(5000) { done.await() } }
        awaitNotSaving(vm)

        val expId = fakeExpenseApi.expenses.keys.first()
        val partDto = fakePartApi.parts.values.first()
        val part = PartMaintenance(
            id = partDto.id!!,
            userId = userId,
            partName = partDto.partName,
            lifeKm = partDto.lifeKm,
            lastChangeKm = partDto.lastChangeKm,
            lastChangeAt = java.time.OffsetDateTime.parse(partDto.lastChangeAt),
            expenseId = expId
        )
        return part to expId
    }

    @Test
    fun a_edicaoComFalhaDefinitivaDoServidorMantemCaixinhaESettlementOriginaisIntactos() = runTest {
        // Cálculo manual:
        // Saldo inicial da caixinha = 100.00
        // Criação original: R$ 100.00 (60.00 caixinha + 40.00 conta) -> caixinha = 100.00 - 60.00 = 40.00
        // Edição para R$ 80.00 (50.00 caixinha + 30.00 conta) -> delta caixinha = -10.00 (devolveria 10.00 -> 50.00)
        // Falha definitiva (HTTP 400): delta deve ser desfeito -> caixinha volta a 40.00 (100.00 - 60.00)
        // Settlement original permanece CONFIRMADA: amount=100.00, vaultAmount=60.00, accountAmount=40.00
        seedAccountAndVault("100.00")
        val vm = createVm()
        val (part, expId) = createInitialPixMaintenance(vm)
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))

        vm.startEditing(part)
        awaitEditingLoaded(vm, "100.00")
        vm.onTotalAmountChanged("80.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("50.00"),
                accountAmount = BigDecimal("30.00")
            )
        )
        fakeExpenseApi.nextUpdateError = httpError(400)

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        val settlement = settlementRepository.getByExpenseId(expId)
        assertNotNull(settlement)
        assertEquals(SettlementStatus.CONFIRMADA, settlement!!.status)
        assertEquals(BigDecimal("100.00"), settlement.amount)
        assertEquals(BigDecimal("60.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("40.00"), settlement.accountAmount)
        assertTrue(vm.uiState.value.isFormOpen)
        assertEquals(UiText.Res(R.string.maintenance_pix_error_save_failed), vm.uiState.value.errorUiText)
    }

    @Test
    fun b_edicaoComFalhaAoSalvarPecaMantemCaixinhaESettlementOriginaisIntactos() = runTest {
        // Cálculo manual:
        // Saldo inicial da caixinha = 100.00
        // Criação original: R$ 100.00 (60.00 caixinha + 40.00 conta) -> caixinha = 40.00
        // Edição para R$ 80.00 (50.00 caixinha + 30.00 conta) com falha ao salvar peça
        // Delta desfeito -> caixinha = 40.00 e settlement original CONFIRMADA (100.00 / 60.00 / 40.00)
        seedAccountAndVault("100.00")
        val vm = createVm()
        val (part, expId) = createInitialPixMaintenance(vm)

        vm.startEditing(part)
        awaitEditingLoaded(vm, "100.00")
        vm.onTotalAmountChanged("80.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("50.00"),
                accountAmount = BigDecimal("30.00")
            )
        )
        fakePartApi.failOnSave = true

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        val settlement = settlementRepository.getByExpenseId(expId)
        assertNotNull(settlement)
        assertEquals(SettlementStatus.CONFIRMADA, settlement!!.status)
        assertEquals(BigDecimal("100.00"), settlement.amount)
        assertEquals(BigDecimal("60.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("40.00"), settlement.accountAmount)
        assertTrue(vm.uiState.value.isFormOpen)
        assertEquals(UiText.Res(R.string.maintenance_error_save_part), vm.uiState.value.errorUiText)
    }

    @Test
    fun c_edicaoQueReduzValorEFalhaDesfazDeltaEMantemOriginalIntacto() = runTest {
        // Cálculo manual:
        // Saldo inicial = 100.00; original = 100.00 (60.00 caixinha + 40.00 conta) -> caixinha = 40.00
        // Edição REDUZ para 70.00 (30.00 caixinha + 40.00 conta): delta na caixinha = -30.00 (ajuste positivo +30.00 -> 70.00)
        // Servidor falha (HTTP 422): delta +30.00 deve ser desfeito (-30.00) -> caixinha volta a 40.00
        seedAccountAndVault("100.00")
        val vm = createVm()
        val (part, expId) = createInitialPixMaintenance(vm)

        vm.startEditing(part)
        awaitEditingLoaded(vm, "100.00")
        vm.onTotalAmountChanged("70.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("30.00"),
                accountAmount = BigDecimal("40.00")
            )
        )
        fakeExpenseApi.nextUpdateError = httpError(422)

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        val settlement = settlementRepository.getByExpenseId(expId)!!
        assertEquals(SettlementStatus.CONFIRMADA, settlement.status)
        assertEquals(BigDecimal("100.00"), settlement.amount)
        assertEquals(BigDecimal("60.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("40.00"), settlement.accountAmount)
    }

    @Test
    fun d_edicaoQueAumentaValorEFalhaDesfazDeltaEMantemOriginalIntacto() = runTest {
        // Cálculo manual:
        // Saldo inicial = 100.00; original = 100.00 (60.00 caixinha + 40.00 conta) -> caixinha = 40.00
        // Edição AUMENTA para 130.00 (90.00 caixinha + 40.00 conta): delta na caixinha = +30.00 (débito -30.00 -> 10.00)
        // Servidor falha (HTTP 400): delta -30.00 deve ser desfeito (+30.00) -> caixinha volta a 40.00
        seedAccountAndVault("100.00")
        val vm = createVm()
        val (part, expId) = createInitialPixMaintenance(vm)

        vm.startEditing(part)
        awaitEditingLoaded(vm, "100.00")
        vm.onTotalAmountChanged("130.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("90.00"),
                accountAmount = BigDecimal("40.00")
            )
        )
        fakeExpenseApi.nextUpdateError = httpError(400)

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        val settlement = settlementRepository.getByExpenseId(expId)!!
        assertEquals(SettlementStatus.CONFIRMADA, settlement.status)
        assertEquals(BigDecimal("100.00"), settlement.amount)
        assertEquals(BigDecimal("60.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("40.00"), settlement.accountAmount)
    }

    @Test
    fun e_desfazerDuasVezesNaoAlteraNadaNaSegunda() = runTest {
        // Cálculo manual:
        // Saldo inicial = 100.00; original = 100.00 (60.00 caixinha + 40.00 conta) -> caixinha = 40.00
        // applyPixEdit reduz para 80.00 (50.00 caixinha + 30.00 conta) -> caixinha = 50.00
        // 1a chamada a revertPixEdit com reversalOperationId="rev-1": caixinha volta a 40.00, settlement volta a CONFIRMADA (100/60/40)
        // 2a chamada a revertPixEdit com o MESMO reversalOperationId="rev-1": saldo permanece 40.00,
        // quantidade de lançamentos na razão e itens na outbox não mudam
        seedAccountAndVault("100.00")
        val initialSource = PaymentSource(
            accountId = "acc-1",
            vaultId = "vault-1",
            vaultAmount = BigDecimal("60.00"),
            accountAmount = BigDecimal("40.00")
        )
        val beginResult = saga.beginLocalPixPayment(
            expenseId = "exp-idem-edit",
            operationId = "op-orig",
            totalAmount = BigDecimal("100.00"),
            source = initialSource
        )
        assertTrue(beginResult is com.fernando.centraldomotorista.data.repository.costcenter.LocalStepResult.Recorded)
        saga.confirm("exp-idem-edit")
        val originalSettlement = settlementRepository.getByExpenseId("exp-idem-edit")!!
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))

        val editedSource = PaymentSource(
            accountId = "acc-1",
            vaultId = "vault-1",
            vaultAmount = BigDecimal("50.00"),
            accountAmount = BigDecimal("30.00")
        )
        saga.applyPixEdit(
            expenseId = "exp-idem-edit",
            operationId = "op-edit-1",
            newTotalAmount = BigDecimal("80.00"),
            source = editedSource
        )
        assertEquals(BigDecimal("50.00"), ledgerRepository.getVaultBalance("vault-1"))

        saga.revertPixEdit(
            previousSettlement = originalSettlement,
            appliedSource = editedSource,
            reversalOperationId = "rev-1"
        )
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        val ledgerCountAfterFirst = db.vaultLedgerDao().getEntriesForVault("vault-1").size
        val outboxCountAfterFirst = db.outboxDao().getPendingItems().size

        // Segunda chamada com o mesmo reversalOperationId não deve inserir nada nem alterar saldo
        saga.revertPixEdit(
            previousSettlement = originalSettlement,
            appliedSource = editedSource,
            reversalOperationId = "rev-1"
        )
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertEquals(ledgerCountAfterFirst, db.vaultLedgerDao().getEntriesForVault("vault-1").size)
        assertEquals(outboxCountAfterFirst, db.outboxDao().getPendingItems().size)
        val restored = settlementRepository.getByExpenseId("exp-idem-edit")!!
        assertEquals(SettlementStatus.CONFIRMADA, restored.status)
        assertEquals(BigDecimal("100.00"), restored.amount)
        assertEquals(BigDecimal("60.00"), restored.vaultAmount)
        assertEquals(BigDecimal("40.00"), restored.accountAmount)
    }

    @Test
    fun f_lancamentoNovoComFalhaDefinitivaContinuaEstornandoEMarcandoAbortada() = runTest {
        // Cálculo manual (não regressão):
        // Saldo inicial = 100.00
        // Lançamento NOVO de R$ 100.00 (60.00 caixinha + 40.00 conta) falha com HTTP 400
        // Caixinha estorna os 60.00 -> volta a 100.00 e settlement fica ABORTADA
        seedAccountAndVault("100.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.onPartNameChanged("Filtro de Ar")
        vm.onLifeKmChanged("10000")
        vm.onLastChangeKmChanged("50000")
        vm.onTotalAmountChanged("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("60.00"),
                accountAmount = BigDecimal("40.00")
            )
        )
        fakeExpenseApi.nextCreateError = httpError(400)

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(BigDecimal("100.00"), ledgerRepository.getVaultBalance("vault-1"))
        val settlements = db.expenseSettlementDao().observeAll(userId).first()
        assertEquals(1, settlements.size)
        assertEquals(SettlementStatus.ABORTADA.key, settlements.first().status)
    }
}
