package com.fernando.centraldomotorista.data.repository.costcenter

import com.fernando.centraldomotorista.data.model.BillingCycle
import com.fernando.centraldomotorista.util.VaultAllocationPreviewItem
import java.math.BigDecimal

data class ReserveConfirmResult(
    val appliedItems: List<VaultAllocationPreviewItem>,
    val totalDeposited: BigDecimal
)

data class ReserveUndoResult(
    val undoneCount: Int,
    val negativeBalanceVaultNames: List<String>
)

interface ReserveAllocationPort {
    suspend fun buildPreview(cycle: BillingCycle, netTotalAmount: BigDecimal): List<VaultAllocationPreviewItem>
    suspend fun confirm(
        cycleId: String,
        cycleNetTotal: BigDecimal,
        preview: List<VaultAllocationPreviewItem>
    ): ReserveConfirmResult
    suspend fun undo(cycleId: String): ReserveUndoResult
    suspend fun getAllocatedTotalForCycle(cycleId: String): BigDecimal
}
