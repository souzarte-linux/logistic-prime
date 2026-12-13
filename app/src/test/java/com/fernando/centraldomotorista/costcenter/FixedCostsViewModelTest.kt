package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostRepository
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostSeeder
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostTemplateRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.FixedCostsViewModel
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.google.gson.Gson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FixedCostsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var fixedCostRepository: FixedCostRepository
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var viewModel: FixedCostsViewModel

    private val userId = "usr-fc-vm-1"
    private val fixedToday = LocalDate.of(2026, 6, 15)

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
        fixedCostRepository = FixedCostRepository(dbProvider, session, ledgerRepository, syncScheduler)
        val templateRepo = FixedCostTemplateRepository(context)
        val seeder = FixedCostSeeder(dbProvider, session, templateRepo, syncScheduler)
        val settingsRepo = CostCenterSettingsRepository(dbProvider, session, syncScheduler)

        viewModelStore = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FixedCostsViewModel(
                    fixedCostRepository = fixedCostRepository,
                    fixedCostSeeder = seeder,
                    templateRepository = templateRepo,
                    bankAccountRepository = bankAccountRepository,
                    vaultRepository = vaultRepository,
                    settingsRepository = settingsRepo,
                    userSession = session
                ).apply {
                    todayProvider = { fixedToday }
                } as T
            }
        }
        viewModel = ViewModelProvider(viewModelStore, factory)["fc_vm", FixedCostsViewModel::class.java]
    }

    @After
    fun tearDown() {
        runCatching { viewModelStore.clear() }
        runCatching {
            dbExecutor.shutdown()
            dbExecutor.awaitTermination(2, TimeUnit.SECONDS)
        }
        runCatching { db.close() }
    }

    private suspend fun awaitLoadedState() =
        viewModel.uiState.first { !it.isLoading && it.items.isNotEmpty() }

    @Test
    fun `itens sem valor nao entram nos totais e valor menor ou igual a zero e rejeitado`() = runTest {
        val state = awaitLoadedState()
        assertEquals(BigDecimal("0.00"), state.monthlyEquivalentTotal)
        assertEquals(BigDecimal("0.00"), state.dailyQuotaTotal)
        assertTrue(state.pendingValueCount > 0)

        val internet = state.items.first { it.cost.catalogKey == "internet" }
        var called = false
        viewModel.saveValue(
            cost = internet.cost,
            versions = internet.versions,
            amount = BigDecimal.ZERO,
            periodicity = FixedCostPeriodicity.MENSAL,
            dueDay = 10,
            dueMonth = null,
            effectiveFrom = fixedToday,
            vaultId = null,
            isCorrection = false,
            versionIdToCorrect = null,
            onSuccess = { called = true }
        )
        assertEquals(false, called)
        assertNotNull(viewModel.uiState.value.actionError)
    }

    @Test
    fun `due_month ausente em anual e rejeitado`() = runTest {
        val state = awaitLoadedState()
        val ipva = state.items.first { it.cost.catalogKey == "ipva" }
        var called = false
        viewModel.saveValue(
            cost = ipva.cost,
            versions = ipva.versions,
            amount = BigDecimal("600.00"),
            periodicity = FixedCostPeriodicity.ANUAL,
            dueDay = 15,
            dueMonth = null,
            effectiveFrom = fixedToday,
            vaultId = null,
            isCorrection = false,
            versionIdToCorrect = null,
            onSuccess = { called = true }
        )
        assertEquals(false, called)
        assertNotNull(viewModel.uiState.value.actionError)
    }

    @Test
    fun `informar valor cria start_date e v1, alterar cria v2 e corrigir edita v2`() = runTest {
        val state = awaitLoadedState()
        val internet = state.items.first { it.cost.catalogKey == "internet" }

        var saved1 = false
        viewModel.saveValue(
            cost = internet.cost,
            versions = internet.versions,
            amount = BigDecimal("120.00"),
            periodicity = FixedCostPeriodicity.MENSAL,
            dueDay = 10,
            dueMonth = null,
            effectiveFrom = LocalDate.of(2026, 6, 1),
            vaultId = null,
            isCorrection = false,
            versionIdToCorrect = null,
            onSuccess = { saved1 = true }
        )
        val after1 = viewModel.uiState.first {
            it.items.first { item -> item.cost.id == internet.cost.id }.currentVersion != null
        }
        assertTrue(saved1)
        val item1 = after1.items.first { it.cost.id == internet.cost.id }
        assertEquals(LocalDate.of(2026, 6, 1), item1.cost.startDate)
        assertEquals(1, item1.versions.size)
        assertEquals(BigDecimal("120.00"), item1.currentVersion?.amount)
        assertEquals(BigDecimal("120.00"), after1.monthlyEquivalentTotal)
        assertEquals(BigDecimal("4.00"), after1.dailyQuotaTotal)

        // Alterar valor cria versão 2
        viewModel.saveValue(
            cost = item1.cost,
            versions = item1.versions,
            amount = BigDecimal("150.00"),
            periodicity = FixedCostPeriodicity.MENSAL,
            dueDay = 10,
            dueMonth = null,
            effectiveFrom = fixedToday,
            vaultId = null,
            isCorrection = false,
            versionIdToCorrect = item1.currentVersion?.id,
            onSuccess = {}
        )
        val after2 = viewModel.uiState.first {
            it.items.first { item -> item.cost.id == internet.cost.id }.versions.size == 2
        }
        val item2 = after2.items.first { it.cost.id == internet.cost.id }
        assertEquals(BigDecimal("150.00"), item2.currentVersion?.amount)
        assertEquals(BigDecimal("120.00"), item2.versions.minBy { it.effectiveFrom }.amount)

        // Corrigir valor atual edita versão vigente (mantém 2 versões)
        viewModel.saveValue(
            cost = item2.cost,
            versions = item2.versions,
            amount = BigDecimal("145.00"),
            periodicity = FixedCostPeriodicity.MENSAL,
            dueDay = 10,
            dueMonth = null,
            effectiveFrom = fixedToday,
            vaultId = null,
            isCorrection = true,
            versionIdToCorrect = item2.currentVersion?.id,
            onSuccess = {}
        )
        val after3 = viewModel.uiState.first {
            it.items.first { item -> item.cost.id == internet.cost.id }.currentVersion?.amount == BigDecimal("145.00")
        }
        val item3 = after3.items.first { it.cost.id == internet.cost.id }
        assertEquals(2, item3.versions.size)
    }

    @Test
    fun `excluir pre-cadastrado grava em dismissed_seed_keys`() = runTest {
        val state = awaitLoadedState()
        val rastreador = state.items.first { it.cost.catalogKey == "rastreador" }
        viewModel.deleteFixedCost(rastreador.cost)

        val updated = viewModel.uiState.first { s -> s.items.none { it.cost.id == rastreador.cost.id } }
        assertTrue(updated.items.none { it.cost.id == rastreador.cost.id })
        val settings = db.costCenterSettingsDao().getByUserId(userId)!!.toDomain()
        assertTrue("rastreador" in settings.dismissedSeedKeys)
    }

    @Test
    fun `pagamento dividido debita caixinha ate zero, rejeita duplicata e nao fica negativo`() = runTest {
        val now = Instant.now()
        val account = bankAccountRepository.save(
            BankAccount(
                id = UUID.randomUUID().toString(),
                userId = userId,
                name = "Nubank",
                institution = "Nu",
                agency = null,
                accountLastDigits = "1234",
                accountType = AccountType.CORRENTE,
                informedBalance = null,
                createdAt = now,
                updatedAt = now
            )
        )
        val vault = vaultRepository.save(
            Vault(
                id = UUID.randomUUID().toString(),
                userId = userId,
                accountId = account.id,
                name = "Custos Fixos",
                purpose = VaultPurpose.CUSTOS_FIXOS,
                goalAmount = null,
                initialBalance = BigDecimal("60.00"),
                trackingStartDate = fixedToday,
                createdAt = now,
                updatedAt = now
            )
        )

        val state = awaitLoadedState()
        val internet = state.items.first { it.cost.catalogKey == "internet" }
        viewModel.saveValue(
            cost = internet.cost,
            versions = internet.versions,
            amount = BigDecimal("100.00"),
            periodicity = FixedCostPeriodicity.MENSAL,
            dueDay = 15,
            dueMonth = null,
            effectiveFrom = fixedToday,
            vaultId = vault.id,
            isCorrection = false,
            versionIdToCorrect = null,
            onSuccess = {}
        )
        val readyState = viewModel.uiState.first {
            it.items.first { i -> i.cost.id == internet.cost.id }.currentVersion != null
        }
        val readyItem = readyState.items.first { it.cost.id == internet.cost.id }

        val competence = LocalDate.of(2026, 6, 15)
        var paidOk = false
        viewModel.payFixedCost(
            item = readyItem,
            competenceDate = competence,
            amount = BigDecimal("100.00"),
            paidAt = Instant.now(),
            paymentSource = PaymentSource(
                accountId = account.id,
                vaultId = vault.id,
                vaultAmount = BigDecimal("60.00"),
                accountAmount = BigDecimal("40.00")
            ),
            operationId = UUID.randomUUID().toString(),
            notes = null,
            onSuccess = { paidOk = true }
        )
        val afterPay = viewModel.uiState.first {
            it.items.first { i -> i.cost.id == internet.cost.id }.payments.isNotEmpty()
        }
        assertTrue(paidOk)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance(vault.id))
        val savedPayment = afterPay.items.first { it.cost.id == internet.cost.id }.payments.first()
        assertEquals(BigDecimal("60.00"), savedPayment.vaultAmount)
        assertEquals(BigDecimal("40.00"), savedPayment.accountAmount)

        // Competência duplicada rejeitada
        var duplicateOk = false
        viewModel.payFixedCost(
            item = afterPay.items.first { it.cost.id == internet.cost.id },
            competenceDate = competence,
            amount = BigDecimal("100.00"),
            paidAt = Instant.now(),
            paymentSource = PaymentSource(
                accountId = account.id,
                vaultId = null,
                vaultAmount = BigDecimal.ZERO,
                accountAmount = BigDecimal("100.00")
            ),
            operationId = UUID.randomUUID().toString(),
            notes = null,
            onSuccess = { duplicateOk = true }
        )
        val afterDup = viewModel.uiState.first { !it.isSaving && it.actionError != null }
        assertEquals(false, duplicateOk)
        assertNotNull(afterDup.actionError)

        // Tentativa de debitar caixinha acima do saldo (0.00) rejeitada
        var overBalanceOk = false
        viewModel.clearActionError()
        viewModel.payFixedCost(
            item = afterPay.items.first { it.cost.id == internet.cost.id },
            competenceDate = LocalDate.of(2026, 7, 15),
            amount = BigDecimal("100.00"),
            paidAt = Instant.now(),
            paymentSource = PaymentSource(
                accountId = account.id,
                vaultId = vault.id,
                vaultAmount = BigDecimal("10.00"),
                accountAmount = BigDecimal("90.00")
            ),
            operationId = UUID.randomUUID().toString(),
            notes = null,
            onSuccess = { overBalanceOk = true }
        )
        val afterOver = viewModel.uiState.first { !it.isSaving && it.actionError != null }
        assertEquals(false, overBalanceOk)
        assertNotNull(afterOver.actionError)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance(vault.id))
    }
}
