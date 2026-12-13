package com.fernando.centraldomotorista.ui.screens.costcenter.cards.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.ui.screens.costcenter.components.BalanceCheck
import com.fernando.centraldomotorista.ui.screens.costcenter.components.InsufficientBalanceDialog
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSourceSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSourceValidator
import com.fernando.centraldomotorista.ui.screens.costcenter.components.RemainderAccountSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.utils.cleanCurrencyInput
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import com.fernando.centraldomotorista.util.CardInvoice
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID

private val monthYearFmt = DateTimeFormatter.ofPattern("MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicePaymentSheet(
    invoice: CardInvoice,
    accounts: List<BankAccount>,
    vaultOptions: List<VaultOption>,
    isSaving: Boolean,
    errorText: String?,
    onNavigateToManageAccounts: () -> Unit,
    onConfirmPayment: (
        amount: BigDecimal?,
        paidAt: Instant,
        paymentSource: PaymentSource?,
        operationId: String,
        notes: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val operationId = rememberSaveable(invoice.card.id, invoice.referenceMonth.toString()) {
        UUID.randomUUID().toString()
    }
    var amountText by rememberSaveable(invoice.card.id, invoice.referenceMonth.toString()) {
        mutableStateOf(invoice.remainingAmount.toPlainString().replace('.', ','))
    }
    var notes by rememberSaveable { mutableStateOf("") }
    var paymentSource by remember { mutableStateOf<PaymentSource?>(null) }

    var showSourceSheet by remember { mutableStateOf(false) }
    var insufficientInfo by remember {
        mutableStateOf<Triple<String, BalanceCheck.Insufficient, BigDecimal>?>(null)
    }
    var showRemainderSheet by remember { mutableStateOf(false) }
    var pendingVaultForSplit by remember { mutableStateOf<VaultOption?>(null) }
    var pendingVaultAmountForSplit by remember { mutableStateOf(BigDecimal.ZERO) }

    val activeAccounts = remember(accounts) { accounts.filter { it.active && it.deletedAt == null } }
    val parsedAmount = remember(amountText) {
        parseCurrency(amountText).takeIf { it > BigDecimal.ZERO }?.setScale(2, RoundingMode.HALF_UP)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PAGAR FATURA",
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            color = OrangeNeon
                        )
                        Text(
                            text = "${invoice.card.nickname} • ${invoice.referenceMonth.format(monthYearFmt)}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Fechar")
                    }
                }
            }

            item {
                Text(
                    text = "Restante a pagar: ${invoice.remainingAmount.formatCurrency()}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            item {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = cleanCurrencyInput(it)
                        paymentSource = null
                    },
                    label = { Text("Valor a pagar (R$) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (activeAccounts.isNotEmpty()) {
                item {
                    val src = paymentSource
                    val accName = activeAccounts.firstOrNull { it.id == src?.accountId }?.name
                    val vName = vaultOptions.firstOrNull { it.vault.id == src?.vaultId }?.vault?.name
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showSourceSheet = true }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "ORIGEM DO PAGAMENTO",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = when {
                                    src == null -> "Toque para escolher conta/caixinha"
                                    src.vaultAmount > BigDecimal.ZERO && src.accountAmount > BigDecimal.ZERO ->
                                        "${accName ?: "Conta"} • Caixinha ${vName ?: ""} ${src.vaultAmount.formatCurrency()} + conta ${src.accountAmount.formatCurrency()}"
                                    src.vaultAmount > BigDecimal.ZERO ->
                                        "Caixinha ${vName ?: ""}: ${src.vaultAmount.formatCurrency()}"
                                    else ->
                                        "Conta ${accName ?: ""}: ${src.accountAmount.formatCurrency()}"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (src == null) RedAlert else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Observações (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (errorText != null) {
                item {
                    Text(
                        text = errorText,
                        color = RedAlert,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            item {
                Button(
                    onClick = {
                        onConfirmPayment(parsedAmount, Instant.now(), paymentSource, operationId, notes)
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isSaving) "Salvando…" else "Confirmar pagamento",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showSourceSheet) {
        PaymentSourceSheet(
            paymentAmount = parsedAmount ?: BigDecimal.ZERO,
            accounts = accounts,
            vaultOptions = vaultOptions,
            initialSource = paymentSource,
            onNavigateToManageAccounts = {
                showSourceSheet = false
                onNavigateToManageAccounts()
            },
            onConfirm = { source ->
                val targetAmount = parsedAmount ?: BigDecimal.ZERO
                if (source.vaultId != null && targetAmount > BigDecimal.ZERO) {
                    val vOpt = vaultOptions.firstOrNull { it.vault.id == source.vaultId }
                    val check = PaymentSourceValidator.check(targetAmount, vOpt?.balance)
                    if (check is BalanceCheck.Insufficient && source.accountAmount > BigDecimal.ZERO && vOpt != null) {
                        pendingVaultForSplit = vOpt
                        pendingVaultAmountForSplit = source.vaultAmount
                        insufficientInfo = Triple(vOpt.vault.name, check, source.accountAmount)
                        showSourceSheet = false
                        return@PaymentSourceSheet
                    }
                }
                paymentSource = source
                showSourceSheet = false
            },
            onDismiss = { showSourceSheet = false }
        )
    }

    insufficientInfo?.let { (vaultName, check, _) ->
        InsufficientBalanceDialog(
            vaultName = vaultName,
            balance = check.balance,
            requiredAmount = check.required,
            shortfall = check.shortfall,
            onContinue = {
                insufficientInfo = null
                showRemainderSheet = true
            },
            onBack = {
                insufficientInfo = null
                paymentSource = null
            }
        )
    }

    if (showRemainderSheet) {
        val vOpt = pendingVaultForSplit
        val total = parsedAmount ?: BigDecimal.ZERO
        val vaultPart = pendingVaultAmountForSplit
        val remainder = (total - vaultPart).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        RemainderAccountSheet(
            accounts = accounts,
            defaultAccountId = vOpt?.vault?.accountId,
            remainderAmount = remainder,
            onConfirm = { account ->
                paymentSource = PaymentSource(
                    accountId = account.id,
                    vaultId = vOpt?.vault?.id,
                    vaultAmount = vaultPart,
                    accountAmount = remainder
                )
                showRemainderSheet = false
            },
            onDismiss = {
                showRemainderSheet = false
                paymentSource = null
            }
        )
    }
}
