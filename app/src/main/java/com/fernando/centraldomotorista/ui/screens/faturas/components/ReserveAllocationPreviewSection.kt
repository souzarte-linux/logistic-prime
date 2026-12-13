package com.fernando.centraldomotorista.ui.screens.faturas.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.theme.YellowGold
import com.fernando.centraldomotorista.ui.utils.cleanCurrencyInput
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import com.fernando.centraldomotorista.util.VaultAllocationPreviewItem
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun ReserveAllocationPreviewSection(
    isLoading: Boolean,
    items: List<VaultAllocationPreviewItem>,
    onToggleItem: (String, Boolean) -> Unit,
    onAmountChanged: (String, BigDecimal) -> Unit
) {
    if (isLoading) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = OrangeNeon)
            Text(
                text = "Calculando reserva sugerida para aporte…",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    if (items.isEmpty()) return

    val totalSelected = items
        .filter { it.selected }
        .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
        .setScale(2, RoundingMode.HALF_UP)

    val capApplied = items.any { it.capApplied }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "APORTE AUTOMÁTICO NAS CAIXINHAS",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = OrangeNeon,
                letterSpacing = 0.6.sp
            )

            items.forEach { item ->
                var textValue by remember(item.vaultId, item.amount) {
                    mutableStateOf(item.amount.toPlainString().replace('.', ','))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = item.selected,
                        onCheckedChange = { checked -> onToggleItem(item.vaultId, checked) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.vaultName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        item.accountName?.let { acc ->
                            Text(
                                text = acc,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { raw ->
                            val cleaned = cleanCurrencyInput(raw)
                            textValue = cleaned
                            val parsed = parseCurrency(cleaned).setScale(2, RoundingMode.HALF_UP)
                            onAmountChanged(item.vaultId, parsed)
                        },
                        enabled = item.selected,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }

            if (capApplied) {
                Text(
                    text = "Teto aplicado ao líquido da fatura. O restante continua em \"Falta aportar\".",
                    fontSize = 11.sp,
                    color = YellowGold,
                    fontWeight = FontWeight.Medium
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Total a aportar:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = totalSelected.formatCurrency(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = OrangeNeon
                )
            }

            Text(
                text = "O valor da fatura não muda.",
                fontSize = 11.sp,
                color = BlueInfo,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun UndoPaymentConfirmationDialog(
    allocatedTotal: BigDecimal,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Desfazer baixa?", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = if (allocatedTotal > BigDecimal.ZERO) {
                    "A fatura volta para A Vencer e os aportes de ${allocatedTotal.formatCurrency()} serão estornados das caixinhas. Continuar?"
                } else {
                    "A fatura volta para A Vencer e a data de recebimento será apagada. Continuar?"
                }
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = RedAlert, contentColor = Color.White),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Desfazer baixa", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun TransferReminderDialog(
    appliedItems: List<VaultAllocationPreviewItem>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transfira no seu banco", fontWeight = FontWeight.Bold, color = OrangeNeon) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "O app registrou os aportes nas caixinhas. Faça a transferência real no seu banco:",
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                appliedItems.forEach { item ->
                    val dest = listOfNotNull(item.accountName, item.vaultName).joinToString(" / ")
                    Text(
                        text = "• ${item.amount.formatCurrency()} para $dest",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Entendi", fontWeight = FontWeight.Bold)
            }
        }
    )
}
