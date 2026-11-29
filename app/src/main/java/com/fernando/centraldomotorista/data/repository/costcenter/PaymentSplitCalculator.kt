package com.fernando.centraldomotorista.data.repository.costcenter

import java.math.BigDecimal
import java.math.RoundingMode

data class PaymentSplit(
    val vaultAmount: BigDecimal,
    val accountAmount: BigDecimal
)

object PaymentSplitCalculator {

    private val zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    /**
     * Regra R13 — Pagamento dividido:
     * parteCaixinha = min(valorEscolhido, saldoDaCaixinha, valorDoPagamento), nunca negativa;
     * parteConta = valorDoPagamento - parteCaixinha.
     */
    fun split(
        total: BigDecimal,
        vaultBalance: BigDecimal,
        requestedVaultAmount: BigDecimal? = null
    ): PaymentSplit {
        val safeTotal = total.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val safeBalance = vaultBalance.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val maxFromVault = safeBalance.min(safeTotal)

        val chosenVault = requestedVaultAmount
            ?.setScale(2, RoundingMode.HALF_UP)
            ?.coerceIn(zero, maxFromVault)
            ?: maxFromVault

        val accountAmount = (safeTotal - chosenVault).setScale(2, RoundingMode.HALF_UP)
        return PaymentSplit(
            vaultAmount = chosenVault,
            accountAmount = accountAmount
        )
    }

    /**
     * Regra R10 + R13 — Edição de despesa PIX na mesma caixinha:
     * - Valor menor: reduz primeiro a parte da conta e só depois a da caixinha.
     * - Valor maior: o acréscimo usa R13 (caixinha até o saldo disponível atual, restante na conta).
     */
    fun recalculateOnAmountChange(
        originalVaultAmount: BigDecimal,
        originalAccountAmount: BigDecimal,
        newTotal: BigDecimal,
        currentVaultBalance: BigDecimal
    ): PaymentSplit {
        val safeVault = originalVaultAmount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val safeAccount = originalAccountAmount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val originalTotal = (safeVault + safeAccount).setScale(2, RoundingMode.HALF_UP)
        val safeNewTotal = newTotal.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)

        return when {
            safeNewTotal == originalTotal -> PaymentSplit(safeVault, safeAccount)
            safeNewTotal < originalTotal -> {
                val reduction = (originalTotal - safeNewTotal).setScale(2, RoundingMode.HALF_UP)
                val newAccount = (safeAccount - reduction).max(zero).setScale(2, RoundingMode.HALF_UP)
                val remainingReduction = (reduction - safeAccount).max(zero).setScale(2, RoundingMode.HALF_UP)
                val newVault = (safeVault - remainingReduction).max(zero).setScale(2, RoundingMode.HALF_UP)
                PaymentSplit(vaultAmount = newVault, accountAmount = newAccount)
            }
            else -> {
                val extra = (safeNewTotal - originalTotal).setScale(2, RoundingMode.HALF_UP)
                val extraSplit = split(total = extra, vaultBalance = currentVaultBalance)
                PaymentSplit(
                    vaultAmount = (safeVault + extraSplit.vaultAmount).setScale(2, RoundingMode.HALF_UP),
                    accountAmount = (safeAccount + extraSplit.accountAmount).setScale(2, RoundingMode.HALF_UP)
                )
            }
        }
    }
}
