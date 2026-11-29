package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.screens.costcenter.AccountsVaultsViewModel
import com.fernando.centraldomotorista.ui.screens.costcenter.ActionOutcome
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.resolve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AccountsVaultsViewModelErrorTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFailingViewModel(
        dbProvider: LocalDatabaseProvider = FailingLocalDatabaseProvider()
    ): AccountsVaultsViewModel {
        val userSession = FakeUserSession("usr-err-1")
        val syncScheduler = createTestSyncScheduler(context)
        return AccountsVaultsViewModel(
            bankAccountRepository = BankAccountRepository(dbProvider, userSession, syncScheduler),
            vaultRepository = VaultRepository(dbProvider, userSession, syncScheduler),
            ledgerRepository = LedgerRepository(dbProvider, userSession, syncScheduler),
            settingsRepository = CostCenterSettingsRepository(dbProvider, userSession, syncScheduler),
            localDatabaseProvider = dbProvider,
            userSession = userSession,
            syncScheduler = syncScheduler
        )
    }

    private fun assertGenericError(
        outcome: ActionOutcome,
        expectedResId: Int,
        viewModel: AccountsVaultsViewModel
    ) {
        assertTrue("Esperava ActionOutcome.Error, recebeu $outcome", outcome is ActionOutcome.Error)
        val message = (outcome as ActionOutcome.Error).message
        assertFalse("Mensagem não pode ser UiText.Raw", message is UiText.Raw)
        assertEquals(UiText.Res(expectedResId), message)
        assertFalse(
            "Mensagem não pode vazar detalhe técnico SQLITE",
            message.resolve(context).contains("SQLITE", ignoreCase = true)
        )
        assertFalse(viewModel.uiState.value.isSubmitting)
    }

    @Test
    fun `saveAccount falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.saveAccount(
            existing = null,
            name = "Nubank",
            institution = "Nu Pagamentos",
            agency = "0001",
            lastDigits = "1234",
            accountType = AccountType.CORRENTE,
            informedBalance = BigDecimal("100.00")
        )
        assertGenericError(outcome, R.string.vm_error_save_account, vm)
    }

    @Test
    fun `archiveAccount falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.archiveAccount("acc-1")
        assertGenericError(outcome, R.string.vm_error_archive_account, vm)
    }

    @Test
    fun `saveVault falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.saveVault(
            existing = null,
            accountId = "acc-1",
            name = "Reserva Pneus",
            purpose = VaultPurpose.MANUTENCAO,
            initialBalance = BigDecimal("50.00"),
            goalAmount = BigDecimal("500.00"),
            isMaintenanceVault = true
        )
        assertGenericError(outcome, R.string.vm_error_save_vault, vm)
    }

    @Test
    fun `archiveVault falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.archiveVault("vault-1")
        assertGenericError(outcome, R.string.vm_error_archive_vault, vm)
    }

    @Test
    fun `aportar falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.aportar(
            vaultId = "vault-1",
            amount = BigDecimal("25.00"),
            note = "Aporte diário",
            operationId = "op-dep-1"
        )
        assertGenericError(outcome, R.string.vm_error_deposit, vm)
    }

    @Test
    fun `retirar falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.retirar(
            vaultId = "vault-1",
            amount = BigDecimal("25.00"),
            note = "Retirada",
            operationId = "op-wit-1"
        )
        assertGenericError(outcome, R.string.vm_error_withdraw, vm)
    }

    @Test
    fun `transferir falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.transferir(
            fromVaultId = "vault-1",
            toVaultId = "vault-2",
            amount = BigDecimal("25.00"),
            note = "Transferência",
            operationId = "op-trf-1"
        )
        assertGenericError(outcome, R.string.vm_error_transfer, vm)
    }

    @Test
    fun `ajustarSaldo falha no banco retorna erro generico sem detalhe tecnico`() = runTest {
        val vm = createFailingViewModel()
        val outcome = vm.ajustarSaldo(
            vaultId = "vault-1",
            targetBalance = BigDecimal("100.00"),
            note = "Ajuste",
            operationId = "op-adj-1"
        )
        assertGenericError(outcome, R.string.vm_error_adjust, vm)
    }

    @Test
    fun `retrySync falha no banco define snackbar de falha ao reagendar`() = runTest {
        val vm = createFailingViewModel()
        vm.retrySync()
        assertEquals(
            UiText.Res(R.string.vm_sync_reschedule_failed),
            vm.uiState.value.snackbarMessage
        )
    }

    @Test
    fun `observeMainData falha no banco define errorMessage generica e isLoading false`() = runTest {
        val vm = createFailingViewModel()
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(
            UiText.Res(R.string.vm_error_load_accounts_vaults),
            vm.uiState.value.errorMessage
        )
    }

    @Test
    fun `saveAccount relanca CancellationException sem engolir`() = runTest {
        val vm = createFailingViewModel(
            dbProvider = FailingLocalDatabaseProvider { CancellationException("cancelado") }
        )
        val result = runCatching {
            vm.saveAccount(
                existing = null,
                name = "Nubank",
                institution = null,
                agency = null,
                lastDigits = null,
                accountType = AccountType.CORRENTE,
                informedBalance = null
            )
        }
        assertTrue(
            "Esperava CancellationException propagada, recebeu ${result.exceptionOrNull()}",
            result.exceptionOrNull() is CancellationException
        )
    }
}
