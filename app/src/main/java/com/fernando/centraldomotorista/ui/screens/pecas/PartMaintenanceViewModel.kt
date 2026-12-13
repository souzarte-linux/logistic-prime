package com.fernando.centraldomotorista.ui.screens.pecas

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.LogisticPrimeApplication
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.*
import com.fernando.centraldomotorista.data.remote.supabase
import com.fernando.centraldomotorista.data.repository.*
import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LocalStepResult
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import com.fernando.centraldomotorista.data.repository.costcenter.PaymentSplitCalculator
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import com.fernando.centraldomotorista.di.CostCenterEntryPoint
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import com.fernando.centraldomotorista.ui.screens.expenses.CardPaymentData
import dagger.hilt.android.EntryPointAccessors
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

val SUGGESTED_PARTS = listOf(
    "Óleo do Motor",
    "Filtro de Óleo",
    "Filtro de Ar",
    "Pneu Traseiro",
    "Pneu Dianteiro",
    "Pastilhas de Freio",
    "Kit Relação (Corrente/Coroa/Pinhão)",
    "Vela de Ignição",
    "Fluido de Freio"
)

data class PartMaintenanceUiState(
    val parts: List<PartMaintenance> = emptyList(),
    val companies: List<Company> = emptyList(),
    val partTypes: List<PartType> = emptyList(),
    val partProducts: List<PartProduct> = emptyList(),
    val currentOdometerKm: BigDecimal = BigDecimal.ZERO,

    // Cards / Pagamento
    val availableCards: List<CreditCard> = emptyList(),
    val availableBrands: List<CardBrand> = emptyList(),
    val availableOperators: List<CardOperator> = emptyList(),

    // Centro de Custos / PIX (F4)
    val availableAccounts: List<BankAccount> = emptyList(),
    val availableVaults: List<VaultOption> = emptyList(),
    val debitCardLinkedAccountIds: Map<String, String> = emptyMap(),
    val paymentSource: PaymentSource? = null,
    val originalSettlement: ExpenseSettlement? = null,
    val pendingExpenseId: String? = null,
    val pendingOperationId: String? = null,
    val reopenPixSheetTrigger: Int = 0,

    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isFormOpen: Boolean = false,
    val isAddCompanyDialogOpen: Boolean = false,
    val isAddProductDialogOpen: Boolean = false,
    val isAddTypeDialogOpen: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val errorUiText: UiText? = null,

    // Form fields - Peça & Vida Útil
    val editingPartId: String? = null,
    val targetPartIdForNewCycle: String? = null,
    val partName: String = "",
    val lifeKm: String = "",
    val lastChangeKm: String = "",
    val selectedCompanyId: String? = null,
    val selectedPartProductId: String? = null,
    val partBrand: String = "",
    val partModel: String = "",

    // Form fields - Impacto Financeiro (Expense)
    val editingExpenseId: String? = null,
    val totalAmountText: String = "",
    val lastChangeDateTime: LocalDateTime = LocalDateTime.now(),
    val receiptNumber: String = "",
    val notes: String = "",
    val paymentMethod: String = "dinheiro", // "pix", "cartao", "dinheiro"
    val cardPaymentData: CardPaymentData? = null,

    // Quick Add Product Form
    val quickProductTypeId: String? = null,
    val quickProductBrand: String = "",
    val quickProductModel: String = "",
    val quickProductLifeKm: String = ""
)

class PartMaintenanceViewModel(
    private val partRepository: PartMaintenanceRepository = PartMaintenanceRepository(),
    private val companyRepository: CompanyRepository = CompanyRepository(),
    private val partTypeRepository: PartTypeRepository = PartTypeRepository(),
    private val partProductRepository: PartProductRepository = PartProductRepository(),
    private val routeRepository: RouteRepository = RouteRepository(),
    private val expenseRepository: ExpenseRepository = ExpenseRepository(),
    private val creditCardRepository: CreditCardRepository = CreditCardRepository(),
    private val externalScope: CoroutineScope? = null,
    loadOnInit: Boolean = true,
    private val userIdProvider: () -> String = {
        try {
            supabase.auth.currentUserOrNull()?.id ?: "anonymous"
        } catch (e: Throwable) {
            "anonymous"
        }
    },
    private val bankAccountRepositoryParam: BankAccountRepository? = null,
    private val vaultRepositoryParam: VaultRepository? = null,
    private val ledgerRepositoryParam: LedgerRepository? = null,
    private val settlementRepositoryParam: SettlementRepository? = null,
    private val maintenancePaymentSagaParam: MaintenancePaymentSaga? = null
) : ViewModel() {

    private val costCenterEntryPoint: CostCenterEntryPoint? by lazy {
        LogisticPrimeApplication.appContext?.let { ctx ->
            runCatching { EntryPointAccessors.fromApplication(ctx, CostCenterEntryPoint::class.java) }.getOrNull()
        }
    }

    private val bankAccountRepository: BankAccountRepository?
        get() = bankAccountRepositoryParam ?: costCenterEntryPoint?.bankAccountRepository()

    private val vaultRepository: VaultRepository?
        get() = vaultRepositoryParam ?: costCenterEntryPoint?.vaultRepository()

    private val ledgerRepository: LedgerRepository?
        get() = ledgerRepositoryParam ?: costCenterEntryPoint?.ledgerRepository()

    private val settlementRepository: SettlementRepository?
        get() = settlementRepositoryParam ?: costCenterEntryPoint?.settlementRepository()

    private val maintenancePaymentSaga: MaintenancePaymentSaga?
        get() = maintenancePaymentSagaParam ?: costCenterEntryPoint?.maintenancePaymentSaga()

    private fun resolveString(@StringRes resId: Int): String? =
        LogisticPrimeApplication.appContext?.let { runCatching { it.getString(resId) }.getOrNull() }

    private fun setErrorRes(@StringRes resId: Int) {
        _uiState.update {
            it.copy(
                errorUiText = UiText.Res(resId),
                error = resolveString(resId)
            )
        }
    }

    private val scope: CoroutineScope get() = externalScope ?: viewModelScope

    private val _uiState = MutableStateFlow(PartMaintenanceUiState())
    val uiState: StateFlow<PartMaintenanceUiState> = _uiState.asStateFlow()

    private val currentUserId: String
        get() = userIdProvider()

    init {
        if (loadOnInit) {
            loadData()
        }
    }

    fun setTestData(
        parts: List<PartMaintenance> = emptyList(),
        companies: List<Company> = emptyList(),
        partTypes: List<PartType> = emptyList(),
        partProducts: List<PartProduct> = emptyList(),
        currentOdometer: BigDecimal = BigDecimal.ZERO
    ) {
        _uiState.update {
            it.copy(
                parts = parts,
                companies = companies,
                partTypes = partTypes,
                partProducts = partProducts,
                currentOdometerKm = currentOdometer,
                isLoading = false
            )
        }
    }

    fun loadData() {
        scope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val partsList = partRepository.getPartMaintenances(currentUserId)
            val companiesList = companyRepository.getCompanies(currentUserId)
            val typesList = partTypeRepository.getPartTypes(currentUserId)
            val productsList = partProductRepository.getPartProducts(currentUserId)
            val lastOdometer = routeRepository.getLastOdometerKm(currentUserId) ?: BigDecimal.ZERO
            val cards = creditCardRepository.getCreditCards(currentUserId)
            val brands = creditCardRepository.getCardBrands(currentUserId)
            val operators = creditCardRepository.getCardOperators(currentUserId)
            val (accounts, vaultOptions) = loadCostCenterSourcesInternal()

            _uiState.update {
                it.copy(
                    parts = partsList,
                    companies = companiesList,
                    partTypes = typesList,
                    partProducts = productsList,
                    currentOdometerKm = lastOdometer,
                    availableCards = cards,
                    availableBrands = brands,
                    availableOperators = operators,
                    availableAccounts = accounts,
                    availableVaults = vaultOptions,
                    debitCardLinkedAccountIds = loadDebitCardLinksInternal(),
                    isLoading = false
                )
            }
        }
    }

    fun refreshCostCenterSources() {
        scope.launch {
            val (accounts, vaultOptions) = loadCostCenterSourcesInternal()
            val links = loadDebitCardLinksInternal()
            _uiState.update {
                it.copy(
                    availableAccounts = accounts,
                    availableVaults = vaultOptions,
                    debitCardLinkedAccountIds = links
                )
            }
        }
    }

    private suspend fun loadDebitCardLinksInternal(): Map<String, String> {
        val repo = costCenterEntryPoint?.cardAccountLinkRepository() ?: return emptyMap()
        return runCatching {
            repo.observeAll().firstOrNull().orEmpty()
                .filter { it.deletedAt == null }
                .associate { it.cardId to it.accountId }
        }.getOrDefault(emptyMap())
    }

    private suspend fun loadCostCenterSourcesInternal(): Pair<List<BankAccount>, List<VaultOption>> {
        val accRepo = bankAccountRepository ?: return emptyList<BankAccount>() to emptyList()
        val vRepo = vaultRepository ?: return emptyList<BankAccount>() to emptyList()
        return try {
            val accounts = accRepo.observeActive().firstOrNull().orEmpty()
            val vaults = vRepo.observeActive().firstOrNull().orEmpty()
            val balances = vRepo.observeVaultBalances().firstOrNull().orEmpty()
                .associateBy { it.vaultId }
            val options = vaults.map { vault ->
                VaultOption(
                    vault = vault,
                    balance = balances[vault.id]?.balance ?: vault.initialBalance
                )
            }
            accounts to options
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.w("PartMaintViewModel", "Falha ao carregar contas/caixinhas: ${e::class.simpleName}")
            emptyList<BankAccount>() to emptyList()
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun openAddDialog(prefillPartName: String? = null) {
        _uiState.update {
            it.copy(
                isFormOpen = true,
                editingPartId = null,
                editingExpenseId = null,
                targetPartIdForNewCycle = null,
                partName = prefillPartName ?: "",
                lifeKm = "",
                lastChangeKm = "",
                selectedCompanyId = null,
                selectedPartProductId = null,
                partBrand = "",
                partModel = "",
                totalAmountText = "",
                lastChangeDateTime = LocalDateTime.now(),
                receiptNumber = "",
                notes = "",
                paymentMethod = "dinheiro",
                cardPaymentData = null,
                paymentSource = null,
                originalSettlement = null,
                pendingExpenseId = null,
                pendingOperationId = null,
                error = null,
                errorUiText = null
            )
        }
    }

    /**
     * Inicializa o formulário no MODO CRIAÇÃO para registrar uma NOVA troca preventiva a partir do alerta,
     * herdando os dados cadastrais da peça (nome, produto, marca, modelo, oficina habitual) e o odômetro atual,
     * mas garantindo que editingPartId = null e editingExpenseId = null para criar uma nova despesa e reiniciar o ciclo.
     */
    fun openAddFromAlert(part: PartMaintenance) {
        val linkedProduct = _uiState.value.partProducts.firstOrNull { it.id == part.partProductId }
        val currentOdo = _uiState.value.currentOdometerKm
        val brand = linkedProduct?.brand ?: ""
        val model = linkedProduct?.model ?: ""
        val lifeKmStr = part.lifeKm.toPlainString().takeIf { it != "0" }
            ?: linkedProduct?.defaultLifeKm?.toPlainString()
            ?: ""
        val lastChangeKmStr = if (currentOdo > BigDecimal.ZERO) currentOdo.toPlainString() else part.lastChangeKm.toPlainString()

        _uiState.update {
            it.copy(
                isFormOpen = true,
                editingPartId = null,      // CRIAÇÃO, não é edição
                editingExpenseId = null,   // CRIAÇÃO, gerará nova despesa
                targetPartIdForNewCycle = part.id,
                partName = part.partName,
                selectedPartProductId = part.partProductId,
                partBrand = brand,
                partModel = model,
                lifeKm = lifeKmStr,
                selectedCompanyId = part.companyId,
                lastChangeKm = lastChangeKmStr,
                lastChangeDateTime = LocalDateTime.now(),
                totalAmountText = "",
                receiptNumber = "",
                notes = "Nova troca preventiva lançada via Alerta da HomeScreen.",
                paymentMethod = "dinheiro",
                cardPaymentData = null,
                paymentSource = null,
                originalSettlement = null,
                pendingExpenseId = null,
                pendingOperationId = null,
                error = null,
                errorUiText = null
            )
        }

        // Se o odômetro não estava em memória, tenta carregar em background
        if (currentOdo <= BigDecimal.ZERO) {
            scope.launch {
                try {
                    val lastOdo = routeRepository.getLastOdometerKm(currentUserId)
                    if (lastOdo != null && lastOdo > BigDecimal.ZERO) {
                        _uiState.update { state ->
                            state.copy(
                                currentOdometerKm = lastOdo,
                                lastChangeKm = if (state.targetPartIdForNewCycle == part.id && state.lastChangeKm == part.lastChangeKm.toPlainString()) {
                                    lastOdo.toPlainString()
                                } else state.lastChangeKm
                            )
                        }
                    }
                } catch (ignored: Exception) {
                }
            }
        }
    }

    /**
     * Alias de [openAddFromAlert] para conformidade com a especificação de UI/UX.
     */
    fun prepareNewMaintenanceFromPart(part: PartMaintenance) = openAddFromAlert(part)

    fun startEditing(part: PartMaintenance) {
        val linkedProduct = _uiState.value.partProducts.firstOrNull { it.id == part.partProductId }
        val initialDateTime = part.lastChangeAt.toLocalDateTime()

        _uiState.update {
            it.copy(
                isFormOpen = true,
                editingPartId = part.id,
                editingExpenseId = part.expenseId,
                targetPartIdForNewCycle = null,
                partName = part.partName,
                lifeKm = part.lifeKm.toPlainString(),
                lastChangeKm = part.lastChangeKm.toPlainString(),
                selectedCompanyId = part.companyId,
                selectedPartProductId = part.partProductId,
                partBrand = linkedProduct?.brand ?: "",
                partModel = linkedProduct?.model ?: "",
                lastChangeDateTime = initialDateTime,
                totalAmountText = "",
                receiptNumber = "",
                notes = "",
                paymentMethod = "dinheiro",
                cardPaymentData = null,
                paymentSource = null,
                originalSettlement = null,
                pendingExpenseId = null,
                pendingOperationId = null,
                error = null,
                errorUiText = null
            )
        }

        // Se tiver expenseId vinculado, busca os dados financeiros para preenchimento em background
        if (!part.expenseId.isNullOrBlank()) {
            scope.launch {
                val linkedExpense = try {
                    expenseRepository.getExpenseById(part.expenseId)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    Log.w("PartMaintViewModel", "Erro ao buscar despesa na edição: ${e::class.simpleName}")
                    null
                }
                val loadedSettlement = try {
                    settlementRepository?.getByExpenseId(part.expenseId)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    Log.w("PartMaintViewModel", "Erro ao buscar settlement na edição: ${e::class.simpleName}")
                    null
                }
                val activeSettlement = loadedSettlement?.takeIf { it.status != SettlementStatus.ABORTADA }
                val loadedSource = activeSettlement?.let {
                    PaymentSource(
                        accountId = it.accountId,
                        vaultId = it.vaultId,
                        vaultAmount = it.vaultAmount,
                        accountAmount = it.accountAmount
                    )
                }
                if (linkedExpense != null) {
                    val cardData = if (linkedExpense.paymentMethod == "cartao" && linkedExpense.cardId != null) {
                        CardPaymentData(
                            cardId = linkedExpense.cardId,
                            cardBrand = linkedExpense.cardBrand,
                            cardOperator = linkedExpense.cardOperator,
                            cardDueDay = linkedExpense.cardDueDay,
                            isInstallment = (linkedExpense.installmentTotal ?: 1) > 1,
                            installmentTotal = linkedExpense.installmentTotal,
                            firstInstallmentMonth = null,
                            installmentGroupId = linkedExpense.installmentGroupId
                        )
                    } else null

                    _uiState.update {
                        it.copy(
                            totalAmountText = linkedExpense.amount.toPlainString(),
                            lastChangeDateTime = linkedExpense.occurredAt.toLocalDateTime(),
                            receiptNumber = linkedExpense.receiptNumber ?: "",
                            notes = linkedExpense.description ?: "",
                            paymentMethod = linkedExpense.paymentMethod,
                            partBrand = linkedExpense.partBrand ?: it.partBrand,
                            partModel = linkedExpense.partModel ?: it.partModel,
                            selectedCompanyId = it.selectedCompanyId ?: linkedExpense.companyId,
                            cardPaymentData = cardData,
                            originalSettlement = activeSettlement,
                            paymentSource = if (linkedExpense.paymentMethod == "pix") loadedSource else null
                        )
                    }
                }
            }
        }
    }

    fun closeForm() {
        _uiState.update {
            it.copy(
                isFormOpen = false,
                editingPartId = null,
                editingExpenseId = null,
                targetPartIdForNewCycle = null,
                partName = "",
                lifeKm = "",
                lastChangeKm = "",
                selectedCompanyId = null,
                selectedPartProductId = null,
                partBrand = "",
                partModel = "",
                totalAmountText = "",
                receiptNumber = "",
                notes = "",
                paymentMethod = "dinheiro",
                cardPaymentData = null,
                paymentSource = null,
                originalSettlement = null,
                pendingExpenseId = null,
                pendingOperationId = null,
                error = null,
                errorUiText = null
            )
        }
    }

    // Seleção de Produto
    fun onSelectProduct(product: PartProduct) {
        val type = _uiState.value.partTypes.firstOrNull { it.id == product.partTypeId }
        val typeName = type?.name ?: "Peça"
        val modelText = if (!product.model.isNullOrBlank()) " ${product.model}" else ""
        val autoName = "$typeName — ${product.brand}$modelText"

        _uiState.update {
            it.copy(
                selectedPartProductId = product.id,
                partName = autoName,
                lifeKm = product.defaultLifeKm.toPlainString(),
                partBrand = product.brand,
                partModel = product.model ?: ""
            )
        }
    }

    fun clearSelectedProduct() {
        _uiState.update { it.copy(selectedPartProductId = null) }
    }

    fun onPartNameChanged(name: String) = _uiState.update { it.copy(partName = name) }
    fun onLifeKmChanged(lifeKm: String) = _uiState.update { it.copy(lifeKm = lifeKm.filter { c -> c.isDigit() || c == '.' }) }
    fun onLastChangeKmChanged(lastChangeKm: String) = _uiState.update { it.copy(lastChangeKm = lastChangeKm.filter { c -> c.isDigit() || c == '.' }) }
    fun onCompanySelected(companyId: String?) = _uiState.update { it.copy(selectedCompanyId = companyId) }

    fun onPartBrandChanged(brand: String) = _uiState.update { it.copy(partBrand = brand) }
    fun onPartModelChanged(model: String) = _uiState.update { it.copy(partModel = model) }
    fun onTotalAmountChanged(text: String) {
        val sanitized = text.filter { c -> c.isDigit() || c == '.' || c == ',' }.replace(',', '.')
        _uiState.update { state ->
            val newAmount = sanitized.toBigDecimalOrNull()
            val updatedSource = if (
                state.paymentMethod == "pix" &&
                state.paymentSource != null &&
                newAmount != null &&
                newAmount > BigDecimal.ZERO
            ) {
                val orig = state.originalSettlement
                if (orig != null && orig.vaultId == state.paymentSource.vaultId) {
                    val vaultBalance = state.availableVaults
                        .firstOrNull { it.vault.id == orig.vaultId }
                        ?.balance
                        ?: BigDecimal.ZERO
                    val split = PaymentSplitCalculator.recalculateOnAmountChange(
                        originalVaultAmount = orig.vaultAmount,
                        originalAccountAmount = orig.accountAmount,
                        newTotal = newAmount,
                        currentVaultBalance = vaultBalance
                    )
                    state.paymentSource.copy(
                        vaultAmount = split.vaultAmount,
                        accountAmount = split.accountAmount
                    )
                } else if (state.paymentSource.vaultId == null) {
                    state.paymentSource.copy(
                        vaultAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                        accountAmount = newAmount.setScale(2, RoundingMode.HALF_UP)
                    )
                } else {
                    val vaultBalance = state.availableVaults
                        .firstOrNull { it.vault.id == state.paymentSource.vaultId }
                        ?.balance
                        ?: BigDecimal.ZERO
                    val split = PaymentSplitCalculator.split(
                        total = newAmount,
                        vaultBalance = vaultBalance,
                        requestedVaultAmount = state.paymentSource.vaultAmount
                    )
                    state.paymentSource.copy(
                        vaultAmount = split.vaultAmount,
                        accountAmount = split.accountAmount
                    )
                }
            } else {
                state.paymentSource
            }
            state.copy(
                totalAmountText = sanitized,
                paymentSource = updatedSource
            )
        }
    }

    fun onLastChangeDateTimeChanged(dt: LocalDateTime) = _uiState.update { it.copy(lastChangeDateTime = dt) }
    fun onReceiptNumberChanged(receipt: String) = _uiState.update { it.copy(receiptNumber = receipt) }
    fun onNotesChanged(notes: String) = _uiState.update { it.copy(notes = notes) }

    fun onPaymentMethodSelected(method: String) {
        _uiState.update { state ->
            if (method == "pix") {
                state.copy(paymentMethod = "pix", error = null, errorUiText = null)
            } else {
                state.copy(
                    paymentMethod = method,
                    paymentSource = null,
                    pendingExpenseId = null,
                    pendingOperationId = null,
                    error = null,
                    errorUiText = null
                )
            }
        }
    }

    fun onPixSourceConfirmed(source: PaymentSource) {
        _uiState.update { state ->
            val expId = state.editingExpenseId ?: state.pendingExpenseId ?: UUID.randomUUID().toString()
            val opId = state.pendingOperationId ?: UUID.randomUUID().toString()
            state.copy(
                paymentMethod = "pix",
                paymentSource = source,
                pendingExpenseId = expId,
                pendingOperationId = opId,
                error = null,
                errorUiText = null
            )
        }
    }

    fun onPixSourceCancelledByUser() {
        _uiState.update { state ->
            state.copy(
                paymentMethod = "pix",
                paymentSource = null,
                error = null,
                errorUiText = null
            )
        }
    }

    fun creditBackForVault(vaultId: String?): BigDecimal {
        val orig = _uiState.value.originalSettlement ?: return BigDecimal.ZERO
        if (orig.status == SettlementStatus.ABORTADA) return BigDecimal.ZERO
        return if (vaultId != null && orig.vaultId == vaultId) orig.vaultAmount else BigDecimal.ZERO
    }

    fun onCardPaymentConfirmed(cardData: CardPaymentData) {
        _uiState.update { it.copy(cardPaymentData = cardData, paymentMethod = "cartao", paymentSource = null) }
    }

    fun linkDebitCardToAccount(cardId: String, accountId: String) {
        scope.launch {
            val repo = costCenterEntryPoint?.cardAccountLinkRepository() ?: return@launch
            runCatching { repo.link(cardId, accountId) }.onSuccess {
                _uiState.update { state ->
                    state.copy(debitCardLinkedAccountIds = state.debitCardLinkedAccountIds + (cardId to accountId))
                }
            }
        }
    }

    fun addCardBrand(name: String) {
        scope.launch {
            creditCardRepository.createCardBrand(currentUserId, name.trim())
            val updated = creditCardRepository.getCardBrands(currentUserId)
            _uiState.update { it.copy(availableBrands = updated) }
        }
    }

    fun addCardOperator(name: String) {
        scope.launch {
            creditCardRepository.createCardOperator(currentUserId, name.trim())
            val updated = creditCardRepository.getCardOperators(currentUserId)
            _uiState.update { it.copy(availableOperators = updated) }
        }
    }

    fun openAddProductDialog() {
        val defaultType = _uiState.value.partTypes.firstOrNull()?.id
        _uiState.update {
            it.copy(
                isAddProductDialogOpen = true,
                quickProductTypeId = defaultType,
                quickProductBrand = "",
                quickProductModel = "",
                quickProductLifeKm = "",
                error = null
            )
        }
    }

    fun closeAddProductDialog() = _uiState.update { it.copy(isAddProductDialogOpen = false) }

    fun onQuickProductTypeChanged(typeId: String?) = _uiState.update { it.copy(quickProductTypeId = typeId) }
    fun onQuickProductBrandChanged(brand: String) = _uiState.update { it.copy(quickProductBrand = brand) }
    fun onQuickProductModelChanged(model: String) = _uiState.update { it.copy(quickProductModel = model) }
    fun onQuickProductLifeKmChanged(lifeKm: String) = _uiState.update { it.copy(quickProductLifeKm = lifeKm.filter { c -> c.isDigit() || c == '.' }) }

    fun openAddTypeDialog() = _uiState.update { it.copy(isAddTypeDialogOpen = true) }
    fun closeAddTypeDialog() = _uiState.update { it.copy(isAddTypeDialogOpen = false) }

    fun createQuickPartType(name: String) {
        if (name.isBlank()) return
        scope.launch {
            try {
                val newType = PartType(id = "", userId = currentUserId, name = name.trim())
                val created = partTypeRepository.savePartType(newType)
                val updatedTypes = partTypeRepository.getPartTypes(currentUserId)
                _uiState.update {
                    it.copy(
                        partTypes = updatedTypes,
                        quickProductTypeId = created.id,
                        isAddTypeDialogOpen = false,
                        message = "Tipo de peça '${created.name}' criado!"
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("PartMaintViewModel", "Erro ao criar tipo de peça: ${e::class.simpleName}")
                setErrorRes(R.string.maintenance_error_create_type)
            }
        }
    }

    fun saveQuickProduct() {
        val state = _uiState.value
        val typeId = state.quickProductTypeId
        if (typeId.isNullOrBlank()) {
            _uiState.update { it.copy(error = "Selecione o tipo de peça.") }
            return
        }
        if (state.quickProductBrand.isBlank()) {
            _uiState.update { it.copy(error = "Informe a marca da peça.") }
            return
        }
        val defaultLife = state.quickProductLifeKm.toBigDecimalOrNull()
        if (defaultLife == null || defaultLife <= BigDecimal.ZERO) {
            _uiState.update { it.copy(error = "Informe uma vida útil padrão em KM.") }
            return
        }

        scope.launch {
            try {
                val product = PartProduct(
                    id = "",
                    userId = currentUserId,
                    partTypeId = typeId,
                    brand = state.quickProductBrand.trim(),
                    model = state.quickProductModel.trim().takeIf { it.isNotBlank() },
                    defaultLifeKm = defaultLife
                )
                val created = partProductRepository.savePartProduct(product)
                val updatedProducts = partProductRepository.getPartProducts(currentUserId)
                _uiState.update {
                    it.copy(
                        partProducts = updatedProducts,
                        isAddProductDialogOpen = false
                    )
                }
                onSelectProduct(created)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("PartMaintViewModel", "Erro ao cadastrar produto: ${e::class.simpleName}")
                setErrorRes(R.string.maintenance_error_create_product)
            }
        }
    }

    fun openAddCompanyDialog() = _uiState.update { it.copy(isAddCompanyDialogOpen = true) }
    fun closeAddCompanyDialog() = _uiState.update { it.copy(isAddCompanyDialogOpen = false) }

    fun addQuickCompany(name: String) {
        if (name.isBlank()) return
        scope.launch {
            try {
                val newCompany = Company(
                    id = "",
                    userId = currentUserId,
                    name = name.trim()
                )
                val created = companyRepository.saveCompany(newCompany)
                val updatedCompanies = companyRepository.getCompanies(currentUserId)
                _uiState.update { state ->
                    state.copy(
                        companies = updatedCompanies,
                        selectedCompanyId = created.id,
                        isAddCompanyDialogOpen = false,
                        message = "Empresa '${created.name}' cadastrada e selecionada!"
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("PartMaintViewModel", "Erro ao cadastrar empresa: ${e::class.simpleName}")
                setErrorRes(R.string.maintenance_error_create_company)
            }
        }
    }

    fun savePartMaintenance(onSuccess: () -> Unit = {}) {
        val state = _uiState.value
        val trimmedPartName = state.partName.trim()
        if (trimmedPartName.isBlank()) {
            _uiState.update { it.copy(error = "Informe o nome da peça.") }
            return
        }

        val lifeKmDecimal = state.lifeKm.toBigDecimalOrNull()
        if (lifeKmDecimal == null || lifeKmDecimal <= BigDecimal.ZERO) {
            _uiState.update { it.copy(error = "Informe uma vida útil válida em KM.") }
            return
        }

        val lastChangeKmDecimal = state.lastChangeKm.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val finalOffsetDateTime = state.lastChangeDateTime.atZone(ZoneId.systemDefault()).toOffsetDateTime()

        // 1. Validar duplicidade com outras peças
        val existingPart = state.parts.firstOrNull {
            (state.targetPartIdForNewCycle != null && it.id == state.targetPartIdForNewCycle) ||
            it.partName.trim().equals(trimmedPartName, ignoreCase = true)
        }
        if (state.editingPartId != null && existingPart != null && existingPart.id != state.editingPartId) {
            _uiState.update { it.copy(error = "Já existe outra peça cadastrada com o nome '$trimmedPartName'.") }
            return
        }

        // Se editingPartId for null mas já existir uma peça com este nome (ou targetPartIdForNewCycle), reutiliza o id existente para reiniciar o ciclo
        val partIdToUse = state.editingPartId ?: state.targetPartIdForNewCycle ?: existingPart?.id ?: ""
        val amountDecimal = state.totalAmountText.toBigDecimalOrNull()

        scope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, errorUiText = null) }

            val isPixWithAmount = state.paymentMethod == "pix" && amountDecimal != null && amountDecimal > BigDecimal.ZERO
            val selectedDebitCard = state.availableCards.firstOrNull {
                it.id == state.cardPaymentData?.cardId && it.cardType.equals("debito", ignoreCase = true)
            }
            val isDebitWithAmount = state.paymentMethod == "cartao" && selectedDebitCard != null &&
                amountDecimal != null && amountDecimal > BigDecimal.ZERO
            val requiresSettlement = isPixWithAmount || isDebitWithAmount
            var activeAccounts = state.availableAccounts.filter { it.active && it.deletedAt == null }
            if (requiresSettlement && bankAccountRepository != null) {
                val (freshAccounts, freshVaults) = loadCostCenterSourcesInternal()
                _uiState.update { it.copy(availableAccounts = freshAccounts, availableVaults = freshVaults) }
                activeAccounts = freshAccounts.filter { it.active && it.deletedAt == null }
            }

            if (requiresSettlement && activeAccounts.isNotEmpty()) {
                val source = state.paymentSource
                if (source == null) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errorUiText = UiText.Res(R.string.maintenance_pix_error_source_required),
                            error = resolveString(R.string.maintenance_pix_error_source_required)
                        )
                    }
                    return@launch
                }

                if (source.vaultId != null && source.vaultAmount > BigDecimal.ZERO) {
                    val isRetryOfPendingLocalStep = !state.pendingExpenseId.isNullOrBlank() &&
                        !state.pendingOperationId.isNullOrBlank() &&
                        run {
                            val existing = try {
                                settlementRepository?.getByExpenseId(state.pendingExpenseId)
                            } catch (c: CancellationException) {
                                throw c
                            } catch (_: Exception) {
                                null
                            }
                            existing != null &&
                                existing.operationId == state.pendingOperationId &&
                                existing.status == SettlementStatus.PENDENTE_DESPESA
                        }
                    if (!isRetryOfPendingLocalStep) {
                        val freshBalance = try {
                            ledgerRepository?.getVaultBalance(source.vaultId)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            Log.w("PartMaintViewModel", "Erro ao revalidar saldo: ${e::class.simpleName}")
                            null
                        }
                        if (freshBalance != null) {
                            val effectiveBalance = freshBalance + creditBackForVault(source.vaultId)
                            if (effectiveBalance < source.vaultAmount) {
                                _uiState.update {
                                    it.copy(
                                        isSaving = false,
                                        reopenPixSheetTrigger = it.reopenPixSheetTrigger + 1,
                                        errorUiText = UiText.Res(R.string.maintenance_pix_error_insufficient_balance),
                                        error = resolveString(R.string.maintenance_pix_error_insufficient_balance)
                                    )
                                }
                                return@launch
                            }
                        }
                    }
                }
            }

            var savedExpenseId: String? = state.editingExpenseId
            val saga = maintenancePaymentSaga
            val source = state.paymentSource
            val hasLinkedSource = isPixWithAmount && source != null && (source.accountId != null || source.vaultId != null)
            val hadActiveSettlement = state.originalSettlement != null && state.originalSettlement.status != SettlementStatus.ABORTADA
            var pixSagaActive = false
            var activeExpenseIdForSaga = ""
            var activeOpIdForSaga = ""
            var createdRemoteExpenseInThisAttempt = false

            if (amountDecimal != null && amountDecimal > BigDecimal.ZERO) {
                val companyName = state.companies.firstOrNull { it.id == state.selectedCompanyId }?.name
                if (hasLinkedSource && saga != null) {
                    pixSagaActive = true
                    val isNewExpense = state.editingExpenseId.isNullOrBlank()
                    val expId = if (isNewExpense) {
                        state.pendingExpenseId ?: UUID.randomUUID().toString()
                    } else {
                        state.editingExpenseId!!
                    }
                    val opId = state.pendingOperationId ?: UUID.randomUUID().toString()
                    activeExpenseIdForSaga = expId
                    activeOpIdForSaga = opId
                    _uiState.update { it.copy(pendingExpenseId = expId, pendingOperationId = opId) }

                    val settlementKind = if (isDebitWithAmount) SettlementKind.DEBITO else SettlementKind.PIX
                    val localResult = if (isNewExpense) {
                        saga.beginLocalPixPayment(
                            expenseId = expId,
                            operationId = opId,
                            totalAmount = amountDecimal,
                            source = source,
                            note = "Manutenção: $trimmedPartName",
                            kind = settlementKind
                        )
                    } else {
                        saga.applyPixEdit(
                            expenseId = expId,
                            operationId = opId,
                            newTotalAmount = amountDecimal,
                            source = source,
                            note = "Manutenção: $trimmedPartName",
                            kind = settlementKind
                        )
                    }

                    if (localResult is LocalStepResult.InsufficientBalance) {
                        val (freshAccounts, freshVaults) = loadCostCenterSourcesInternal()
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                availableAccounts = freshAccounts,
                                availableVaults = freshVaults,
                                reopenPixSheetTrigger = it.reopenPixSheetTrigger + 1,
                                errorUiText = UiText.Res(R.string.maintenance_pix_error_insufficient_balance),
                                error = resolveString(R.string.maintenance_pix_error_insufficient_balance)
                            )
                        }
                        return@launch
                    }

                    val expense = Expense(
                        id = expId,
                        userId = currentUserId,
                        category = "manutencao",
                        title = "Manutenção: $trimmedPartName",
                        vendor = companyName,
                        amount = amountDecimal,
                        odometerKm = lastChangeKmDecimal.takeIf { it > BigDecimal.ZERO },
                        description = state.notes.trim().takeIf { it.isNotBlank() },
                        paymentMethod = state.paymentMethod,
                        receiptNumber = state.receiptNumber.trim().takeIf { it.isNotBlank() },
                        occurredAt = finalOffsetDateTime,
                        partBrand = state.partBrand.trim().takeIf { it.isNotBlank() },
                        partModel = state.partModel.trim().takeIf { it.isNotBlank() },
                        companyId = state.selectedCompanyId?.takeIf { it.isNotBlank() }
                    )

                    try {
                        if (isNewExpense) {
                            val createdExpense = expenseRepository.createExpense(expense)
                            savedExpenseId = createdExpense.id.ifBlank { expId }
                            createdRemoteExpenseInThisAttempt = true
                        } else {
                            val updatedExpense = expenseRepository.updateExpense(expense)
                            savedExpenseId = updatedExpense.id.ifBlank { expId }
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        if (isNewExpense && MaintenancePaymentSaga.isDuplicateRemoteError(e)) {
                            val remoteExisting = expenseRepository.getExpenseById(expId)
                            if (remoteExisting != null) {
                                savedExpenseId = remoteExisting.id.ifBlank { expId }
                            } else {
                                saga.abortAndRevert(
                                    expenseId = expId,
                                    reversalOperationId = MaintenancePaymentSaga.derivedOpId("abort", opId)
                                )
                                _uiState.update {
                                    it.copy(
                                        isSaving = false,
                                        pendingExpenseId = null,
                                        pendingOperationId = null,
                                        errorUiText = UiText.Res(R.string.maintenance_pix_error_save_failed),
                                        error = resolveString(R.string.maintenance_pix_error_save_failed)
                                    )
                                }
                                return@launch
                            }
                        } else if (MaintenancePaymentSaga.isNetworkRemoteError(e)) {
                            Log.w("PartMaintViewModel", "Erro de rede ao salvar despesa PIX: ${e::class.simpleName}")
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    errorUiText = UiText.Res(R.string.maintenance_pix_error_network_retry),
                                    error = resolveString(R.string.maintenance_pix_error_network_retry)
                                )
                            }
                            return@launch
                        } else {
                            Log.w("PartMaintViewModel", "Erro definitivo ao salvar despesa PIX: ${e::class.simpleName}")
                            val previousSettlement = state.originalSettlement
                            if (!isNewExpense && previousSettlement != null && previousSettlement.status != SettlementStatus.ABORTADA) {
                                saga.revertPixEdit(
                                    previousSettlement = previousSettlement,
                                    appliedSource = source,
                                    reversalOperationId = MaintenancePaymentSaga.derivedOpId("revert-edit", opId)
                                )
                            } else {
                                saga.abortAndRevert(
                                    expenseId = expId,
                                    reversalOperationId = MaintenancePaymentSaga.derivedOpId("abort", opId)
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    pendingExpenseId = null,
                                    pendingOperationId = null,
                                    errorUiText = UiText.Res(R.string.maintenance_pix_error_save_failed),
                                    error = resolveString(R.string.maintenance_pix_error_save_failed)
                                )
                            }
                            return@launch
                        }
                    }
                } else {
                    try {
                        val expense = Expense(
                            id = state.editingExpenseId ?: "",
                            userId = currentUserId,
                            category = "manutencao",
                            title = "Manutenção: $trimmedPartName",
                            vendor = companyName,
                            amount = amountDecimal,
                            odometerKm = lastChangeKmDecimal.takeIf { it > BigDecimal.ZERO },
                            description = state.notes.trim().takeIf { it.isNotBlank() },
                            paymentMethod = state.paymentMethod,
                            receiptNumber = state.receiptNumber.trim().takeIf { it.isNotBlank() },
                            occurredAt = finalOffsetDateTime,
                            partBrand = state.partBrand.trim().takeIf { it.isNotBlank() },
                            partModel = state.partModel.trim().takeIf { it.isNotBlank() },
                            companyId = state.selectedCompanyId?.takeIf { it.isNotBlank() },
                            cardId = state.cardPaymentData?.cardId,
                            cardBrand = state.cardPaymentData?.cardBrand,
                            cardOperator = state.cardPaymentData?.cardOperator,
                            cardDueDay = state.cardPaymentData?.cardDueDay,
                            installmentGroupId = state.cardPaymentData?.installmentGroupId,
                            installmentNumber = if (state.cardPaymentData?.isInstallment == true) 1 else null,
                            installmentTotal = state.cardPaymentData?.installmentTotal
                        )

                        if (state.editingExpenseId.isNullOrBlank()) {
                            val createdExpense = expenseRepository.createExpense(expense)
                            savedExpenseId = createdExpense.id
                            _uiState.update { it.copy(editingExpenseId = savedExpenseId) }
                        } else {
                            val updatedExpense = expenseRepository.updateExpense(expense)
                            savedExpenseId = updatedExpense.id
                        }

                        if (!state.editingExpenseId.isNullOrBlank() &&
                            state.paymentMethod != "pix" &&
                            hadActiveSettlement &&
                            saga != null
                        ) {
                            saga.abortAndRevert(
                                expenseId = state.editingExpenseId,
                                reversalOperationId = MaintenancePaymentSaga.derivedOpId(
                                    "pix-to-other",
                                    "${state.editingExpenseId}:${UUID.randomUUID()}"
                                ),
                                note = "Estorno por alteração de PIX para ${state.paymentMethod}"
                            )
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.w("PartMaintViewModel", "Erro ao salvar despesa vinculada: ${e::class.simpleName}")
                    }
                }
            }

            // 3. Salvar Registro de Monitoramento de Peça (PartMaintenance)
            val part = PartMaintenance(
                id = partIdToUse,
                userId = currentUserId,
                partName = trimmedPartName,
                lifeKm = lifeKmDecimal,
                lastChangeKm = lastChangeKmDecimal,
                lastChangeAt = finalOffsetDateTime,
                companyId = state.selectedCompanyId?.takeIf { it.isNotBlank() },
                partProductId = state.selectedPartProductId?.takeIf { it.isNotBlank() },
                expenseId = savedExpenseId ?: existingPart?.expenseId
            )

            try {
                partRepository.savePartMaintenance(part)
                if (pixSagaActive && saga != null && activeExpenseIdForSaga.isNotBlank()) {
                    saga.confirm(activeExpenseIdForSaga)
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isFormOpen = false,
                        editingPartId = null,
                        editingExpenseId = null,
                        targetPartIdForNewCycle = null,
                        paymentSource = null,
                        originalSettlement = null,
                        pendingExpenseId = null,
                        pendingOperationId = null,
                        message = if (state.editingPartId != null) "Manutenção atualizada com sucesso!" else "Manutenção lançada com sucesso!"
                    )
                }
                loadData()
                onSuccess()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("PartMaintViewModel", "Erro ao salvar manutenção: ${e::class.simpleName}")
                if (pixSagaActive && saga != null && activeExpenseIdForSaga.isNotBlank()) {
                    if (createdRemoteExpenseInThisAttempt) {
                        try {
                            expenseRepository.deleteExpense(activeExpenseIdForSaga)
                        } catch (dc: CancellationException) {
                            throw dc
                        } catch (_: Exception) {
                        }
                    }
                    try {
                        val isEditingExistingExpense = !state.editingExpenseId.isNullOrBlank()
                        val previousSettlement = state.originalSettlement
                        if (isEditingExistingExpense && previousSettlement != null && previousSettlement.status != SettlementStatus.ABORTADA && source != null) {
                            saga.revertPixEdit(
                                previousSettlement = previousSettlement,
                                appliedSource = source,
                                reversalOperationId = MaintenancePaymentSaga.derivedOpId("revert-edit-part", activeOpIdForSaga)
                            )
                        } else {
                            saga.abortAndRevert(
                                expenseId = activeExpenseIdForSaga,
                                reversalOperationId = MaintenancePaymentSaga.derivedOpId("abort-part", activeOpIdForSaga)
                            )
                        }
                    } catch (ac: CancellationException) {
                        throw ac
                    } catch (ae: Exception) {
                        Log.w("PartMaintViewModel", "Erro ao compensar pagamento PIX: ${ae::class.simpleName}")
                    }
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        pendingExpenseId = null,
                        pendingOperationId = null,
                        errorUiText = UiText.Res(R.string.maintenance_error_save_part),
                        error = resolveString(R.string.maintenance_error_save_part)
                    )
                }
            }
        }
    }

    fun deletePartMaintenance(partId: String, onSuccess: () -> Unit = {}) {
        scope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val part = _uiState.value.parts.firstOrNull { it.id == partId }
            val expId = part?.expenseId

            // Exclui a peça de monitoramento primeiro para remover a dependência de chave estrangeira
            val success = partRepository.deletePartMaintenance(partId)
            if (success) {
                if (!expId.isNullOrBlank()) {
                    try {
                        expenseRepository.deleteExpense(expId)
                    } catch (e: Exception) {
                        Log.e("PartMaintViewModel", "Erro ao excluir despesa vinculada: ${e.message}", e)
                    }
                }
                _uiState.update {
                    it.copy(
                        isFormOpen = false,
                        editingPartId = null,
                        editingExpenseId = null,
                        message = "Peça excluída com sucesso!"
                    )
                }
                loadData()
                onSuccess()
            } else {
                _uiState.update { it.copy(isLoading = false, error = "Erro ao excluir peça.") }
            }
        }
    }

    fun initOrLoad(itemId: String?) {
        scope.launch {
            loadData()
            if (!itemId.isNullOrBlank()) {
                val partsList = partRepository.getPartMaintenances(currentUserId)
                val part = partsList.firstOrNull { it.id == itemId || it.expenseId == itemId }
                if (part != null) {
                    startEditing(part)
                } else {
                    try {
                        val exp = expenseRepository.getExpenseById(itemId)
                        if (exp != null) {
                            val cardData = if (exp.paymentMethod == "cartao" && exp.cardId != null) {
                                CardPaymentData(
                                    cardId = exp.cardId,
                                    cardBrand = exp.cardBrand,
                                    cardOperator = exp.cardOperator,
                                    cardDueDay = exp.cardDueDay,
                                    isInstallment = (exp.installmentTotal ?: 1) > 1,
                                    installmentTotal = exp.installmentTotal,
                                    firstInstallmentMonth = null,
                                    installmentGroupId = exp.installmentGroupId
                                )
                            } else null

                            val cleanedPartName = exp.title.removePrefix("Manutenção: ").trim()
                            val matchingPart = partsList.firstOrNull {
                                it.partName.trim().equals(cleanedPartName, ignoreCase = true)
                            }
                            val linkedProduct = matchingPart?.partProductId?.let { prodId ->
                                _uiState.value.partProducts.firstOrNull { it.id == prodId }
                            }
                            val loadedSettlement = try {
                                settlementRepository?.getByExpenseId(exp.id)
                            } catch (c: CancellationException) {
                                throw c
                            } catch (e: Exception) {
                                Log.w("PartMaintViewModel", "Erro ao carregar settlement: ${e::class.simpleName}")
                                null
                            }
                            val activeSettlement = loadedSettlement?.takeIf { it.status != SettlementStatus.ABORTADA }
                            val loadedSource = activeSettlement?.let {
                                PaymentSource(
                                    accountId = it.accountId,
                                    vaultId = it.vaultId,
                                    vaultAmount = it.vaultAmount,
                                    accountAmount = it.accountAmount
                                )
                            }

                            _uiState.update {
                                it.copy(
                                    isFormOpen = true,
                                    editingPartId = matchingPart?.id,
                                    editingExpenseId = exp.id,
                                    partName = cleanedPartName,
                                    lifeKm = matchingPart?.lifeKm?.toPlainString() ?: "10000",
                                    lastChangeKm = exp.odometerKm?.toPlainString()
                                        ?: matchingPart?.lastChangeKm?.toPlainString()
                                        ?: "",
                                    selectedCompanyId = exp.companyId ?: matchingPart?.companyId,
                                    selectedPartProductId = matchingPart?.partProductId,
                                    partBrand = exp.partBrand ?: linkedProduct?.brand ?: "",
                                    partModel = exp.partModel ?: linkedProduct?.model ?: "",
                                    totalAmountText = exp.amount.toPlainString(),
                                    lastChangeDateTime = exp.occurredAt.toLocalDateTime(),
                                    receiptNumber = exp.receiptNumber ?: "",
                                    notes = exp.description ?: "",
                                    paymentMethod = exp.paymentMethod,
                                    cardPaymentData = cardData,
                                    originalSettlement = activeSettlement,
                                    paymentSource = if (exp.paymentMethod == "pix") loadedSource else null
                                )
                            }
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        Log.w("PartMaintViewModel", "Erro ao carregar despesa: ${e::class.simpleName}")
                    }
                }
            }
        }
    }

    fun deleteCurrent(onSuccess: () -> Unit = {}) {
        val partId = _uiState.value.editingPartId
        val expId = _uiState.value.editingExpenseId
        if (partId != null) {
            deletePartMaintenance(partId, onSuccess)
        } else if (expId != null) {
            scope.launch {
                _uiState.update { it.copy(isLoading = true) }
                try {
                    val ok = expenseRepository.deleteExpense(expId)
                    if (ok) {
                        _uiState.update {
                            it.copy(
                                isFormOpen = false,
                                editingPartId = null,
                                editingExpenseId = null,
                                message = "Despesa de manutenção excluída com sucesso!"
                            )
                        }
                        loadData()
                        onSuccess()
                    } else {
                        _uiState.update { it.copy(isLoading = false, error = "Erro ao excluir despesa.") }
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    Log.w("PartMaintViewModel", "Erro ao excluir despesa: ${e::class.simpleName}")
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorUiText = UiText.Res(R.string.maintenance_error_delete_expense),
                            error = resolveString(R.string.maintenance_error_delete_expense)
                        )
                    }
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(message = null, error = null, errorUiText = null) }
    }
}
