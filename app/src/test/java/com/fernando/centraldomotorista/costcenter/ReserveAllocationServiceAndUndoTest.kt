package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.AllocationStatus
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.BillingCycle
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.LedgerEntryType
import com.fernando.centraldomotorista.data.model.ReserveAllocation
import com.fernando.centraldomotorista.data.model.ReserveAllocationDay
import com.fernando.centraldomotorista.data.model.ReserveMode
import com.fernando.centraldomotorista.data.model.Route
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.remote.api.BillingCycleApi
import com.fernando.centraldomotorista.data.remote.dto.BillingCycleDto
import com.fernando.centraldomotorista.data.repository.BillingCycleRepository
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshot
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshotProvider
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.ReserveAllocationService
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.ui.common.period.PeriodFilter
import com.fernando.centraldomotorista.ui.common.period.PeriodPreset
import com.fernando.centraldomotorista.ui.screens.costcenter.reserve.ReserveLineState
import com.fernando.centraldomotorista.ui.screens.costcenter.reserve.ReserveToSeparateViewModel
import com.fernando.centraldomotorista.util.VaultAllocationDayItem
import com.fernando.centraldomotorista.util.VaultAllocationPreviewItem
import com.google.gson.GsonBuilder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.ZoneOffset
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReserveAllocationServiceAndUndoTest {

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var service: ReserveAllocationService
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var vaultRepository: VaultRepository

    private val userId = "usr-alloc-1"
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
        val snapshotProvider = CostCenterSnapshotProvider(dbProvider, session)
        service = ReserveAllocationService(
            localDatabaseProvider = dbProvider,
            userSession = session,
            snapshotProvider = snapshotProvider,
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
    fun `confirm grava alocacao, dias e razao, e idempotente e undo estorna com aviso se saldo ficar negativo`() = runTest {
        val acc = bankAccountRepository.save(
            BankAccount("acc1", userId, "Nubank", null, null, null, AccountType.CORRENTE, createdAt = now, updatedAt = now)
        )
        val vault = vaultRepository.save(
            Vault("v1", userId, acc.id, "Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 0, now, now)
        )
        val preview = listOf(
            VaultAllocationPreviewItem(
                vaultId = vault.id,
                vaultName = vault.name,
                accountName = acc.name,
                suggestedAmount = BigDecimal("40.00"),
                amount = BigDecimal("40.00"),
                capApplied = false,
                selected = true,
                days = listOf(VaultAllocationDayItem(LocalDate.of(2026, 6, 10), "platA", BigDecimal("40.000000")))
            )
        )

        val confirm1 = service.confirm("cycle-1", BigDecimal("100.00"), preview)
        assertEquals(BigDecimal("40.00"), confirm1.totalDeposited)
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance(vault.id))

        // Reaplicar na mesma fatura não duplica
        val confirm2 = service.confirm("cycle-1", BigDecimal("100.00"), preview)
        assertEquals(BigDecimal("0.00"), confirm2.totalDeposited)
        assertEquals(BigDecimal("40.00"), ledgerRepository.getVaultBalance(vault.id))

        // Usuário gasta R$ 30 da caixinha (saldo vai a 10) e depois desfaz a baixa -> saldo fica -30 com aviso!
        ledgerRepository.retirar(vault.id, BigDecimal("30.00"), operationId = "op-spend-30")
        assertEquals(BigDecimal("10.00"), ledgerRepository.getVaultBalance(vault.id))

        val undoResult = service.undo("cycle-1")
        assertEquals(1, undoResult.undoneCount)
        assertEquals(listOf("Fixos"), undoResult.negativeBalanceVaultNames)
        assertEquals(BigDecimal("-30.00"), ledgerRepository.getVaultBalance(vault.id))

        val allocsAfterUndo = db.reserveAllocationDao().getByCycle("cycle-1")
        assertTrue(allocsAfterUndo.all { it.status == AllocationStatus.DESFEITA.key })

        val ledgerEntries = db.vaultLedgerDao().getEntriesForVault(vault.id)
        assertTrue(ledgerEntries.any { it.entryType == LedgerEntryType.ESTORNO.key })
    }

    @Test
    fun `caixinha desmarcada fica DISPENSADA e nao gera razao`() = runTest {
        val acc = bankAccountRepository.save(
            BankAccount("acc1", userId, "Nubank", null, null, null, AccountType.CORRENTE, createdAt = now, updatedAt = now)
        )
        val vault = vaultRepository.save(
            Vault("v1", userId, acc.id, "Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 0, now, now)
        )
        val preview = listOf(
            VaultAllocationPreviewItem(
                vaultId = vault.id,
                vaultName = vault.name,
                accountName = acc.name,
                suggestedAmount = BigDecimal("25.00"),
                amount = BigDecimal("25.00"),
                capApplied = false,
                selected = false,
                days = listOf(VaultAllocationDayItem(LocalDate.of(2026, 6, 10), "platA", BigDecimal("25.000000")))
            )
        )
        val res = service.confirm("cycle-disp", BigDecimal("100.00"), preview)
        assertEquals(BigDecimal("0.00"), res.totalDeposited)
        assertEquals(BigDecimal("0.00"), ledgerRepository.getVaultBalance(vault.id))
        val allocs = db.reserveAllocationDao().getByCycle("cycle-disp")
        assertEquals(1, allocs.size)
        assertEquals(AllocationStatus.DISPENSADA.key, allocs[0].status)
    }

    @Test
    fun `undoPayment envia status a_vencer e payment_received_date null explicito`() = runTest {
        var capturedIdFilter: String? = null
        var capturedBody: String? = null
        val fakeApi = object : BillingCycleApi {
            override suspend fun getBillingCycles(
                userIdFilter: String,
                statusFilter: String?,
                platformFilter: String?,
                order: String
            ): List<BillingCycleDto> = emptyList()

            override suspend fun createBillingCycle(cycle: BillingCycleDto): List<BillingCycleDto> = emptyList()

            override suspend fun updateBillingCycle(
                idFilter: String,
                cycle: Map<String, Any?>
            ): List<BillingCycleDto> = emptyList()

            override suspend fun updateBillingCycleRaw(
                idFilter: String,
                body: okhttp3.RequestBody
            ): List<BillingCycleDto> {
                capturedIdFilter = idFilter
                val buffer = Buffer()
                body.writeTo(buffer)
                capturedBody = buffer.readUtf8()
                return listOf(
                    BillingCycleDto(
                        id = "c1",
                        userId = "u1",
                        platformId = "p1",
                        periodStart = "2026-06-01",
                        periodEnd = "2026-06-07",
                        expectedPaymentDate = "2026-06-10",
                        paymentReceivedDate = null,
                        status = "a_vencer"
                    )
                )
            }

            override suspend fun deleteBillingCycle(idFilter: String) {}
        }
        val repo = BillingCycleRepository(api = fakeApi)
        val ok = repo.undoPayment("c1")
        assertTrue(ok)
        assertEquals("eq.c1", capturedIdFilter)
        assertTrue(capturedBody!!.contains("\"status\":\"a_vencer\""))
        assertTrue(capturedBody!!.contains("\"payment_received_date\":null"))
    }

    @Test
    fun `ReserveToSeparateViewModel buildTimeline agrupa dias e resolve estados Previsto, Aportado e Pendente`() {
        val zone = ZoneOffset.UTC
        val d10 = LocalDate.of(2026, 6, 10)
        val d11 = LocalDate.of(2026, 6, 11)
        val d12 = LocalDate.of(2026, 6, 12)

        val vault = Vault("v1", userId, "acc1", "Fixos", VaultPurpose.CUSTOS_FIXOS, null, BigDecimal.ZERO, LocalDate.of(2026, 6, 1), true, 0, now, now)
        val internet = FixedCost("fc1", userId, "Internet", FixedCostCategory.COMUNICACAO, periodicity = FixedCostPeriodicity.MENSAL, startDate = LocalDate.of(2026, 6, 1), vaultId = "v1", createdAt = now, updatedAt = now)
        val versions = mapOf("fc1" to listOf(FixedCostVersion("ver1", userId, "fc1", BigDecimal("120.00"), LocalDate.of(2026, 6, 1), now, now)))
        val settings = CostCenterSettings(userId, wearProvisionEnabled = false, reserveMode = ReserveMode.CALENDAR, createdAt = now, updatedAt = now)

        val routes = listOf(
            Route("r10", userId, "p1", null, null, BigDecimal("50"), BigDecimal("100"), occurredAt = OffsetDateTime.of(2026, 6, 10, 10, 0, 0, 0, ZoneOffset.UTC)),
            Route("r11", userId, "p1", null, null, BigDecimal("50"), BigDecimal("100"), occurredAt = OffsetDateTime.of(2026, 6, 11, 10, 0, 0, 0, ZoneOffset.UTC))
            // d12 sem ganho -> PENDENTE
        )
        val snapshot = CostCenterSnapshot(
            fixedCosts = listOf(internet),
            versionsByCost = versions,
            settings = settings,
            routes = routes,
            vaultsById = mapOf("v1" to vault)
        )
        val alloc = ReserveAllocation("al1", userId, "c1", "v1", BigDecimal("4.00"), BigDecimal("4.00"), false, AllocationStatus.ATIVA, "op1", createdAt = now, updatedAt = now)
        val allocDays = listOf(ReserveAllocationDay("ad1", userId, "al1", d10, "p1", BigDecimal("4.000000"), createdAt = now, updatedAt = now))
        val cycle = BillingCycle(
            id = "c1",
            userId = userId,
            platformId = "p1",
            periodStart = d10,
            periodEnd = d10,
            expectedPaymentDate = d10.plusDays(3),
            paymentReceivedDate = d10.plusDays(3),
            status = "pago"
        )

        val state = ReserveToSeparateViewModel.buildTimeline(
            snapshot = snapshot,
            accountNamesById = mapOf("acc1" to "Nubank"),
            allocations = listOf(alloc),
            allocationDays = allocDays,
            cyclesById = mapOf("c1" to cycle),
            periodFilter = PeriodFilter(PeriodPreset.PERSONALIZADO, d10, d12),
            today = d12,
            zone = zone
        )

        assertEquals(BigDecimal("4.00"), state.totalAportado) // d10
        assertEquals(BigDecimal("4.00"), state.totalPrevisto) // d11 (tem ganho, sem baixa)
        assertEquals(BigDecimal("4.00"), state.totalPendente) // d12 (sem ganho)
        val days = state.monthGroups.flatMap { it.weeks }.flatMap { it.days }
        assertEquals(3, days.size)
        assertEquals(ReserveLineState.PENDENTE, days[0].lines[0].state) // d12 (mais recente primeiro)
        assertEquals(ReserveLineState.PREVISTO, days[1].lines[0].state) // d11
        assertEquals(ReserveLineState.APORTADO, days[2].lines[0].state) // d10
    }
}
