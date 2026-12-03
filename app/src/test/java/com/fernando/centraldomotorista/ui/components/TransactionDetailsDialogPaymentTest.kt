package com.fernando.centraldomotorista.ui.components

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.model.Expense
import com.fernando.centraldomotorista.data.model.TransactionPaymentSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.OffsetDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TransactionDetailsDialogPaymentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun sampleExpense(paymentMethod: String = "pix") = Expense(
        id = "exp-1",
        userId = "user-1",
        category = "manutencao",
        title = "Troca de pastilha",
        amount = BigDecimal("100.00"),
        paymentMethod = paymentMethod,
        occurredAt = OffsetDateTime.now()
    )

    @Test
    fun `pix dividido entre caixinha e conta bancaria deve exibir PIX + Conta Banco e os valores`() {
        val summary = TransactionPaymentSummary(
            vaultAmount = BigDecimal("60.00"),
            accountAmount = BigDecimal("40.00"),
            vaultName = "Reserva Peças",
            accountName = "Nubank"
        )

        val display = resolvePaymentMethodDisplay(context, sampleExpense("pix"), summary)

        assertEquals("PIX + Conta Banco", display.label)
        assertTrue(display.vaultDetail?.contains("Reserva Peças") == true)
        assertTrue(display.vaultDetail?.contains("60,00") == true)
        assertTrue(display.accountDetail?.contains("Nubank") == true)
        assertTrue(display.accountDetail?.contains("40,00") == true)
    }

    @Test
    fun `pix somente da caixinha deve exibir PIX (Caixinha) e nome da caixinha`() {
        val summary = TransactionPaymentSummary(
            vaultAmount = BigDecimal("100.00"),
            accountAmount = BigDecimal.ZERO,
            vaultName = "Reserva Peças",
            accountName = "Nubank"
        )

        val display = resolvePaymentMethodDisplay(context, sampleExpense("pix"), summary)

        assertEquals("PIX (Caixinha)", display.label)
        assertEquals("Reserva Peças", display.vaultDetail)
        assertNull(display.accountDetail)
    }

    @Test
    fun `pix somente da conta bancaria deve exibir PIX (Conta Banco) e nome da conta`() {
        val summary = TransactionPaymentSummary(
            vaultAmount = BigDecimal.ZERO,
            accountAmount = BigDecimal("100.00"),
            vaultName = null,
            accountName = "Nubank"
        )

        val display = resolvePaymentMethodDisplay(context, sampleExpense("pix"), summary)

        assertEquals("PIX (Conta Banco)", display.label)
        assertNull(display.vaultDetail)
        assertEquals("Nubank", display.accountDetail)
    }

    @Test
    fun `pix sem vinculo ou legado deve manter PIX`() {
        val display = resolvePaymentMethodDisplay(context, sampleExpense("pix"), null)

        assertEquals("PIX", display.label)
        assertNull(display.vaultDetail)
        assertNull(display.accountDetail)
    }

    @Test
    fun `cartao ou dinheiro nao sao alterados mesmo se summary existir`() {
        val summary = TransactionPaymentSummary(
            vaultAmount = BigDecimal("50.00"),
            accountAmount = BigDecimal("50.00"),
            vaultName = "Reserva",
            accountName = "Nubank"
        )

        val cardDisplay = resolvePaymentMethodDisplay(context, sampleExpense("cartao"), summary)
        val cashDisplay = resolvePaymentMethodDisplay(context, sampleExpense("dinheiro"), summary)

        assertEquals("CARTAO", cardDisplay.label)
        assertNull(cardDisplay.vaultDetail)
        assertNull(cardDisplay.accountDetail)
        assertEquals("DINHEIRO", cashDisplay.label)
    }
}
