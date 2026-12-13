package com.fernando.centraldomotorista.ui.screens.costcenter.cards

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fernando.centraldomotorista.data.model.CreditCard
import com.fernando.centraldomotorista.data.repository.costcenter.CardOverviewItem
import com.fernando.centraldomotorista.ui.screens.costcenter.cards.components.CardAccountLinkSheet
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.GreenNeon
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.theme.YellowGold
import com.fernando.centraldomotorista.util.CardInvoiceCalculator
import com.fernando.centraldomotorista.util.InvoiceStatus
import java.time.format.DateTimeFormatter

private val ddMmFormatter = DateTimeFormatter.ofPattern("dd/MM")

@Composable
fun CardsOverviewTab(
    uiState: CardsOverviewUiState,
    onRetryLoad: () -> Unit,
    onOpenCardDetail: (String) -> Unit,
    onManageCards: () -> Unit,
    onNavigateToAccounts: () -> Unit,
    onLinkDebitCard: (cardId: String, accountId: String) -> Unit,
    onSetReminderEnabled: (Boolean) -> Unit = {},
    onToggleReminderOffset: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }
    var permissionDeniedOnce by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (!granted) permissionDeniedOnce = true
    }
    var linkingCard by remember { mutableStateOf<CreditCard?>(null) }

    when {
        uiState.isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OrangeNeon)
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
                    Text(text = uiState.errorMessage, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onRetryLoad,
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black)
                    ) {
                        Text("Tentar novamente", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "A PAGAR NOS CARTÕES NESTE MÊS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = uiState.totalPayableThisMonth.formatCurrency(),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Black,
                                color = if (uiState.totalPayableThisMonth > java.math.BigDecimal.ZERO) RedAlert else GreenNeon
                            )
                            OutlinedButton(
                                onClick = onManageCards,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                            ) {
                                Text("Gerenciar cadastro de cartões")
                            }
                        }
                    }
                }

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Lembretes de fatura",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Switch(
                                    checked = uiState.reminderEnabled,
                                    onCheckedChange = onSetReminderEnabled
                                )
                            }
                            if (uiState.reminderEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = 7 in uiState.reminderOffsets,
                                        onClick = { onToggleReminderOffset(7) },
                                        label = { Text("7 dias antes", fontSize = 12.sp) }
                                    )
                                    FilterChip(
                                        selected = 1 in uiState.reminderOffsets,
                                        onClick = { onToggleReminderOffset(1) },
                                        label = { Text("1 dia antes", fontSize = 12.sp) }
                                    )
                                }
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                if (!permissionDeniedOnce) {
                                    OutlinedButton(
                                        onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Ativar lembretes de fatura", color = OrangeNeon, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(
                                        text = "Lembretes desativados no sistema",
                                        fontSize = 12.sp,
                                        color = YellowGold
                                    )
                                }
                            }
                        }
                    }
                }

                if (!hasNotificationPermission && uiState.upcomingAlerts.isNotEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = YellowGold.copy(alpha = 0.14f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "FATURAS QUE FECHAM OU VENCEM EM ATÉ 7 DIAS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    color = YellowGold
                                )
                                uiState.upcomingAlerts.forEach { inv ->
                                    Text(
                                        text = "• ${inv.card.nickname}: ${inv.remainingAmount.formatCurrency()} (fecha ${inv.closingDate.format(ddMmFormatter)}, vence ${inv.dueDate.format(ddMmFormatter)})",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.items.isEmpty()) {
                    item {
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
                                Text(
                                    text = "Nenhum cartão ativo cadastrado",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                } else {
                    items(uiState.items, key = { it.card.id }) { item ->
                        CardOverviewRow(
                            item = item,
                            onOpenDetail = { onOpenCardDetail(item.card.id) },
                            onLinkAccount = { linkingCard = item.card }
                        )
                    }
                }
            }
        }
    }

    linkingCard?.let { card ->
        CardAccountLinkSheet(
            cardNickname = card.nickname,
            accounts = uiState.accounts,
            onSelectAccount = { acc ->
                linkingCard = null
                onLinkDebitCard(card.id, acc.id)
            },
            onNavigateToAccounts = {
                linkingCard = null
                onNavigateToAccounts()
            },
            onDismiss = { linkingCard = null }
        )
    }
}

@Composable
private fun CardOverviewRow(
    item: CardOverviewItem,
    onOpenDetail: () -> Unit,
    onLinkAccount: () -> Unit
) {
    val card = item.card
    val isCredit = CardInvoiceCalculator.isCreditCard(card)
    val isDebit = CardInvoiceCalculator.isDebitCard(card)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${card.nickname} •••• ${card.lastFour}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    val brandIssuer = listOfNotNull(card.brandName, card.issuerName).joinToString(" • ")
                    if (brandIssuer.isNotBlank()) {
                        Text(
                            text = brandIssuer,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = OrangeNeon.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = card.cardType.uppercase(),
                        color = OrangeNeon,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (isCredit) {
                item.openInvoice?.let { open ->
                    Text(
                        text = "Fatura aberta: ${open.totalAmount.formatCurrency()} (fecha ${open.closingDate.format(ddMmFormatter)}, vence ${open.dueDate.format(ddMmFormatter)})",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item.payableInvoices.forEach { inv ->
                    val statusColor = if (inv.status == InvoiceStatus.VENCIDA) RedAlert else YellowGold
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Fatura ${inv.referenceMonth.monthValue}/${inv.referenceMonth.year}: ${inv.remainingAmount.formatCurrency()}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                        Surface(
                            color = statusColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = inv.status.label,
                                color = statusColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onOpenDetail,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Text("Ver fatura", color = OrangeNeon, fontWeight = FontWeight.Bold)
                }
            } else if (isDebit) {
                if (item.linkedAccount == null) {
                    Text(
                        text = "Informe a conta bancária deste cartão",
                        fontSize = 12.sp,
                        color = YellowGold,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = onLinkAccount,
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                    ) {
                        Text("Vincular conta bancária", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        text = "Conta: ${item.linkedAccount.name} • Gasto no mês: ${item.currentMonthDebitTotal.formatCurrency()}",
                        fontSize = 12.sp,
                        color = BlueInfo
                    )
                    OutlinedButton(
                        onClick = onOpenDetail,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                    ) {
                        Text("Ver extrato", color = OrangeNeon, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
