package com.fernando.centraldomotorista.ui.screens.costcenter.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.asString
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.utils.cleanCurrencyInput
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ptBrFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FixedCostValueSheet(
    cost: FixedCost,
    versions: List<FixedCostVersion>,
    currentVersion: FixedCostVersion?,
    vaultOptions: List<VaultOption>,
    isSaving: Boolean,
    errorText: UiText?,
    onSave: (
        amount: BigDecimal?,
        periodicity: FixedCostPeriodicity,
        dueDay: Int?,
        dueMonth: Int?,
        effectiveFrom: LocalDate,
        vaultId: String?,
        isCorrection: Boolean,
        versionIdToCorrect: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val today = remember { LocalDate.now(ZoneId.systemDefault()) }
    val isInitial = cost.startDate == null || versions.isEmpty()

    var amountText by rememberSaveable(cost.id, currentVersion?.id) {
        mutableStateOf(
            currentVersion?.amount?.toPlainString()?.replace('.', ',') ?: ""
        )
    }
    var periodicity by rememberSaveable(cost.id) { mutableStateOf(cost.periodicity) }
    var periodicityExpanded by remember { mutableStateOf(false) }

    var dueDayText by rememberSaveable(cost.id) {
        mutableStateOf(cost.dueDay?.toString() ?: "")
    }
    var dueMonthText by rememberSaveable(cost.id) {
        mutableStateOf(cost.dueMonth?.toString() ?: "")
    }
    var effectiveDateText by rememberSaveable(cost.id) {
        mutableStateOf(today.format(ptBrFormatter))
    }
    var selectedVaultId by rememberSaveable(cost.id) {
        mutableStateOf(cost.vaultId)
    }
    var vaultExpanded by remember { mutableStateOf(false) }
    var isCorrection by rememberSaveable(cost.id) { mutableStateOf(false) }

    val parsedEffectiveDate = remember(effectiveDateText) {
        runCatching { LocalDate.parse(effectiveDateText.trim(), ptBrFormatter) }.getOrNull() ?: today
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
                            text = stringResource(
                                if (isInitial) R.string.fixed_cost_value_sheet_title_initial
                                else R.string.fixed_cost_value_sheet_title_edit
                            ),
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            color = OrangeNeon
                        )
                        Text(
                            text = cost.name,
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

            if (!isInitial && currentVersion != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !isCorrection,
                            onClick = { isCorrection = false },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.fixed_cost_value_mode_new,
                                        parsedEffectiveDate.format(ptBrFormatter)
                                    ),
                                    fontSize = 12.sp
                                )
                            }
                        )
                        FilterChip(
                            selected = isCorrection,
                            onClick = { isCorrection = true },
                            label = {
                                Text(
                                    stringResource(R.string.fixed_cost_value_mode_correct),
                                    fontSize = 12.sp
                                )
                            }
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = cleanCurrencyInput(it) },
                    label = { Text("Valor (R$) *") },
                    placeholder = { Text(stringResource(R.string.cost_center_currency_placeholder)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                ExposedDropdownMenuBox(
                    expanded = periodicityExpanded,
                    onExpandedChange = { periodicityExpanded = it }
                ) {
                    OutlinedTextField(
                        value = periodicity.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Periodicidade") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = periodicityExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = periodicityExpanded,
                        onDismissRequest = { periodicityExpanded = false }
                    ) {
                        FixedCostPeriodicity.entries.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.label) },
                                onClick = {
                                    periodicity = p
                                    periodicityExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = dueDayText,
                        onValueChange = { input ->
                            dueDayText = input.filter { it.isDigit() }.take(2)
                        },
                        label = { Text("Dia vencimento") },
                        placeholder = { Text("1-31") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (periodicity == FixedCostPeriodicity.ANUAL) {
                        OutlinedTextField(
                            value = dueMonthText,
                            onValueChange = { input ->
                                dueMonthText = input.filter { it.isDigit() }.take(2)
                            },
                            label = { Text("Mês (1-12) *") },
                            placeholder = { Text("1-12") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!isCorrection) {
                item {
                    OutlinedTextField(
                        value = effectiveDateText,
                        onValueChange = { effectiveDateText = it },
                        label = { Text(stringResource(R.string.fixed_cost_effective_from_label)) },
                        placeholder = { Text("dd/MM/aaaa") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                val selectedVault = vaultOptions.firstOrNull { it.vault.id == selectedVaultId }
                ExposedDropdownMenuBox(
                    expanded = vaultExpanded,
                    onExpandedChange = { vaultExpanded = it }
                ) {
                    OutlinedTextField(
                        value = selectedVault?.vault?.name ?: "Sem caixinha vinculada",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Caixinha de destino (opcional)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vaultExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = vaultExpanded,
                        onDismissRequest = { vaultExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Sem caixinha vinculada") },
                            onClick = {
                                selectedVaultId = null
                                vaultExpanded = false
                            }
                        )
                        vaultOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text("${opt.vault.name} (${opt.balance.formatCurrency()})") },
                                onClick = {
                                    selectedVaultId = opt.vault.id
                                    vaultExpanded = false
                                }
                            )
                        }
                    }
                }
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
                        val parsedAmount = parseCurrency(amountText)
                            .takeIf { it > BigDecimal.ZERO }
                        onSave(
                            parsedAmount,
                            periodicity,
                            dueDayText.toIntOrNull(),
                            dueMonthText.toIntOrNull(),
                            parsedEffectiveDate,
                            selectedVaultId,
                            isCorrection,
                            currentVersion?.id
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
                        text = if (isSaving) stringResource(R.string.cost_center_saving) else "Salvar valor",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (versions.isNotEmpty()) {
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = stringResource(R.string.fixed_cost_versions_history),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        versions.forEach { v ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "A partir de ${v.effectiveFrom.format(ptBrFormatter)}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = v.amount.formatCurrency(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
