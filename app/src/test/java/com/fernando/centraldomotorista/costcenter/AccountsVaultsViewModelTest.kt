package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.local.entity.OutboxEntity
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.LedgerEntryType
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.sync.SyncEngine
import com.fernando.centraldomotorista.ui.screens.costcenter.AccountsVaultsViewModel
import com.fernando.centraldomotorista.ui.screens.costcenter.ActionOutcome
import com.fernando.centraldomotorista.ui.screens.costcenter.SyncChipStatus
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AccountsVaultsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var userSession: FakeUserSession
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var settingsRepository: CostCenterSettingsRepository
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var viewModel: AccountsVaultsViewModel

    private val userId = "usr-vm-test-1"
    private var vmSequence = 0
    private val createdViewModels = mutableListOf<AccountsVaultsViewModel>()

    @Before
    fun setup() {
        createdViewModels.clear()
        context = ApplicationProvider.getApplicationContext()
        dbExecutor = Executors.newSingleThreadExecutor()
        db = createInMemoryCostCenterDb(
            context = context,
            queryExecutor = dbExecutor,
            transactionExecutor = dbExecutor
        )
        db.openHelper.writableDatabase
        userSession = FakeUserSession(userId)
        val dbProvider = FakeLocalDatabaseProvider(db)
        val syncScheduler = createTestSyncScheduler(context)

        bankAccountRepository = BankAccountRepository(dbProvider, userSession, syncScheduler)
        vaultRepository = VaultRepository(dbProvider, userSession, syncScheduler)
        ledgerRepository = LedgerRepository(dbProvider, userSession, syncScheduler)
        settingsRepository = CostCenterSettingsRepository(dbProvider, userSession, syncScheduler)
        viewModelStore = ViewModelStore()

        viewModel = createViewModel(
            session = userSession,
            dbProvider = dbProvider,
            syncScheduler = syncScheduler
        )
    }

    @After
    fun tearDown() {
        if (::viewModelStore.isInitialized) {
            runCatching { viewModelStore.clear() }
        }
        if (::dbExecutor.isInitialized) {
            runCatching {
                dbExecutor.shutdown()
                if (!dbExecutor.awaitTermination(2, TimeUnit.SECONDS)) {
                    dbExecutor.shutdownNow()
                    dbExecutor.awaitTermination(2, TimeUnit.SECONDS)
                }
            }
        }
        if (::db.isInitialized) {
            runCatching { db.close() }
        }

        val viewModelsToVerify = createdViewModels.toList()
        createdViewModels.clear()
        viewModelsToVerify.forEach { vm ->
            val job = vm.viewModelScope.coroutineContext[Job]
            assertNotNull("viewModelScope deve possuir Job associado", job)
            assertFalse(
                "viewModelScope ainda está ativo após tearDown (viewModelStore.clear() faltando?)",
                job!!.isActive
            )
            assertTrue(
                "viewModelScope deve estar cancelado após tearDown",
                job.isCancelled
            )
        }
        if (::dbExecutor.isInitialized) {
            assertTrue(
                "dbExecutor deve estar encerrado (isShutdown) após tearDown",
                dbExecutor.isShutdown
            )
            assertTrue(
                "dbExecutor deve estar terminado (isTerminated) após tearDown",
                dbExecutor.isTerminated
            )
        }
    }

    private fun createViewModel(
        session: UserSession = userSession,
        dbProvider: FakeLocalDatabaseProvider = FakeLocalDatabaseProvider(db),
        syncScheduler: com.fernando.centraldomotorista.sync.SyncScheduler = createTestSyncScheduler(context)
    ): AccountsVaultsViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AccountsVaultsViewModel(
                    bankAccountRepository = bankAccountRepository,
                    vaultRepository = vaultRepository,
                    ledgerRepository = ledgerRepository,
                    settingsRepository = settingsRepository,
                    localDatabaseProvider = dbProvider,
                    userSession = session,
                    syncScheduler = syncScheduler
                ) as T
            }
        }
        vmSequence += 1
        val vm = ViewModelProvider(viewModelStore, factory)["vm-$vmSequence", AccountsVaultsViewModel::class.java]
        createdViewModels.add(vm)
        return vm
    }

    @Test
    fun `conta sem apelido e rejeitada`() = runTest(mainDispatcherRule.testDispatcher) {
        val outcome = viewModel.saveAccount(
            existing = null,
            name = "   ",
            institution = "Nubank",
            agency = null,
            lastDigits = "1234",
            accountType = AccountType.CORRENTE,
            informedBalance = null
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_account_name_required),
            (outcome as ActionOutcome.Error).message
        )
        assertEquals(0, viewModel.uiState.value.accounts.size)
    }

    @Test
    fun `conta com mais de 6 digitos e rejeitada`() = runTest(mainDispatcherRule.testDispatcher) {
        val outcome = viewModel.saveAccount(
            existing = null,
            name = "Nubank",
            institution = "Nubank",
            agency = "0001",
            lastDigits = "1234567",
            accountType = AccountType.CORRENTE,
            informedBalance = null
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_account_digits_max),
            (outcome as ActionOutcome.Error).message
        )
        assertEquals(0, viewModel.uiState.value.accounts.size)
    }

    @Test
    fun `so uma caixinha de desgaste por vez`() = runTest(mainDispatcherRule.testDispatcher) {
        val r1 = viewModel.saveVault(
            existing = null,
            accountId = null,
            name = "Manutenção 1",
            purpose = VaultPurpose.MANUTENCAO,
            initialBalance = BigDecimal("100.00"),
            goalAmount = null,
            isMaintenanceVault = true
        )
        assertTrue(r1 is ActionOutcome.Success)
        val state1 = viewModel.uiState.first { state ->
            state.vaults.any { it.name == "Manutenção 1" } && state.maintenanceVaultId != null
        }
        val vault1 = state1.vaults.first { it.name == "Manutenção 1" }
        assertEquals(vault1.id, state1.maintenanceVaultId)

        val r2 = viewModel.saveVault(
            existing = null,
            accountId = null,
            name = "Manutenção 2",
            purpose = VaultPurpose.MANUTENCAO,
            initialBalance = BigDecimal("50.00"),
            goalAmount = null,
            isMaintenanceVault = true
        )
        assertTrue(r2 is ActionOutcome.Success)
        val state2 = viewModel.uiState.first { state ->
            val v2 = state.vaults.find { it.name == "Manutenção 2" }
            v2 != null && state.maintenanceVaultId == v2.id
        }
        val vault2 = state2.vaults.first { it.name == "Manutenção 2" }

        assertEquals(vault2.id, state2.maintenanceVaultId)
        assertEquals(vault2.id, db.costCenterSettingsDao().getByUserId(userId)?.maintenanceVaultId)
    }

    @Test
    fun `transferencia para a mesma caixinha e rejeitada`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.saveVault(
            existing = null,
            accountId = null,
            name = "Reserva",
            purpose = VaultPurpose.EMERGENCIA,
            initialBalance = BigDecimal("200.00"),
            goalAmount = null,
            isMaintenanceVault = false
        )
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()

        val outcome = viewModel.transferir(
            fromVaultId = vault.id,
            toVaultId = vault.id,
            amount = BigDecimal("50.00"),
            note = null,
            operationId = "op-same-vault"
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_transfer_same_vault),
            (outcome as ActionOutcome.Error).message
        )
    }

    @Test
    fun `ajuste saldo 105 para 100 grava menos 5 e diferenca zero nao grava`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.saveVault(
            existing = null,
            accountId = null,
            name = "Impostos",
            purpose = VaultPurpose.IMPOSTOS,
            initialBalance = BigDecimal("105.00"),
            goalAmount = null,
            isMaintenanceVault = false
        )
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()

        // Diferença zero => "Saldo já está correto", sem gravar
        val noOp = viewModel.ajustarSaldo(
            vaultId = vault.id,
            targetBalance = BigDecimal("105.00"),
            note = null,
            operationId = "op-adj-noop"
        )
        assertTrue(noOp is ActionOutcome.NoChange)
        assertEquals(
            UiText.Res(R.string.vm_adjust_no_change),
            (noOp as ActionOutcome.NoChange).message
        )
        assertEquals(0, db.vaultLedgerDao().getEntriesForVault(vault.id).size)

        // Ajuste 105,00 -> 100,00 grava -5,00
        val adj = viewModel.ajustarSaldo(
            vaultId = vault.id,
            targetBalance = BigDecimal("100.00"),
            note = "Conferência manual",
            operationId = "op-adj-1"
        )
        assertTrue(adj is ActionOutcome.Success)
        val entries = db.vaultLedgerDao().getEntriesForVault(vault.id)
        assertEquals(1, entries.size)
        assertEquals(LedgerEntryType.AJUSTE.key, entries.first().entryType)
        assertEquals(0, BigDecimal("-5.00").compareTo(entries.first().amount))
        val updatedState = viewModel.uiState.first { state ->
            state.balancesByVaultId[vault.id]?.compareTo(BigDecimal("100.00")) == 0
        }
        assertEquals(0, BigDecimal("100.00").compareTo(updatedState.balancesByVaultId[vault.id]))
    }

    @Test
    fun `retirada acima do saldo e rejeitada com mensagem do saldo maximo`() = runTest(mainDispatcherRule.testDispatcher) {
        val balance = BigDecimal("80.00")
        viewModel.saveVault(
            existing = null,
            accountId = null,
            name = "Seguro",
            purpose = VaultPurpose.SEGURO,
            initialBalance = balance,
            goalAmount = null,
            isMaintenanceVault = false
        )
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()

        val outcome = viewModel.retirar(
            vaultId = vault.id,
            amount = BigDecimal("80.01"),
            note = null,
            operationId = "op-ret-over"
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_withdraw_max_balance, balance.formatCurrency()),
            (outcome as ActionOutcome.Error).message
        )
        assertEquals(0, db.vaultLedgerDao().getEntriesForVault(vault.id).size)
    }

    @Test
    fun `transferencia acima do saldo e rejeitada`() = runTest(mainDispatcherRule.testDispatcher) {
        val balance = BigDecimal("40.00")
        viewModel.saveVault(null, null, "Origem", VaultPurpose.OUTRO, balance, null, false)
        viewModel.saveVault(null, null, "Destino", VaultPurpose.OUTRO, BigDecimal.ZERO, null, false)
        val state = viewModel.uiState.first { s ->
            s.vaults.any { it.name == "Origem" } && s.vaults.any { it.name == "Destino" }
        }
        val origem = state.vaults.first { it.name == "Origem" }
        val destino = state.vaults.first { it.name == "Destino" }

        val outcome = viewModel.transferir(
            fromVaultId = origem.id,
            toVaultId = destino.id,
            amount = BigDecimal("41.00"),
            note = null,
            operationId = "op-transf-over"
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_withdraw_max_balance, balance.formatCurrency()),
            (outcome as ActionOutcome.Error).message
        )
    }

    @Test
    fun `ajuste para saldo negativo e rejeitado`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.saveVault(null, null, "Garagem", VaultPurpose.GARAGEM, BigDecimal("50.00"), null, false)
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()

        val outcome = viewModel.ajustarSaldo(
            vaultId = vault.id,
            targetBalance = BigDecimal("-1.00"),
            note = null,
            operationId = "op-adj-neg"
        )

        assertTrue(outcome is ActionOutcome.Error)
        assertEquals(
            UiText.Res(R.string.vm_error_adjust_negative),
            (outcome as ActionOutcome.Error).message
        )
    }

    @Test
    fun `arquivar em vez de excluir quando ha referencia`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.saveAccount(null, "Conta Ref", "Inter", null, "4321", AccountType.CORRENTE, null)
        val account = viewModel.uiState.first { it.accounts.isNotEmpty() }.accounts.first()

        // Cria caixinha vinculada à conta e faz um aporte (gera referência na caixinha e na conta)
        viewModel.saveVault(null, account.id, "Caixinha Ref", VaultPurpose.OUTRO, BigDecimal.ZERO, null, false)
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()
        viewModel.aportar(vault.id, BigDecimal("25.00"), null, "op-ref-1")

        // Arquivar caixinha com lançamento na razão => active = false, deletedAt = null
        viewModel.archiveVault(vault.id)
        val archivedVault = db.vaultDao().getById(vault.id)
        assertNotNull(archivedVault)
        assertEquals(false, archivedVault!!.active)
        assertNull(archivedVault.deletedAt)

        // Arquivar conta referenciada pela caixinha => active = false, deletedAt = null
        viewModel.archiveAccount(account.id)
        val archivedAccount = db.bankAccountDao().getById(account.id)
        assertNotNull(archivedAccount)
        assertEquals(false, archivedAccount!!.active)
        assertNull(archivedAccount.deletedAt)
    }

    @Test
    fun `reenvio com o mesmo operationId nao duplica`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.saveVault(null, null, "Óleo", VaultPurpose.MANUTENCAO, BigDecimal.ZERO, null, false)
        val vault = viewModel.uiState.first { it.vaults.isNotEmpty() }.vaults.first()

        val sameOperationId = "op-idempotent-123"
        val first = viewModel.aportar(vault.id, BigDecimal("30.00"), "Aporte 1", sameOperationId)
        val second = viewModel.aportar(vault.id, BigDecimal("30.00"), "Aporte 1", sameOperationId)

        assertTrue(first is ActionOutcome.Success)
        assertTrue(second is ActionOutcome.Success)
        assertEquals(1, db.vaultLedgerDao().getEntriesForVault(vault.id).size)
        val updatedState = viewModel.uiState.first { state ->
            state.balancesByVaultId[vault.id]?.compareTo(BigDecimal("30.00")) == 0
        }
        assertEquals(0, BigDecimal("30.00").compareTo(updatedState.balancesByVaultId[vault.id]))
    }

    @Test
    fun `chip de sync reflete o outbox`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.uiState.map { it.syncStatus }.distinctUntilChanged().test {
            val initial = awaitItem()
            assertEquals(SyncChipStatus.Synced, initial)

            // Uma escrita cria item pendente no outbox
            viewModel.saveAccount(null, "Conta Sync", null, null, null, null, null)
            val pendingStatus = awaitItem()
            assertTrue(pendingStatus is SyncChipStatus.Pending)
            assertEquals(1, (pendingStatus as SyncChipStatus.Pending).count)

            // Simula falha no outbox
            val outboxItem = db.outboxDao().getAll().first()
            db.outboxDao().updateAttempts(outboxItem.id, attempts = 8, lastError = "Erro de rede", lastAttemptAt = 1000L)
            val failedStatus = awaitItem()
            assertTrue(failedStatus is SyncChipStatus.Failed)
            assertEquals(1, (failedStatus as SyncChipStatus.Failed).count)

            // Limpa outbox -> volta para Synced
            db.outboxDao().clear()
            val syncedStatus = awaitItem()
            assertEquals(SyncChipStatus.Synced, syncedStatus)
        }
    }

    @Test
    fun `atualizacao do banco preserva snackbarMessage e syncStatus`() = runTest(mainDispatcherRule.testDispatcher) {
        val localVm = createViewModel()

        // Dispara uma gravação via ViewModel (que atualiza snackbarMessage e enfileira no outbox -> Pending(1))
        localVm.saveVault(
            existing = null,
            accountId = null,
            name = "Caixinha Concorrente",
            purpose = VaultPurpose.OUTRO,
            initialBalance = BigDecimal("10.00"),
            goalAmount = null,
            isMaintenanceVault = false
        )
        val state = localVm.uiState.first {
            it.snackbarMessage != null && it.syncStatus is SyncChipStatus.Pending
        }

        assertNotNull(state.snackbarMessage)
        assertTrue(state.syncStatus is SyncChipStatus.Pending)
        assertEquals(1, (state.syncStatus as SyncChipStatus.Pending).count)
    }

    @Test
    fun `falha transitoria no outbox conta como Pending e so MAX_ATTEMPTS vira Failed`() = runTest(mainDispatcherRule.testDispatcher) {
        viewModel.uiState.map { it.syncStatus }.distinctUntilChanged().test {
            assertEquals(SyncChipStatus.Synced, awaitItem())

            val transientItem = OutboxEntity(
                id = "out-transient-1",
                tableName = "bank_accounts",
                rowId = "acc-1",
                operation = "UPSERT",
                payloadJson = "{}",
                attempts = 1,
                lastError = "Timeout temporário",
                lastAttemptAt = 1000L,
                createdAt = 1000L
            )
            db.outboxDao().insert(transientItem)

            assertEquals(SyncChipStatus.Pending(1), awaitItem())

            // Atualiza para MAX_ATTEMPTS -> vira Failed
            db.outboxDao().updateAttempts(
                id = transientItem.id,
                attempts = SyncEngine.MAX_ATTEMPTS,
                lastError = "Erro permanente",
                lastAttemptAt = 2000L
            )
            assertEquals(SyncChipStatus.Failed(1), awaitItem())
        }
    }

    @Test
    fun `retrySync zera apenas item permanente e mantem item transitorio intacto`() = runTest(mainDispatcherRule.testDispatcher) {
        val transientItem = OutboxEntity(
            id = "out-transient-keep",
            tableName = "bank_accounts",
            rowId = "acc-t",
            operation = "UPSERT",
            payloadJson = "{}",
            attempts = 1,
            lastError = "Erro transitório",
            lastAttemptAt = 1000L,
            createdAt = 1000L
        )
        val permanentItem = OutboxEntity(
            id = "out-permanent-reset",
            tableName = "vaults",
            rowId = "v-p",
            operation = "UPSERT",
            payloadJson = "{}",
            attempts = SyncEngine.MAX_ATTEMPTS,
            lastError = "Erro permanente",
            lastAttemptAt = 2000L,
            createdAt = 2000L
        )
        db.outboxDao().insertAll(listOf(transientItem, permanentItem))

        viewModel.retrySync()

        val afterTransient = db.outboxDao().getById(transientItem.id)
        val afterPermanent = db.outboxDao().getById(permanentItem.id)

        assertNotNull(afterTransient)
        assertEquals(1, afterTransient!!.attempts)
        assertEquals("Erro transitório", afterTransient.lastError)
        assertEquals(1000L, afterTransient.lastAttemptAt)

        assertNotNull(afterPermanent)
        assertEquals(0, afterPermanent!!.attempts)
        assertNull(afterPermanent.lastError)
        assertNull(afterPermanent.lastAttemptAt)
    }

    @Test
    fun `erro no fluxo de sync emite Unknown`() = runTest(mainDispatcherRule.testDispatcher) {
        val throwingSession = object : UserSession {
            override val userIdFlow: Flow<String?> = flow {
                throw IllegalStateException("Falha ao ler sessão")
            }

            override fun currentUserId(): String? = null
        }
        val vm = createViewModel(session = throwingSession)

        // Risco latente mitigado: leitura de .value apos createViewModel (que dispara viewModelScope.launch)
        // substituida por first { } sem enfraquecer a assercao.
        val state = vm.uiState.first { it.syncStatus == SyncChipStatus.Unknown }
        assertEquals(SyncChipStatus.Unknown, state.syncStatus)
    }

    @Test
    fun `contrato da rota de aporte parseCurrency aceita ponto e virgula`() {
        assertEquals(0, BigDecimal("4.20").compareTo(parseCurrency("4.20")))
        assertEquals(0, BigDecimal("4.20").compareTo(parseCurrency("4,20")))
        assertEquals(0, BigDecimal("1234.56").compareTo(parseCurrency("1.234,56")))
    }
}
