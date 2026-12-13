package com.fernando.centraldomotorista.ui.screens.costcenter

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.FixedCostVersion
import com.fernando.centraldomotorista.data.model.ReserveMode
import com.fernando.centraldomotorista.ui.screens.costcenter.components.ReserveSettingsSection
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.CentralDoMotoristaTheme
import com.fernando.centraldomotorista.ui.theme.GreenNeon
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.theme.YellowGold
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val ptBrDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@Composable
fun FixedCostsTab(
    uiState: FixedCostsUiState,
    onRetryLoad: () -> Unit,
    onAddClick: () -> Unit,
    onInformValue: (FixedCostItemUi) -> Unit,
    onRegisterPayment: (FixedCostItemUi) -> Unit,
    onEditCost: (FixedCostItemUi) -> Unit,
    onToggleActive: (FixedCost) -> Unit,
    onDeleteCost: (FixedCost) -> Unit,
    onUpdateReserveMode: (ReserveMode) -> Unit = {},
    onTogglePlannedWeekday: (Int) -> Unit = {},
    onAddDayOff: (LocalDate) -> Unit = {},
    onRemoveDayOff: (String) -> Unit = {}
) {
    when {
        uiState.isLoading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = OrangeNeon)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.fixed_costs_loading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        uiState.errorMessage != null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = stringResource(R.string.cost_center_error_cd),
                        tint = RedAlert,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = uiState.errorMessage.asString(),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onRetryLoad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrangeNeon,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.cost_center_retry),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("fixed_costs_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SummaryHeaderCard(
                        monthlyEquivalent = uiState.monthlyEquivalentTotal,
                        dailyQuota = uiState.dailyQuotaTotal,
                        onAddClick = onAddClick
                    )
                }

                if (uiState.pendingValueCount > 0) {
                    item {
                        Surface(
                            color = YellowGold.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = YellowGold
                                )
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.fixed_costs_pending_banner,
                                        uiState.pendingValueCount,
                                        uiState.pendingValueCount
                                    ),
                                    color = YellowGold,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                if (uiState.items.isEmpty()) {
                    item {
                        EmptyFixedCostsCard(onAddClick = onAddClick)
                    }
                } else {
                    uiState.groupedItems.forEach { (category, categoryItems) ->
                        item(key = "header_${category.key}") {
                            Text(
                                text = category.label.uppercase(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                        }
                        items(
                            items = categoryItems,
                            key = { it.cost.id }
                        ) { itemUi ->
                            FixedCostItemCard(
                                item = itemUi,
                                onInformValue = { onInformValue(itemUi) },
                                onRegisterPayment = { onRegisterPayment(itemUi) },
                                onEdit = { onEditCost(itemUi) },
                                onToggleActive = { onToggleActive(itemUi.cost) },
                                onDelete = { onDeleteCost(itemUi.cost) }
                            )
                        }
                    }
                }

                item {
                    ReserveSettingsSection(
                        settings = uiState.settings,
                        onUpdateMode = onUpdateReserveMode,
                        onToggleWeekday = onTogglePlannedWeekday,
                        onAddDayOff = onAddDayOff,
                        onRemoveDayOff = onRemoveDayOff
                    )
                }

                item { Spacer(modifier = Modifier.height(64.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryHeaderCard(
    monthlyEquivalent: BigDecimal,
    dailyQuota: BigDecimal,
    onAddClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.fixed_costs_monthly_equivalent),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = monthlyEquivalent.formatCurrency(),
                        color = OrangeNeon,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.fixed_costs_daily_quota_today),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = dailyQuota.formatCurrency(),
                        color = GreenNeon,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrangeNeon,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("fixed_costs_add_button")
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.fixed_costs_add_button),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EmptyFixedCostsCard(onAddClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                contentDescription = null,
                tint = OrangeNeon,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.fixed_costs_empty_title),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.fixed_costs_empty_subtitle),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = onAddClick,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(text = stringResource(R.string.fixed_costs_add_button))
            }
        }
    }
}

@Composable
private fun FixedCostItemCard(
    item: FixedCostItemUi,
    onInformValue: () -> Unit,
    onRegisterPayment: () -> Unit,
    onEdit: () -> Unit,
    onToggleActive: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val cost = item.cost
    val hasValue = item.currentVersion != null

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("fixed_cost_card_${cost.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cost.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append(cost.periodicity.label)
                            item.vaultName?.let { append(" • ").append(it) }
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasValue) {
                    Text(
                        text = item.currentVersion!!.amount.formatCurrency(),
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Surface(
                        color = YellowGold.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.fixed_cost_value_pending),
                            color = YellowGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("fixed_cost_menu_${cost.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Opções de ${cost.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (hasValue) R.string.fixed_cost_change_value
                                        else R.string.fixed_cost_inform_value
                                    )
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onInformValue()
                            }
                        )
                        if (hasValue) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.fixed_cost_register_payment)) },
                                onClick = {
                                    menuExpanded = false
                                    onRegisterPayment()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fixed_cost_edit)) },
                            onClick = {
                                menuExpanded = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (cost.active) R.string.fixed_cost_pause
                                        else R.string.fixed_cost_reactivate
                                    )
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleActive()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.fixed_cost_delete),
                                    color = RedAlert
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            if (cost.analytical) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = BlueInfo.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.fixed_cost_analytical_badge),
                        color = BlueInfo,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (hasValue) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        item.nextDueDate?.let { due ->
                            Text(
                                text = stringResource(
                                    R.string.fixed_cost_next_due,
                                    due.format(ptBrDateFormatter)
                                ),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.fixed_cost_daily_quota_item,
                                item.dailyQuota.formatCurrency()
                            ),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DueStatusChip(status = item.dueStatus)
                }
            } else {
                OutlinedButton(
                    onClick = onInformValue,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("fixed_cost_inform_value_${cost.id}")
                ) {
                    Text(
                        text = stringResource(R.string.fixed_cost_inform_value),
                        color = OrangeNeon,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DueStatusChip(status: FixedCostDueStatus) {
    val (labelRes, color) = when (status) {
        FixedCostDueStatus.ATRASADO -> R.string.fixed_cost_status_overdue to RedAlert
        FixedCostDueStatus.VENCE_EM_BREVE -> R.string.fixed_cost_status_due_soon to YellowGold
        FixedCostDueStatus.PAUSADO -> R.string.fixed_cost_status_paused to MaterialTheme.colorScheme.onSurfaceVariant
        FixedCostDueStatus.EM_DIA -> R.string.fixed_cost_status_on_time to GreenNeon
        FixedCostDueStatus.SEM_VALOR -> R.string.fixed_cost_value_pending to YellowGold
    }
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = stringResource(labelRes),
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Preview(showBackground = true, name = "Claro")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Escuro")
@Composable
private fun FixedCostsTabPreview() {
    val now = Instant.now()
    val cost = FixedCost(
        id = "1",
        userId = "u1",
        name = "Plano de internet",
        category = FixedCostCategory.COMUNICACAO,
        periodicity = FixedCostPeriodicity.MENSAL,
        startDate = LocalDate.of(2026, 6, 1),
        createdAt = now,
        updatedAt = now
    )
    val version = FixedCostVersion(
        id = "v1",
        userId = "u1",
        fixedCostId = "1",
        amount = BigDecimal("120.00"),
        effectiveFrom = LocalDate.of(2026, 6, 1),
        createdAt = now,
        updatedAt = now
    )
    val item = FixedCostItemUi(
        cost = cost,
        currentVersion = version,
        versions = listOf(version),
        payments = emptyList(),
        dailyQuota = BigDecimal("4.000000"),
        monthlyEquivalent = BigDecimal("120.000000"),
        nextDueDate = LocalDate.of(2026, 6, 15),
        dueStatus = FixedCostDueStatus.EM_DIA,
        vaultName = "Custos Fixos"
    )
    CentralDoMotoristaTheme {
        FixedCostsTab(
            uiState = FixedCostsUiState(
                isLoading = false,
                items = listOf(item),
                groupedItems = mapOf(FixedCostCategory.COMUNICACAO to listOf(item)),
                monthlyEquivalentTotal = BigDecimal("120.00"),
                dailyQuotaTotal = BigDecimal("4.00"),
                pendingValueCount = 1
            ),
            onRetryLoad = {},
            onAddClick = {},
            onInformValue = {},
            onRegisterPayment = {},
            onEditCost = {},
            onToggleActive = {},
            onDeleteCost = {}
        )
    }
}
