package com.fernando.centraldomotorista.ui.screens.costcenter.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fernando.centraldomotorista.ui.screens.costcenter.cards.components.CardAccountLinkSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.cards.components.InvoicePaymentSheet
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.GreenNeon
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.theme.YellowGold
import com.fernando.centraldomotorista.util.CardInvoice
import com.fernando.centraldomotorista.util.CardInvoiceCalculator
import com.fernando.centraldomotorista.util.DebitStatement
import com.fernando.centraldomotorista.util.InvoiceStatus
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ptLocale = Locale("pt", "BR")
private val ptBrDateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy", ptLocale)
private val monthYearTitleFmt = DateTimeFormatter.ofPattern("MMMM yyyy", ptLocale)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    onNavigateBack: () -> Unit,
    onNavigateToAccounts: () -> Unit,
    viewModel: CardDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var payingInvoice by remember { mutableStateOf<CardInvoice?>(null) }
    var showLinkSheet by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val detail = uiState.detail
    val titleText = detail?.card?.let { "${it.nickname} •••• ${it.lastFour}" } ?: "DETALHES DO CARTÃO"

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = titleText,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = OrangeNeon)
                }
            }
            uiState.errorMessage != null || detail == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = uiState.errorMessage ?: "Cartão não encontrado.")
                }
            }
            CardInvoiceCalculator.isCreditCard(detail.card) -> {
                val payable = detail.invoices.filter {
                    it.status == InvoiceStatus.FECHADA || it.status == InvoiceStatus.VENCIDA
                }
                val open = detail.invoices.filter { it.status == InvoiceStatus.ABERTA }
                val paid = detail.invoices.filter { it.status == InvoiceStatus.PAGA }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (detail.invoices.isEmpty()) {
                        item {
                            Text(
                                text = "Nenhuma compra registrada neste cartão.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (payable.isNotEmpty()) {
                        item { SectionHeader("A PAGAR") }
                        items(payable, key = { it.referenceMonth.toString() }) { inv ->
                            InvoiceCard(
                                invoice = inv,
                                onPayClick = {
                                    viewModel.clearActionError()
                                    payingInvoice = inv
                                }
                            )
                        }
                    }
                    if (open.isNotEmpty()) {
                        item { SectionHeader("FATURA ABERTA / PRÓXIMAS") }
                        items(open, key = { it.referenceMonth.toString() }) { inv ->
                            InvoiceCard(
                                invoice = inv,
                                onPayClick = {
                                    viewModel.clearActionError()
                                    payingInvoice = inv
                                }
                            )
                        }
                    }
                    if (paid.isNotEmpty()) {
                        item { SectionHeader("PAGAS") }
                        items(paid, key = { it.referenceMonth.toString() }) { inv ->
                            InvoiceCard(invoice = inv, onPayClick = null)
                        }
                    }
                }
            }
            CardInvoiceCalculator.isDebitCard(detail.card) -> {
                if (detail.linkedAccount == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Informe a conta bancária deste cartão para visualizar o extrato mensal.",
                                color = YellowGold,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = { showLinkSheet = true },
                                colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Vincular conta bancária", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Text(
                                text = "Conta vinculada: ${detail.linkedAccount.name}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BlueInfo
                            )
                        }
                        if (detail.debitStatements.isEmpty()) {
                            item {
                                Text(
                                    text = "Nenhum gasto no débito registrado.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(detail.debitStatements, key = { it.month.toString() }) { stmt ->
                                DebitStatementCard(stmt)
                            }
                        }
                    }
                }
            }
        }
    }

    payingInvoice?.let { inv ->
        InvoicePaymentSheet(
            invoice = inv,
            accounts = uiState.accounts,
            vaultOptions = uiState.vaultOptions,
            isSaving = uiState.isSaving,
            errorText = uiState.actionError,
            onNavigateToManageAccounts = {
                payingInvoice = null
                onNavigateToAccounts()
            },
            onConfirmPayment = { amount, paidAt, source, opId, notes ->
                viewModel.payInvoice(
                    invoice = inv,
                    amount = amount,
                    paidAt = paidAt,
                    paymentSource = source,
                    operationId = opId,
                    notes = notes,
                    onSuccess = { payingInvoice = null }
                )
            },
            onDismiss = {
                payingInvoice = null
                viewModel.clearActionError()
            }
        )
    }

    if (showLinkSheet && detail != null) {
        CardAccountLinkSheet(
            cardNickname = detail.card.nickname,
            accounts = uiState.accounts,
            onSelectAccount = { acc ->
                showLinkSheet = false
                viewModel.linkAccount(acc.id)
            },
            onNavigateToAccounts = {
                showLinkSheet = false
                onNavigateToAccounts()
            },
            onDismiss = { showLinkSheet = false }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 0.8.sp
    )
}

@Composable
private fun InvoiceCard(
    invoice: CardInvoice,
    onPayClick: (() -> Unit)?
) {
    var expanded by remember { mutableStateOf(invoice.status != InvoiceStatus.PAGA) }
    val statusColor = when (invoice.status) {
        InvoiceStatus.PAGA -> GreenNeon
        InvoiceStatus.VENCIDA -> RedAlert
        InvoiceStatus.FECHADA -> YellowGold
        InvoiceStatus.ABERTA -> BlueInfo
    }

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
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = invoice.referenceMonth.atDay(1).format(monthYearTitleFmt)
                            .replaceFirstChar { it.titlecase(ptLocale) },
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Fecha ${invoice.closingDate.format(ptBrDateFmt)} • Vence ${invoice.dueDate.format(ptBrDateFmt)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = invoice.status.label,
                        color = statusColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Recolher itens" else "Expandir itens"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "Total: ${invoice.totalAmount.formatCurrency()}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (invoice.remainingAmount > BigDecimal.ZERO && invoice.paidAmount > BigDecimal.ZERO) {
                    Text(
                        text = "Restante: ${invoice.remainingAmount.formatCurrency()}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = OrangeNeon
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider()
                    invoice.items.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val title = if (item.installmentLabel != null) {
                                    "${item.title} (${item.installmentLabel})"
                                } else item.title
                                Text(text = title, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    text = item.date.format(ptBrDateFmt),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(text = item.amount.formatCurrency(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (onPayClick != null && invoice.remainingAmount > BigDecimal.ZERO) {
                Button(
                    onClick = onPayClick,
                    colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Text("Pagar fatura", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DebitStatementCard(statement: DebitStatement) {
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = statement.month.atDay(1).format(monthYearTitleFmt)
                        .replaceFirstChar { it.titlecase(ptLocale) },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = statement.totalAmount.formatCurrency(),
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp,
                    color = OrangeNeon
                )
            }
            HorizontalDivider()
            statement.items.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = item.title, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        val sub = listOfNotNull(item.date.format(ptBrDateFmt), item.sourceLabel).joinToString(" • ")
                        Text(
                            text = sub,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(text = item.amount.formatCurrency(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
