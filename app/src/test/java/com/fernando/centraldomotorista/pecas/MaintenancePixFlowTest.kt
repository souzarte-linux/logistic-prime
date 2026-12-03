package com.fernando.centraldomotorista.pecas

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import org.junit.Assert.assertNull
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
import java.time.OffsetDateTime
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MaintenancePixFlowTest {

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

    private val userId = "usr-pix-flow-1"
    private val now = Instant.parse("2026-11-20T10:00:00Z")
    private lateinit var vmScope: CoroutineScope

    private class FakeExpenseApi : ExpenseApi {
        val expenses = linkedMapOf<String, ExpenseDto>()
        var createCount = 0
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
            if (expenses.containsKey(id)) {
                throw HttpException(
                    Response.error<List<ExpenseDto>>(
                        409,
                        """{"code":"23505","message":"duplicate key"}""".toResponseBody("application/json".toMediaType())
                    )
                )
            }
            createCount++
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

    private suspend fun seedAccountAndVault(balance: String = "60.00") {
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

    private fun PartMaintenanceViewModel.fillBasicForm(amount: String = "100.00") {
        onPartNameChanged("Óleo do Motor")
        onLifeKmChanged("1000")
        onLastChangeKmChanged("10000")
        onTotalAmountChanged(amount)
    }

    @Test
    fun pixDivididoGravaCaixinhaEContaSemDeixarCaixinhaNegativa() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = "vault-1",
                vaultAmount = BigDecimal("60.00"),
                accountAmount = BigDecimal("40.00")
            )
        )

        val done = CompletableDeferred<Unit>()
        var succeeded = false
        vm.savePartMaintenance {
            succeeded = true
            done.complete(Unit)
        }
        withContext(Dispatchers.Default) {
            withTimeout(5000) { done.await() }
        }
        awaitNotSaving(vm)

        assertTrue(succeeded)
        assertEquals(1, fakeExpenseApi.expenses.size)
        val expId = fakeExpenseApi.expenses.keys.first()
        val settlement = settlementRepository.getByExpenseId(expId)!!
        assertEquals(SettlementStatus.CONFIRMADA, settlement.status)
        assertEquals(BigDecimal("60.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("40.00"), settlement.accountAmount)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance("vault-1"))
    }

    @Test
    fun nenhumaCaixinhaGrava100PorCentoContaESemLinhaNaRazao() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource(
                accountId = "acc-1",
                vaultId = null,
                vaultAmount = BigDecimal("0.00"),
                accountAmount = BigDecimal("100.00")
            )
        )

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        val expId = fakeExpenseApi.expenses.keys.first()
        val settlement = settlementRepository.getByExpenseId(expId)!!
        assertEquals(SettlementStatus.CONFIRMADA, settlement.status)
        assertEquals(BigDecimal("0.00"), settlement.vaultAmount)
        assertEquals(BigDecimal("100.00"), settlement.accountAmount)
        assertTrue(db.vaultLedgerDao().getEntriesForVault("vault-1").isEmpty())
    }

    @Test
    fun pixSemOrigemComContaAtivaBloqueiaSalvamentoComUiTextRes() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPaymentMethodSelected("pix")

        vm.savePartMaintenance()
        awaitNotSaving(vm)

        val state = vm.uiState.value
        assertTrue(state.errorUiText is UiText.Res)
        assertTrue(fakeExpenseApi.expenses.isEmpty())
        assertTrue(db.vaultLedgerDao().getEntriesForVault("vault-1").isEmpty())
    }

    @Test
    fun cancelarPopUpDeixaOrigemNulaETrocarParaDinheiroZeraOrigem() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.onPaymentMethodSelected("pix")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("60.00"), BigDecimal("40.00"))
        )
        assertNotNull(vm.uiState.value.paymentSource)

        vm.onPixSourceCancelledByUser()
        assertEquals("pix", vm.uiState.value.paymentMethod)
        assertNull(vm.uiState.value.paymentSource)

        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("60.00"), BigDecimal("40.00"))
        )
        vm.onPaymentMethodSelected("dinheiro")
        assertEquals("dinheiro", vm.uiState.value.paymentMethod)
        assertNull(vm.uiState.value.paymentSource)
    }

    @Test
    fun edicaoValorMenorReduzPrimeiroAContaValorMaiorAcrescentaPeloR13EPixParaCartaoEstorna() = runTest {
        seedAccountAndVault("80.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("60.00"), BigDecimal("40.00"))
        )
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        // Saldo atual vault-1 = 20.00
        assertEquals(BigDecimal("20.00"), ledgerRepository.getVaultBalance("vault-1"))

        val partId = fakePartApi.parts.keys.first()
        val expId = fakeExpenseApi.expenses.keys.first()
        val savedPart = PartMaintenance(
            id = partId,
            userId = userId,
            partName = "Óleo do Motor",
            lifeKm = BigDecimal("1000"),
            lastChangeKm = BigDecimal("10000"),
            lastChangeAt = OffsetDateTime.now(),
            expenseId = expId
        )

        // Edição 100 -> 80: reduz conta 40 -> 20, mantém caixinha 60
        vm.setTestData(parts = listOf(savedPart))
        vm.startEditing(savedPart)
        awaitEditingLoaded(vm, "100.00")
        vm.onTotalAmountChanged("80.00")
        assertEquals(BigDecimal("60.00"), vm.uiState.value.paymentSource?.vaultAmount)
        assertEquals(BigDecimal("20.00"), vm.uiState.value.paymentSource?.accountAmount)
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        assertEquals(BigDecimal("20.00"), ledgerRepository.getVaultBalance("vault-1"))

        // Edição 80 -> 110: acréscimo de 30 usa saldo 20 da caixinha + 10 da conta => 80 caixinha + 30 conta
        vm.startEditing(savedPart)
        awaitEditingLoaded(vm, "80.00")
        vm.onTotalAmountChanged("110.00")
        assertEquals(BigDecimal("80.00"), vm.uiState.value.paymentSource?.vaultAmount)
        assertEquals(BigDecimal("30.00"), vm.uiState.value.paymentSource?.accountAmount)
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance("vault-1"))

        // Troca PIX -> Cartão: estorna 80.00 e marca settlement ABORTADA
        vm.startEditing(savedPart)
        awaitEditingLoaded(vm, "110.00")
        vm.onPaymentMethodSelected("cartao")
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        assertEquals(BigDecimal("80.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertEquals(SettlementStatus.ABORTADA, settlementRepository.getByExpenseId(expId)?.status)
    }

    @Test
    fun falhaDeRedeMantemPendenteEReenvioComMesmosIdsNaoDuplicaDespesaNemDebito() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("60.00"), BigDecimal("40.00"))
        )

        fakeExpenseApi.nextCreateError = IOException("Sem internet")
        vm.savePartMaintenance()
        awaitNotSaving(vm)

        val stateAfterFail = vm.uiState.value
        assertTrue(stateAfterFail.errorUiText is UiText.Res)
        val pendingExpId = stateAfterFail.pendingExpenseId!!
        assertEquals(SettlementStatus.PENDENTE_DESPESA, settlementRepository.getByExpenseId(pendingExpId)?.status)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance("vault-1"))

        // Reenvio com os mesmos IDs agora tem sucesso
        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(1, fakeExpenseApi.createCount)
        assertEquals(SettlementStatus.CONFIRMADA, settlementRepository.getByExpenseId(pendingExpId)?.status)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertEquals(1, db.vaultLedgerDao().getEntriesForVault("vault-1").size)
    }

    @Test
    fun falhaAoSalvarPecaNaoDeixaDebitoOrfao() = runTest {
        seedAccountAndVault("60.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("60.00"), BigDecimal("40.00"))
        )

        fakePartApi.failOnSave = true
        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertTrue(vm.uiState.value.errorUiText is UiText.Res)
        assertEquals(BigDecimal("60.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertTrue(fakeExpenseApi.expenses.isEmpty())
    }

    @Test
    fun saldoMudouEntreSheetESalvarReabrePopupSemGravar() = runTest {
        seedAccountAndVault("100.00")
        val vm = createVm()
        vm.refreshCostCenterSources()
        vm.fillBasicForm("100.00")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("100.00"), BigDecimal("0.00"))
        )

        // Retira 50 da caixinha antes de salvar
        ledgerRepository.retirar("vault-1", BigDecimal("50.00"), operationId = "op-out")
        assertEquals(BigDecimal("50.00"), ledgerRepository.getVaultBalance("vault-1"))

        val triggerBefore = vm.uiState.value.reopenPixSheetTrigger
        vm.savePartMaintenance()
        awaitNotSaving(vm)

        assertEquals(triggerBefore + 1, vm.uiState.value.reopenPixSheetTrigger)
        assertTrue(vm.uiState.value.errorUiText is UiText.Res)
        assertTrue(fakeExpenseApi.expenses.isEmpty())
    }

    @Test
    fun semContaAtivaPixSalvaComoHojeEExcluirManutencaoEstornaCaixinha() = runTest {
        // 1. Sem conta ativa: salva PIX sem settlement
        val vm = createVm()
        vm.fillBasicForm("100.00")
        vm.onPaymentMethodSelected("pix")
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        assertEquals(1, fakeExpenseApi.expenses.size)
        val noAccountExpId = fakeExpenseApi.expenses.keys.first()
        assertNull(settlementRepository.getByExpenseId(noAccountExpId))

        // 2. Com conta e caixinha: salva e depois exclui -> gancho da F2 estorna
        seedAccountAndVault("100.00")
        vm.refreshCostCenterSources()
        vm.fillBasicForm("75.00")
        vm.onPartNameChanged("Pastilha")
        vm.onPixSourceConfirmed(
            PaymentSource("acc-1", "vault-1", BigDecimal("75.00"), BigDecimal("0.00"))
        )
        vm.savePartMaintenance()
        awaitNotSaving(vm)
        assertEquals(BigDecimal("25.00"), ledgerRepository.getVaultBalance("vault-1"))

        val partToDeleteId = fakePartApi.parts.values.first { it.partName == "Pastilha" }.id!!
        val expToDeleteId = fakePartApi.parts[partToDeleteId]!!.expenseId!!
        vm.setTestData(
            parts = listOf(
                PartMaintenance(
                    id = partToDeleteId,
                    userId = userId,
                    partName = "Pastilha",
                    lifeKm = BigDecimal("1000"),
                    lastChangeKm = BigDecimal("10000"),
                    lastChangeAt = OffsetDateTime.now(),
                    expenseId = expToDeleteId
                )
            )
        )
        val deleteDone = CompletableDeferred<Unit>()
        vm.deletePartMaintenance(partToDeleteId) {
            deleteDone.complete(Unit)
        }
        withContext(Dispatchers.Default) {
            withTimeout(5000) { deleteDone.await() }
        }
        awaitNotSaving(vm)

        assertEquals(BigDecimal("100.00"), ledgerRepository.getVaultBalance("vault-1"))
        assertEquals(SettlementStatus.ABORTADA, settlementRepository.getByExpenseId(expToDeleteId)?.status)
    }
}
