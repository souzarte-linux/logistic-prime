package com.fernando.centraldomotorista.ui.screens.costcenter.components

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.ui.screens.costcenter.UiText
import com.fernando.centraldomotorista.ui.screens.costcenter.asString
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FixedCostFormSheet(
    existingCost: FixedCost?,
    vaultOptions: List<VaultOption>,
    isSaving: Boolean,
    errorText: UiText?,
    onSave: (
        name: String,
        category: FixedCostCategory,
        periodicity: FixedCostPeriodicity,
        dueDay: Int?,
        dueMonth: Int?,
        vaultId: String?,
        isVehicleRelated: Boolean,
        notes: String?,
        endDate: LocalDate?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable(existingCost?.id) { mutableStateOf(existingCost?.name ?: "") }
    var category by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.category ?: FixedCostCategory.OUTRO)
    }
    var categoryExpanded by remember { mutableStateOf(false) }

    var periodicity by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.periodicity ?: FixedCostPeriodicity.MENSAL)
    }
    var periodicityExpanded by remember { mutableStateOf(false) }

    var dueDayText by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.dueDay?.toString() ?: "")
    }
    var dueMonthText by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.dueMonth?.toString() ?: "")
    }
    var selectedVaultId by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.vaultId)
    }
    var vaultExpanded by remember { mutableStateOf(false) }

    var isVehicleRelated by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.isVehicleRelated ?: false)
    }
    var notes by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.notes ?: "")
    }
    var endDateText by rememberSaveable(existingCost?.id) {
        mutableStateOf(existingCost?.endDate?.format(dateFormatter) ?: "")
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
                    Text(
                        text = stringResource(
                            if (existingCost == null) R.string.fixed_cost_form_title_new
                            else R.string.fixed_cost_form_title_edit
                        ),
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp,
                        color = OrangeNeon
                    )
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
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome do custo fixo *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Categoria") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        FixedCostCategory.entries.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.label) },
                                onClick = {
                                    category = cat
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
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
                        onValueChange = { dueDayText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Dia vencimento") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (periodicity == FixedCostPeriodicity.ANUAL) {
                        OutlinedTextField(
                            value = dueMonthText,
                            onValueChange = { dueMonthText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Mês (1-12) *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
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
                                text = { Text(opt.vault.name) },
                                onClick = {
                                    selectedVaultId = opt.vault.id
                                    vaultExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Relacionado ao veículo",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Switch(
                        checked = isVehicleRelated,
                        onCheckedChange = { isVehicleRelated = it }
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = endDateText,
                    onValueChange = { endDateText = it },
                    label = { Text("Data de término (opcional, dd/MM/aaaa)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                        val parsedEnd = endDateText.trim().takeIf { it.isNotEmpty() }?.let {
                            runCatching { LocalDate.parse(it, dateFormatter) }.getOrNull()
                        }
                        onSave(
                            name,
                            category,
                            periodicity,
                            dueDayText.toIntOrNull(),
                            dueMonthText.toIntOrNull(),
                            selectedVaultId,
                            isVehicleRelated,
                            notes,
                            parsedEnd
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
                        text = if (isSaving) stringResource(R.string.cost_center_saving) else "Salvar",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
