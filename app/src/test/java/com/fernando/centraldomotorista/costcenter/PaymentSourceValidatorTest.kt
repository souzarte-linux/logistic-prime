package com.fernando.centraldomotorista.costcenter

import com.fernando.centraldomotorista.ui.screens.costcenter.components.BalanceCheck
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSourceValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PaymentSourceValidatorTest {

    private fun bd(value: String): BigDecimal = BigDecimal(value)

    @Test
    fun valorNuloZeroOuSemCaixinhaRetornaOk() {
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(null, bd("10.00")))
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(BigDecimal.ZERO, bd("10.00")))
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(bd("-5.00"), bd("10.00")))
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(bd("100.00"), null))
    }

    @Test
    fun saldoSuficienteOuExatoRetornaOk() {
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(bd("80.00"), bd("100.00")))
        assertEquals(BalanceCheck.Ok, PaymentSourceValidator.check(bd("100.00"), bd("100.00")))
    }

    @Test
    fun saldoInsuficienteRetornaDiferencaExata() {
        val result = PaymentSourceValidator.check(
            amount = bd("100.00"),
            vaultBalance = bd("60.00")
        )
        assertTrue(result is BalanceCheck.Insufficient)
        val ins = result as BalanceCheck.Insufficient
        assertEquals(bd("60.00"), ins.balance)
        assertEquals(bd("100.00"), ins.required)
        assertEquals(bd("40.00"), ins.shortfall)
    }

    @Test
    fun creditBackSomaAoSaldoNaValidacaoDeEdicao() {
        // saldo atual = 30.00, parte original = 60.00 -> efetivo 90.00
        assertEquals(
            BalanceCheck.Ok,
            PaymentSourceValidator.check(
                amount = bd("90.00"),
                vaultBalance = bd("30.00"),
                creditBack = bd("60.00")
            )
        )

        val result = PaymentSourceValidator.check(
            amount = bd("100.00"),
            vaultBalance = bd("30.00"),
            creditBack = bd("60.00")
        )
        assertTrue(result is BalanceCheck.Insufficient)
        val ins = result as BalanceCheck.Insufficient
        assertEquals(bd("90.00"), ins.balance)
        assertEquals(bd("100.00"), ins.required)
        assertEquals(bd("10.00"), ins.shortfall)
    }
}
