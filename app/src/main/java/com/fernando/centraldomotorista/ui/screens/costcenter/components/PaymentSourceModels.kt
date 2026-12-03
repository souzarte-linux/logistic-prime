package com.fernando.centraldomotorista.ui.screens.costcenter.components

import com.fernando.centraldomotorista.data.model.Vault
import java.math.BigDecimal
import java.math.RoundingMode

data class PaymentSource(
    val accountId: String?,
    val vaultId: String?,
    val vaultAmount: BigDecimal,
    val accountAmount: BigDecimal
)

data class VaultOption(
    val vault: Vault,
    val balance: BigDecimal
)

sealed interface BalanceCheck {
    data object Ok : BalanceCheck
    data class Insufficient(
        val balance: BigDecimal,
        val required: BigDecimal,
        val shortfall: BigDecimal
    ) : BalanceCheck
}

object PaymentSourceValidator {
    fun check(
        amount: BigDecimal?,
        vaultBalance: BigDecimal?,
        creditBack: BigDecimal = BigDecimal.ZERO
    ): BalanceCheck {
        if (amount == null || amount <= BigDecimal.ZERO) return BalanceCheck.Ok
        if (vaultBalance == null) return BalanceCheck.Ok

        val safeAmount = amount.setScale(2, RoundingMode.HALF_UP)
        val effectiveBalance = (vaultBalance + creditBack.max(BigDecimal.ZERO))
            .max(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP)

        return if (effectiveBalance >= safeAmount) {
            BalanceCheck.Ok
        } else {
            val shortfall = (safeAmount - effectiveBalance).setScale(2, RoundingMode.HALF_UP)
            BalanceCheck.Insufficient(
                balance = effectiveBalance,
                required = safeAmount,
                shortfall = shortfall
            )
        }
    }
}
