package com.fernando.centraldomotorista.data.repository.costcenter

import androidx.room.withTransaction
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.model.ExpenseSettlement
import com.fernando.centraldomotorista.data.model.LedgerRefType
import com.fernando.centraldomotorista.data.model.SettlementKind
import com.fernando.centraldomotorista.data.model.SettlementStatus
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.sync.SyncScheduler
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface LocalStepResult {
    data class Recorded(val settlement: ExpenseSettlement) : LocalStepResult
    data class InsufficientBalance(
        val vaultId: String,
        val available: BigDecimal,
        val required: BigDecimal
    ) : LocalStepResult
}

data class ReconcileResult(
    val checked: Int,
    val confirmed: Int,
    val aborted: Int,
    val networkErrors: Int
)

@Singleton
class MaintenancePaymentSaga @Inject constructor(
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val userSession: UserSession,
    private val ledgerRepository: LedgerRepository,
    private val settlementRepository: SettlementRepository,
    private val syncScheduler: SyncScheduler
) {
    internal var nowProvider: () -> Instant = { Instant.now() }

    private fun requireUserId(): String =
        userSession.currentUserId() ?: throw IllegalStateException("Sem sessão ativa")

    suspend fun beginLocalPixPayment(
        expenseId: String,
        operationId: String,
        totalAmount: BigDecimal,
        source: PaymentSource,
        note: String? = null,
        kind: SettlementKind = SettlementKind.PIX
    ): LocalStepResult {
        val userId = requireUserId()
        val now = nowProvider()
        val db = localDatabaseProvider.current()
        val safeTotal = totalAmount.setScale(2, RoundingMode.HALF_UP)

        val result = try {
            db.withTransaction {
                val existing = db.expenseSettlementDao().getByExpenseId(expenseId)?.toDomain()
                if (existing != null &&
                    existing.operationId == operationId &&
                    (existing.status == SettlementStatus.PENDENTE_DESPESA ||
                        existing.status == SettlementStatus.CONFIRMADA)
                ) {
                    return@withTransaction LocalStepResult.Recorded(existing)
                }

                val settlement = ExpenseSettlement(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    userId = userId,
                    expenseId = expenseId,
                    kind = kind,
                    accountId = source.accountId,
                    vaultId = source.vaultId,
                    amount = safeTotal,
                    vaultAmount = source.vaultAmount,
                    accountAmount = source.accountAmount,
                    status = SettlementStatus.PENDENTE_DESPESA,
                    operationId = operationId,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
                val saved = settlementRepository.saveInTransaction(db, userId, settlement, now)

                if (source.vaultAmount > BigDecimal.ZERO && source.vaultId != null) {
                    ledgerRepository.registrarPagamentoInTransaction(
                        db = db,
                        userId = userId,
                        refType = LedgerRefType.DESPESA,
                        refId = expenseId,
                        vaultId = source.vaultId,
                        vaultAmount = source.vaultAmount,
                        occurredAt = now,
                        note = note,
                        operationId = operationId
                    )
                }
                LocalStepResult.Recorded(saved)
            }
        } catch (e: InsufficientVaultBalance) {
            return LocalStepResult.InsufficientBalance(e.vaultId, e.available, e.required)
        }

        notifyAfterMutation(syncScheduler)
        return result
    }

    suspend fun applyPixEdit(
        expenseId: String,
        operationId: String,
        newTotalAmount: BigDecimal,
        source: PaymentSource,
        note: String? = null,
        kind: SettlementKind = SettlementKind.PIX
    ): LocalStepResult {
        val userId = requireUserId()
        val now = nowProvider()
        val db = localDatabaseProvider.current()
        val safeTotal = newTotalAmount.setScale(2, RoundingMode.HALF_UP)

        val result = try {
            db.withTransaction {
                val existing = db.expenseSettlementDao().getByExpenseId(expenseId)?.toDomain()
                if (existing == null || existing.status == SettlementStatus.ABORTADA) {
                    val settlement = ExpenseSettlement(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        userId = userId,
                        expenseId = expenseId,
                        kind = kind,
                        accountId = source.accountId,
                        vaultId = source.vaultId,
                        amount = safeTotal,
                        vaultAmount = source.vaultAmount,
                        accountAmount = source.accountAmount,
                        status = SettlementStatus.PENDENTE_DESPESA,
                        operationId = operationId,
                        createdAt = existing?.createdAt ?: now,
                        updatedAt = now
                    )
                    val saved = settlementRepository.saveInTransaction(db, userId, settlement, now)
                    if (source.vaultAmount > BigDecimal.ZERO && source.vaultId != null) {
                        ledgerRepository.registrarPagamentoInTransaction(
                            db = db,
                            userId = userId,
                            refType = LedgerRefType.DESPESA,
                            refId = expenseId,
                            vaultId = source.vaultId,
                            vaultAmount = source.vaultAmount,
                            occurredAt = now,
                            note = note,
                            operationId = operationId
                        )
                    }
                    return@withTransaction LocalStepResult.Recorded(saved)
                }

                if (existing.operationId == operationId &&
                    (existing.status == SettlementStatus.PENDENTE_DESPESA ||
                        existing.status == SettlementStatus.CONFIRMADA)
                ) {
                    return@withTransaction LocalStepResult.Recorded(existing)
                }

                if (existing.vaultId == source.vaultId) {
                    if (source.vaultId != null) {
                        val delta = (source.vaultAmount - existing.vaultAmount).setScale(2, RoundingMode.HALF_UP)
                        if (delta > BigDecimal.ZERO) {
                            ledgerRepository.registrarPagamentoInTransaction(
                                db = db,
                                userId = userId,
                                refType = LedgerRefType.DESPESA,
                                refId = expenseId,
                                vaultId = source.vaultId,
                                vaultAmount = delta,
                                occurredAt = now,
                                note = note,
                                operationId = derivedOpId(operationId, "delta-up")
                            )
                        } else if (delta < BigDecimal.ZERO) {
                            ledgerRepository.registrarAjustePositivoInTransaction(
                                db = db,
                                userId = userId,
                                refType = LedgerRefType.DESPESA,
                                refId = expenseId,
                                vaultId = source.vaultId,
                                amount = delta.abs(),
                                occurredAt = now,
                                note = note ?: "Ajuste por redução da despesa",
                                operationId = derivedOpId(operationId, "delta-down")
                            )
                        }
                    }
                } else {
                    if (existing.vaultId != null) {
                        ledgerRepository.estornarPorReferenciaInTransaction(
                            db = db,
                            userId = userId,
                            refType = LedgerRefType.DESPESA,
                            refId = expenseId,
                            occurredAt = now,
                            note = note ?: "Estorno por troca de caixinha",
                            operationId = derivedOpId(operationId, "revert-old")
                        )
                    }
                    if (source.vaultId != null && source.vaultAmount > BigDecimal.ZERO) {
                        ledgerRepository.registrarPagamentoInTransaction(
                            db = db,
                            userId = userId,
                            refType = LedgerRefType.DESPESA,
                            refId = expenseId,
                            vaultId = source.vaultId,
                            vaultAmount = source.vaultAmount,
                            occurredAt = now,
                            note = note,
                            operationId = derivedOpId(operationId, "new-vault")
                        )
                    }
                }

                val updated = existing.copy(
                    accountId = source.accountId,
                    vaultId = source.vaultId,
                    amount = safeTotal,
                    vaultAmount = source.vaultAmount,
                    accountAmount = source.accountAmount,
                    status = SettlementStatus.PENDENTE_DESPESA,
                    operationId = operationId,
                    updatedAt = now
                )
                val saved = settlementRepository.saveInTransaction(db, userId, updated, now)
                LocalStepResult.Recorded(saved)
            }
        } catch (e: InsufficientVaultBalance) {
            return LocalStepResult.InsufficientBalance(e.vaultId, e.available, e.required)
        }

        notifyAfterMutation(syncScheduler)
        return result
    }

    suspend fun confirm(expenseId: String) {
        val userId = userSession.currentUserId()
        val now = nowProvider()
        val db = localDatabaseProvider.current()
        var changed = false
        db.withTransaction {
            val existing = db.expenseSettlementDao().getByExpenseId(expenseId)?.toDomain() ?: return@withTransaction
            if (existing.status != SettlementStatus.CONFIRMADA) {
                settlementRepository.saveInTransaction(
                    db = db,
                    userId = userId ?: existing.userId,
                    settlement = existing.copy(status = SettlementStatus.CONFIRMADA),
                    now = now
                )
                changed = true
            }
        }
        if (changed) {
            notifyAfterMutation(syncScheduler)
        }
    }

    suspend fun revertPixEdit(
        previousSettlement: ExpenseSettlement,
        appliedSource: PaymentSource,
        reversalOperationId: String,
        note: String? = null
    ) {
        val userId = userSession.currentUserId()
        val now = nowProvider()
        val db = localDatabaseProvider.current()
        var changed = false
        db.withTransaction {
            val existing = db.expenseSettlementDao().getByExpenseId(previousSettlement.expenseId)?.toDomain()
            val effectiveUserId = userId ?: existing?.userId ?: previousSettlement.userId
            val effectiveNote = note ?: "Reversão de edição PIX cancelada"

            if (appliedSource.vaultId == previousSettlement.vaultId) {
                if (appliedSource.vaultId != null) {
                    val delta = (appliedSource.vaultAmount - previousSettlement.vaultAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                    if (delta > BigDecimal.ZERO) {
                        val adj = ledgerRepository.registrarAjustePositivoInTransaction(
                            db = db,
                            userId = effectiveUserId,
                            refType = LedgerRefType.DESPESA,
                            refId = previousSettlement.expenseId,
                            vaultId = appliedSource.vaultId,
                            amount = delta,
                            occurredAt = now,
                            note = effectiveNote,
                            operationId = derivedOpId(reversalOperationId, "undo-delta-up")
                        )
                        if (adj != null) changed = true
                    } else if (delta < BigDecimal.ZERO) {
                        val deb = ledgerRepository.registrarPagamentoInTransaction(
                            db = db,
                            userId = effectiveUserId,
                            refType = LedgerRefType.DESPESA,
                            refId = previousSettlement.expenseId,
                            vaultId = appliedSource.vaultId,
                            vaultAmount = delta.abs(),
                            occurredAt = now,
                            note = effectiveNote,
                            operationId = derivedOpId(reversalOperationId, "undo-delta-down")
                        )
                        if (deb != null) changed = true
                    }
                }
            } else {
                if (appliedSource.vaultId != null && appliedSource.vaultAmount > BigDecimal.ZERO) {
                    val adj = ledgerRepository.registrarAjustePositivoInTransaction(
                        db = db,
                        userId = effectiveUserId,
                        refType = LedgerRefType.DESPESA,
                        refId = previousSettlement.expenseId,
                        vaultId = appliedSource.vaultId,
                        amount = appliedSource.vaultAmount,
                        occurredAt = now,
                        note = effectiveNote,
                        operationId = derivedOpId(reversalOperationId, "undo-new-vault")
                    )
                    if (adj != null) changed = true
                }
                if (previousSettlement.vaultId != null && previousSettlement.vaultAmount > BigDecimal.ZERO) {
                    val deb = ledgerRepository.registrarPagamentoInTransaction(
                        db = db,
                        userId = effectiveUserId,
                        refType = LedgerRefType.DESPESA,
                        refId = previousSettlement.expenseId,
                        vaultId = previousSettlement.vaultId,
                        vaultAmount = previousSettlement.vaultAmount,
                        occurredAt = now,
                        note = effectiveNote,
                        operationId = derivedOpId(reversalOperationId, "restore-old-vault")
                    )
                    if (deb != null) changed = true
                }
            }

            val needsSettlementRestore = existing == null ||
                existing.operationId != previousSettlement.operationId ||
                existing.status != previousSettlement.status ||
                existing.amount.compareTo(previousSettlement.amount) != 0 ||
                existing.vaultAmount.compareTo(previousSettlement.vaultAmount) != 0 ||
                existing.accountAmount.compareTo(previousSettlement.accountAmount) != 0 ||
                existing.vaultId != previousSettlement.vaultId ||
                existing.accountId != previousSettlement.accountId
            if (needsSettlementRestore) {
                settlementRepository.saveInTransaction(
                    db = db,
                    userId = effectiveUserId,
                    settlement = previousSettlement,
                    now = now
                )
                changed = true
            }
        }
        if (changed) {
            notifyAfterMutation(syncScheduler)
        }
    }

    suspend fun abortAndRevert(
        expenseId: String,
        reversalOperationId: String,
        note: String? = null
    ) {
        val userId = userSession.currentUserId()
        val now = nowProvider()
        val db = localDatabaseProvider.current()
        var changed = false
        db.withTransaction {
            val existing = db.expenseSettlementDao().getByExpenseId(expenseId)?.toDomain()
            val effectiveUserId = userId ?: existing?.userId ?: return@withTransaction
            val reversals = ledgerRepository.estornarPorReferenciaInTransaction(
                db = db,
                userId = effectiveUserId,
                refType = LedgerRefType.DESPESA,
                refId = expenseId,
                occurredAt = now,
                note = note ?: "Estorno de pagamento cancelado",
                operationId = reversalOperationId
            )
            if (reversals.isNotEmpty()) {
                changed = true
            }
            if (existing != null && existing.status != SettlementStatus.ABORTADA) {
                settlementRepository.saveInTransaction(
                    db = db,
                    userId = effectiveUserId,
                    settlement = existing.copy(status = SettlementStatus.ABORTADA),
                    now = now
                )
                changed = true
            }
        }
        if (changed) {
            notifyAfterMutation(syncScheduler)
        }
    }

    suspend fun reconcilePending(
        expenseApi: ExpenseApi,
        minAgeSeconds: Long = 600L
    ): ReconcileResult {
        val userId = userSession.currentUserId()
        if (userId.isNullOrBlank()) {
            return ReconcileResult(checked = 0, confirmed = 0, aborted = 0, networkErrors = 0)
        }

        val now = nowProvider()
        val cutoff = now.minusSeconds(minAgeSeconds)
        val db = localDatabaseProvider.current()
        val pending = db.expenseSettlementDao().getPendingExpenseSettlements(userId)
            .map { it.toDomain() }
            .filter { !it.updatedAt.isAfter(cutoff) }

        var confirmed = 0
        var aborted = 0
        var networkErrors = 0

        for (settlement in pending) {
            try {
                val remote = expenseApi.getExpenseById("eq.${settlement.expenseId}")
                if (remote.isNotEmpty()) {
                    confirm(settlement.expenseId)
                    confirmed++
                } else {
                    abortAndRevert(
                        expenseId = settlement.expenseId,
                        reversalOperationId = derivedOpId("reconcile", settlement.operationId),
                        note = "Estorno automático por conciliação"
                    )
                    aborted++
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                networkErrors++
            }
        }

        return ReconcileResult(
            checked = pending.size,
            confirmed = confirmed,
            aborted = aborted,
            networkErrors = networkErrors
        )
    }

    companion object {
        fun derivedOpId(base: String, suffix: String): String =
            UUID.nameUUIDFromBytes("$base|$suffix".toByteArray()).toString()

        fun isDuplicateRemoteError(t: Throwable): Boolean {
            if (t is HttpException && t.code() == 409) return true
            val msg = t.message.orEmpty()
            return msg.contains("23505") || msg.contains("duplicate key", ignoreCase = true)
        }

        fun isNetworkRemoteError(t: Throwable): Boolean {
            if (t is IOException) return true
            if (t is HttpException && t.code() >= 500) return true
            return false
        }
    }
}
