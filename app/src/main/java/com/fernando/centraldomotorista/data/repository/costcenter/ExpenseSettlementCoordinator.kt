package com.fernando.centraldomotorista.data.repository.costcenter

import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import com.fernando.centraldomotorista.data.model.SettlementKind
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CostCenterSourcesSnapshot(
    val accounts: List<BankAccount> = emptyList(),
    val vaults: List<VaultOption> = emptyList(),
    val debitLinks: Map<String, String> = emptyMap()
)

sealed interface SettlementExecutionResult {
    data class Success(val savedExpense: Expense) : SettlementExecutionResult
    data object NeedPaymentSource : SettlementExecutionResult
    data class InsufficientBalance(
        val vaultId: String,
        val available: BigDecimal,
        val required: BigDecimal
    ) : SettlementExecutionResult
    data class Failure(
        val message: String,
        val pendingExpenseId: String? = null,
        val pendingOperationId: String? = null
    ) : SettlementExecutionResult
}

@Singleton
class ExpenseSettlementCoordinator @Inject constructor(
    private val bankAccountRepository: BankAccountRepository,
    private val vaultRepository: VaultRepository,
    private val ledgerRepository: LedgerRepository,
    private val settlementRepository: SettlementRepository,
    private val cardAccountLinkRepository: CardAccountLinkRepository,
    private val saga: MaintenancePaymentSaga
) {
    suspend fun loadSources(): CostCenterSourcesSnapshot {
        return try {
            val accounts = bankAccountRepository.observeActive().firstOrNull().orEmpty()
            val vaults = vaultRepository.observeActive().firstOrNull().orEmpty()
            val balances = vaultRepository.observeVaultBalances().firstOrNull().orEmpty()
                .associateBy { it.vaultId }
            val options = vaults.map { v ->
                VaultOption(v, balances[v.id]?.balance ?: v.initialBalance)
            }
            val links = cardAccountLinkRepository.observeAll().firstOrNull().orEmpty()
                .filter { it.deletedAt == null }
                .associate { it.cardId to it.accountId }
            CostCenterSourcesSnapshot(accounts, options, links)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            CostCenterSourcesSnapshot()
        }
    }

    suspend fun loadSettlementForExpense(expenseId: String): ExpenseSettlement? =
        runCatching { settlementRepository.getByExpenseId(expenseId) }.getOrNull()

    suspend fun linkDebitCard(cardId: String, accountId: String) {
        runCatching { cardAccountLinkRepository.link(cardId, accountId) }
    }

    suspend fun executeWithSettlement(
        isNewExpense: Boolean,
        existingExpenseId: String?,
        pendingExpenseId: String?,
        pendingOperationId: String?,
        totalAmount: BigDecimal,
        paymentMethod: String,
        selectedCard: CreditCard?,
        paymentSource: PaymentSource?,
        originalSettlement: ExpenseSettlement?,
        note: String,
        persistRemote: suspend (expenseIdToUse: String) -> Expense?
    ): SettlementExecutionResult {
        val isPix = paymentMethod.equals("pix", ignoreCase = true)
        val isDebitCard = paymentMethod.equals("cartao", ignoreCase = true) &&
            selectedCard?.cardType.equals("debito", ignoreCase = true)
        val requiresSettlement = (isPix || isDebitCard) && totalAmount > BigDecimal.ZERO

        val freshSources = if (requiresSettlement) loadSources() else CostCenterSourcesSnapshot()
        val activeAccounts = freshSources.accounts.filter { it.active && it.deletedAt == null }

        if (requiresSettlement && activeAccounts.isNotEmpty()) {
            if (paymentSource == null) {
                return SettlementExecutionResult.NeedPaymentSource
            }

            val creditBack = if (originalSettlement != null &&
                originalSettlement.status != SettlementStatus.ABORTADA &&
                originalSettlement.vaultId == paymentSource.vaultId
            ) {
                originalSettlement.vaultAmount
            } else BigDecimal.ZERO

            if (paymentSource.vaultId != null && paymentSource.vaultAmount > BigDecimal.ZERO) {
                val freshBal = runCatching { ledgerRepository.getVaultBalance(paymentSource.vaultId) }.getOrNull()
                if (freshBal != null && freshBal.add(creditBack) < paymentSource.vaultAmount) {
                    return SettlementExecutionResult.InsufficientBalance(
                        vaultId = paymentSource.vaultId,
                        available = freshBal,
                        required = paymentSource.vaultAmount
                    )
                }
            }

            val expId = existingExpenseId ?: pendingExpenseId ?: UUID.randomUUID().toString()
            val opId = pendingOperationId ?: UUID.randomUUID().toString()
            val kind = if (isDebitCard) SettlementKind.DEBITO else SettlementKind.PIX

            val localRes = if (isNewExpense) {
                saga.beginLocalPixPayment(
                    expenseId = expId,
                    operationId = opId,
                    totalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP),
                    source = paymentSource,
                    note = note,
                    kind = kind
                )
            } else {
                saga.applyPixEdit(
                    expenseId = expId,
                    operationId = opId,
                    newTotalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP),
                    source = paymentSource,
                    note = note,
                    kind = kind
                )
            }

            when (localRes) {
                is LocalStepResult.InsufficientBalance -> {
                    return SettlementExecutionResult.InsufficientBalance(
                        vaultId = localRes.vaultId,
                        available = localRes.available,
                        required = localRes.required
                    )
                }
                is LocalStepResult.Recorded -> Unit
            }

            suspend fun rollbackOnFailure() {
                if (!isNewExpense && originalSettlement != null && originalSettlement.status != SettlementStatus.ABORTADA) {
                    saga.revertPixEdit(
                        previousSettlement = originalSettlement,
                        appliedSource = paymentSource,
                        reversalOperationId = UUID.randomUUID().toString(),
                        note = note
                    )
                } else {
                    saga.abortAndRevert(expId, UUID.randomUUID().toString(), note)
                }
            }

            return try {
                val saved = persistRemote(expId)
                if (saved != null) {
                    saga.confirm(expId)
                    SettlementExecutionResult.Success(saved)
                } else {
                    rollbackOnFailure()
                    SettlementExecutionResult.Failure("Não foi possível salvar a despesa. Tente novamente.")
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                rollbackOnFailure()
                SettlementExecutionResult.Failure(
                    message = e.message ?: "Erro ao salvar despesa.",
                    pendingExpenseId = expId,
                    pendingOperationId = opId
                )
            }
        } else {
            return try {
                val saved = persistRemote(existingExpenseId ?: "")
                    ?: return SettlementExecutionResult.Failure("Erro ao salvar despesa.")
                if (!isNewExpense && originalSettlement != null && originalSettlement.status != SettlementStatus.ABORTADA) {
                    saga.abortAndRevert(
                        expenseId = saved.id,
                        reversalOperationId = UUID.randomUUID().toString(),
                        note = "Troca de forma de pagamento"
                    )
                }
                SettlementExecutionResult.Success(saved)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                SettlementExecutionResult.Failure(e.message ?: "Erro ao salvar despesa.")
            }
        }
    }
}
