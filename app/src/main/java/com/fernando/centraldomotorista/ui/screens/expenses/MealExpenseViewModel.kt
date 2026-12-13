package com.fernando.centraldomotorista.ui.screens.expenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.LogisticPrimeApplication
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CardBrand
import com.fernando.centraldomotorista.data.model.CardOperator
import com.fernando.centraldomotorista.data.model.Company
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.remote.supabase
import com.fernando.centraldomotorista.data.repository.CompanyRepository
import com.fernando.centraldomotorista.data.repository.CreditCardRepository
import com.fernando.centraldomotorista.data.repository.ExpenseRepository
import com.fernando.centraldomotorista.data.repository.costcenter.ExpenseSettlementCoordinator
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementExecutionResult
import com.fernando.centraldomotorista.di.CostCenterEntryPoint
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import dagger.hilt.android.EntryPointAccessors
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId

data class MealExpenseUiState(
    val companies: List<Company> = emptyList(),
    val creditCards: List<CreditCard> = emptyList(),
    val cardBrands: List<CardBrand> = emptyList(),
    val cardOperators: List<CardOperator> = emptyList(),
    val isLoadingData: Boolean = false,
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    // Fields
    val selectedCompanyId: String? = null,
    val selectedMealType: String = "Almoço", // "Café Manhã", "Almoço", "Lanche", "Jantar"
    val title: String = "", // O que foi comprado (ex: Almoço, lanche...)
    val amountText: String = "", // Valor total pago
    val dateTime: LocalDateTime = LocalDateTime.now(),
    val notes: String = "", // Observação (opcional)
    val paymentMethod: String = "pix", // "pix", "cartao", "dinheiro"
    val cardPaymentData: CardPaymentData? = null,
    val isAddCompanyDialogOpen: Boolean = false,
    val editingExpenseId: String? = null,
    val availableAccounts: List<BankAccount> = emptyList(),
    val availableVaults: List<VaultOption> = emptyList(),
    val debitCardLinkedAccountIds: Map<String, String> = emptyMap(),
    val paymentSource: PaymentSource? = null,
    val originalSettlement: ExpenseSettlement? = null,
    val pendingExpenseId: String? = null,
    val pendingOperationId: String? = null,
    val requestShowSourceSheet: Boolean = false
)

class MealExpenseViewModel(
    private val expenseRepository: ExpenseRepository = ExpenseRepository(),
    private val companyRepository: CompanyRepository = CompanyRepository(),
    private val creditCardRepository: CreditCardRepository = CreditCardRepository(),
    private val settlementCoordinatorParam: ExpenseSettlementCoordinator? = null
) : ViewModel() {

    private val settlementCoordinator: ExpenseSettlementCoordinator? by lazy {
        settlementCoordinatorParam ?: LogisticPrimeApplication.appContext?.let { ctx ->
            runCatching { EntryPointAccessors.fromApplication(ctx, CostCenterEntryPoint::class.java) }
                .getOrNull()?.expenseSettlementCoordinator()
        }
    }

    private val _uiState = MutableStateFlow(MealExpenseUiState())
    val uiState: StateFlow<MealExpenseUiState> = _uiState.asStateFlow()

    private val currentUserId: String
        get() = supabase.auth.currentUserOrNull()?.id ?: "anonymous"

    init {
        loadInitialData()
    }

    fun initOrLoad(itemId: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingData = true, error = null) }
            try {
                val companies = companyRepository.getCompanies(currentUserId)
                val cards = creditCardRepository.getCreditCards(currentUserId)
                val brands = creditCardRepository.getCardBrands(currentUserId)
                val operators = creditCardRepository.getCardOperators(currentUserId)

                var editExpense: Expense? = null
                if (!itemId.isNullOrBlank()) {
                    editExpense = expenseRepository.getExpenseById(itemId)
                }

                if (editExpense != null) {
                    val cardData = if (editExpense.paymentMethod == "cartao" || editExpense.paymentMethod == "card") {
                        CardPaymentData(
                            cardId = editExpense.cardId ?: "",
                            cardBrand = editExpense.cardBrand,
                            cardOperator = editExpense.cardOperator,
                            cardDueDay = editExpense.cardDueDay,
                            isInstallment = (editExpense.installmentTotal ?: 1) > 1,
                            installmentTotal = editExpense.installmentTotal,
                            firstInstallmentMonth = null,
                            installmentGroupId = editExpense.installmentGroupId
                        )
                    } else null

                    val zone = ZoneId.systemDefault()
                    val dt = editExpense.occurredAt.atZoneSameInstant(zone).toLocalDateTime()
                    val cents = editExpense.amount.multiply(BigDecimal(100)).toLong()
                    val sources = settlementCoordinator?.loadSources()
                    val origSettlement = settlementCoordinator?.loadSettlementForExpense(editExpense.id)
                    val restoredSource = origSettlement?.takeIf { it.status != SettlementStatus.ABORTADA }?.let {
                        PaymentSource(it.accountId, it.vaultId, it.vaultAmount, it.accountAmount)
                    }

                    _uiState.update {
                        it.copy(
                            companies = companies,
                            creditCards = cards,
                            cardBrands = brands,
                            cardOperators = operators,
                            editingExpenseId = editExpense.id,
                            selectedCompanyId = editExpense.companyId ?: companies.firstOrNull { c -> c.name == editExpense.vendor }?.id,
                            selectedMealType = editExpense.mealType ?: "Almoço",
                            title = editExpense.title,
                            amountText = cents.toString(),
                            dateTime = dt,
                            notes = editExpense.description ?: "",
                            paymentMethod = if (editExpense.paymentMethod == "cartao" || editExpense.paymentMethod == "card") "cartao" else editExpense.paymentMethod,
                            cardPaymentData = cardData,
                            availableAccounts = sources?.accounts.orEmpty(),
                            availableVaults = sources?.vaults.orEmpty(),
                            debitCardLinkedAccountIds = sources?.debitLinks.orEmpty(),
                            originalSettlement = origSettlement,
                            paymentSource = restoredSource,
                            isLoadingData = false
                        )
                    }
                } else {
                    loadInitialData()
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingData = false,
                        error = "Erro ao carregar dados: ${e.message}"
                    )
                }
            }
        }
    }

    fun loadInitialData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingData = true, error = null) }
            try {
                val companies = companyRepository.getCompanies(currentUserId)
                val cards = creditCardRepository.getCreditCards(currentUserId)
                val brands = creditCardRepository.getCardBrands(currentUserId)
                val operators = creditCardRepository.getCardOperators(currentUserId)
                val sources = settlementCoordinator?.loadSources()

                _uiState.update {
                    it.copy(
                        companies = companies,
                        creditCards = cards,
                        cardBrands = brands,
                        cardOperators = operators,
                        availableAccounts = sources?.accounts.orEmpty(),
                        availableVaults = sources?.vaults.orEmpty(),
                        debitCardLinkedAccountIds = sources?.debitLinks.orEmpty(),
                        selectedCompanyId = it.selectedCompanyId ?: companies.firstOrNull()?.id,
                        isLoadingData = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingData = false,
                        error = "Erro ao carregar dados: ${e.message}"
                    )
                }
            }
        }
    }

    fun onCompanySelected(companyId: String?) {
        _uiState.update { it.copy(selectedCompanyId = companyId) }
    }

    fun onMealTypeSelected(mealType: String) {
        _uiState.update { it.copy(selectedMealType = mealType) }
    }

    fun onTitleChanged(title: String) {
        _uiState.update { it.copy(title = title) }
    }

    fun onAmountChanged(amount: String) {
        val digitsOnly = amount.filter { it.isDigit() }
        _uiState.update { it.copy(amountText = digitsOnly) }
    }

    fun onDateTimeChanged(dateTime: LocalDateTime) {
        _uiState.update { it.copy(dateTime = dateTime) }
    }

    fun onNotesChanged(notes: String) {
        _uiState.update { it.copy(notes = notes) }
    }

    fun onPaymentMethodChanged(method: String) {
        _uiState.update {
            it.copy(
                paymentMethod = method,
                paymentSource = if (method == "pix") it.paymentSource else null
            )
        }
    }

    fun onPaymentSourceConfirmed(source: PaymentSource) {
        _uiState.update { it.copy(paymentSource = source, requestShowSourceSheet = false, error = null) }
    }

    fun onPaymentSourceCancelled() {
        _uiState.update { it.copy(paymentSource = null, requestShowSourceSheet = false) }
    }

    fun consumeSourceSheetRequest() {
        _uiState.update { it.copy(requestShowSourceSheet = false) }
    }

    fun linkDebitCardToAccount(cardId: String, accountId: String) {
        viewModelScope.launch {
            settlementCoordinator?.linkDebitCard(cardId, accountId)
            _uiState.update {
                it.copy(debitCardLinkedAccountIds = it.debitCardLinkedAccountIds + (cardId to accountId))
            }
        }
    }

    fun onCardPaymentDataChanged(data: CardPaymentData?) {
        _uiState.update { it.copy(cardPaymentData = data, paymentSource = null) }
    }

    fun openAddCompanyDialog() {
        _uiState.update { it.copy(isAddCompanyDialogOpen = true) }
    }

    fun closeAddCompanyDialog() {
        _uiState.update { it.copy(isAddCompanyDialogOpen = false) }
    }

    fun addQuickCompany(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                val newCompany = Company(
                    id = "",
                    userId = currentUserId,
                    name = name.trim()
                )
                val created = companyRepository.saveCompany(newCompany)
                val updatedCompanies = companyRepository.getCompanies(currentUserId)
                _uiState.update {
                    it.copy(
                        companies = updatedCompanies,
                        selectedCompanyId = created.id,
                        isAddCompanyDialogOpen = false,
                        message = "Empresa '${created.name}' criada com sucesso!"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "Erro ao cadastrar empresa: ${e.message}") }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    fun saveMealExpense(onSuccess: () -> Unit) {
        val state = _uiState.value
        val amountInCents = state.amountText.toLongOrNull() ?: 0L
        val amount = BigDecimal(amountInCents).divide(BigDecimal(100))

        if (amount <= BigDecimal.ZERO) {
            _uiState.update { it.copy(error = "Informe um valor válido maior que zero.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                val selectedCompany = state.companies.firstOrNull { it.id == state.selectedCompanyId }
                val title = state.title.trim().ifBlank {
                    if (selectedCompany != null) "${state.selectedMealType} - ${selectedCompany.name}" else state.selectedMealType
                }

                val occurredAtOffset = state.dateTime
                    .atZone(ZoneId.systemDefault())
                    .toOffsetDateTime()

                val cardData = if (state.paymentMethod == "cartao") state.cardPaymentData else null
                val selectedCard = cardData?.cardId?.let { cid -> state.creditCards.firstOrNull { it.id == cid } }
                val coordinator = settlementCoordinator

                if (coordinator != null) {
                    val result = coordinator.executeWithSettlement(
                        isNewExpense = state.editingExpenseId.isNullOrBlank(),
                        existingExpenseId = state.editingExpenseId,
                        pendingExpenseId = state.pendingExpenseId,
                        pendingOperationId = state.pendingOperationId,
                        totalAmount = amount,
                        paymentMethod = state.paymentMethod,
                        selectedCard = selectedCard,
                        paymentSource = state.paymentSource,
                        originalSettlement = state.originalSettlement,
                        note = title,
                        persistRemote = { expId ->
                            val expense = Expense(
                                id = expId,
                                userId = currentUserId,
                                category = "alimentacao",
                                title = title,
                                vendor = selectedCompany?.name,
                                amount = amount,
                                description = state.notes.trim().takeIf { it.isNotBlank() },
                                paymentMethod = state.paymentMethod,
                                occurredAt = occurredAtOffset,
                                companyId = state.selectedCompanyId?.takeIf { it.isNotBlank() },
                                mealType = state.selectedMealType,
                                cardId = cardData?.cardId,
                                cardBrand = cardData?.cardBrand,
                                cardOperator = cardData?.cardOperator,
                                installmentGroupId = cardData?.installmentGroupId,
                                installmentNumber = if (cardData?.isInstallment == true) 1 else null,
                                installmentTotal = if (cardData?.isInstallment == true) cardData.installmentTotal else null,
                                cardDueDay = cardData?.cardDueDay
                            )
                            if (state.editingExpenseId.isNullOrBlank()) {
                                expenseRepository.createExpense(expense)
                            } else {
                                expenseRepository.updateExpense(expense)
                            }
                        }
                    )
                    when (result) {
                        is SettlementExecutionResult.NeedPaymentSource -> {
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    requestShowSourceSheet = true,
                                    error = "Confirme a conta de origem do pagamento."
                                )
                            }
                            return@launch
                        }
                        is SettlementExecutionResult.InsufficientBalance -> {
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    requestShowSourceSheet = true,
                                    error = "Saldo insuficiente na caixinha."
                                )
                            }
                            return@launch
                        }
                        is SettlementExecutionResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    pendingExpenseId = result.pendingExpenseId ?: it.pendingExpenseId,
                                    pendingOperationId = result.pendingOperationId ?: it.pendingOperationId,
                                    error = result.message
                                )
                            }
                            return@launch
                        }
                        is SettlementExecutionResult.Success -> Unit
                    }
                } else {
                    val expense = Expense(
                        id = state.editingExpenseId ?: "",
                        userId = currentUserId,
                        category = "alimentacao",
                        title = title,
                        vendor = selectedCompany?.name,
                        amount = amount,
                        description = state.notes.trim().takeIf { it.isNotBlank() },
                        paymentMethod = state.paymentMethod,
                        occurredAt = occurredAtOffset,
                        companyId = state.selectedCompanyId?.takeIf { it.isNotBlank() },
                        mealType = state.selectedMealType,
                        cardId = cardData?.cardId,
                        cardBrand = cardData?.cardBrand,
                        cardOperator = cardData?.cardOperator,
                        installmentGroupId = cardData?.installmentGroupId,
                        installmentNumber = if (cardData?.isInstallment == true) 1 else null,
                        installmentTotal = if (cardData?.isInstallment == true) cardData.installmentTotal else null,
                        cardDueDay = cardData?.cardDueDay
                    )

                    if (state.editingExpenseId.isNullOrBlank()) {
                        expenseRepository.createExpense(expense)
                    } else {
                        expenseRepository.updateExpense(expense)
                    }
                }

                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = if (state.editingExpenseId.isNullOrBlank()) "Despesa de alimentação salva com sucesso!" else "Despesa de alimentação atualizada com sucesso!"
                    )
                }
                onSuccess()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Erro ao salvar despesa: ${e.message}"
                    )
                }
            }
        }
    }
}
