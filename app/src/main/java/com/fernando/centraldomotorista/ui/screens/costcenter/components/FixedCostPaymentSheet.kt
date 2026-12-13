package com.fernando.centraldomotorista.ui.screens.costcenter.components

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.ui.screens.costcenter.FixedCostItemUi
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.asString
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.utils.cleanCurrencyInput
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val ptBrPayDateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FixedCostPaymentSheet(
    item: FixedCostItemUi,
    accounts: List<BankAccount>,
    vaultOptions: List<VaultOption>,
    isSaving: Boolean,
    errorText: UiText?,
    onNavigateToManageAccounts: () -> Unit,
    onConfirmPayment: (
        competenceDate: LocalDate,
        amount: BigDecimal?,
        paidAt: Instant,
        paymentSource: PaymentSource?,
        operationId: String,
        notes: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val today = remember { LocalDate.now(ZoneId.systemDefault()) }
    val defaultCompetence = item.nextDueDate ?: today
    val defaultAmount = item.currentVersion?.amount ?: BigDecimal.ZERO

    val operationId = rememberSaveable(item.cost.id) { UUID.randomUUID().toString() }
    var competenceText by rememberSaveable(item.cost.id) {
        mutableStateOf(defaultCompetence.format(ptBrPayDateFormatter))
    }
    var amountText by rememberSaveable(item.cost.id) {
        mutableStateOf(defaultAmount.toPlainString().replace('.', ','))
    }
    var notes by rememberSaveable(item.cost.id) { mutableStateOf("") }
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
    val parsedCompetence = remember(competenceText) {
        runCatching { LocalDate.parse(competenceText.trim(), ptBrPayDateFormatter) }.getOrNull() ?: defaultCompetence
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
                            text = stringResource(R.string.fixed_cost_payment_sheet_title),
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            color = OrangeNeon
                        )
                        Text(
                            text = item.cost.name,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cost_center_action_close)
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = competenceText,
                    onValueChange = { competenceText = it },
                    label = { Text("Competência (dd/MM/aaaa)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = cleanCurrencyInput(it)
                        paymentSource = null
                    },
                    label = { Text("Valor pago (R$) *") },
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
                        text = errorText.asString(),
                        color = RedAlert,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            item {
                Button(
                    onClick = {
                        onConfirmPayment(
                            parsedCompetence,
                            parsedAmount,
                            Instant.now(),
                            paymentSource,
                            operationId,
                            notes
                        )
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrangeNeon,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isSaving) stringResource(R.string.cost_center_saving) else "Confirmar pagamento",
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

    insufficientInfo?.let { (vaultName, check, remainder) ->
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
