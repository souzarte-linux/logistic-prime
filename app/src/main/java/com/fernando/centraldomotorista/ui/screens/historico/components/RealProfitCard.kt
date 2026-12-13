package com.fernando.centraldomotorista.ui.screens.historico.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.ui.screens.historico.RealProfitMetrics
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.GreenNeon
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.theme.YellowGold
import java.math.BigDecimal

@Composable
fun RealProfitCard(
    metrics: RealProfitMetrics,
    onNavigateToCostCenter: (String) -> Unit
) {
    var showMemorySheet by remember { mutableStateOf(false) }
    var reserveExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LUCRO REAL (ESTIMADO)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
                IconButton(
                    onClick = { showMemorySheet = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = "Memória de cálculo do Lucro real",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Text(
                text = metrics.lucroRealPeriodo.formatCurrency(),
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                color = if (metrics.lucroRealPeriodo < BigDecimal.ZERO) RedAlert else GreenNeon
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricMiniColumn("Ganho líquido", metrics.ganhoLiquidoPeriodo.formatCurrency())
                MetricMiniColumn("Custos variáveis", "-${metrics.custosVariaveisPeriodo.formatCurrency()}")
                MetricMiniColumn("Custos alocados", "-${metrics.custosAlocadosPeriodo.formatCurrency()}")
            }

            if (metrics.diasSemKm > 0) {
                Text(
                    text = "${metrics.diasSemKm} dia(s) sem km informado (desgaste não provisionado)",
                    fontSize = 11.sp,
                    color = YellowGold,
                    fontWeight = FontWeight.Medium
                )
            }

            if (!metrics.hasConfiguredCosts) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reserva sugerida: ${BigDecimal.ZERO.formatCurrency()}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { onNavigateToCostCenter("centro_custos?tab=FIXOS") },
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                    ) {
                        Text("Cadastrar custos fixos", fontSize = 12.sp, color = OrangeNeon)
                    }
                }
            } else {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { reserveExpanded = !reserveExpanded }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reserva sugerida: ${metrics.reservaSugeridaPeriodo.formatCurrency()}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = OrangeNeon
                        )
                        metrics.reservePendingReason?.let { reason ->
                            Text(
                                text = reason,
                                fontSize = 11.sp,
                                color = YellowGold
                            )
                        }
                    }
                    Icon(
                        imageVector = if (reserveExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (reserveExpanded) "Recolher reserva por caixinha" else "Expandir reserva por caixinha",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = reserveExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        metrics.reservaPorCaixinha.forEach { chip ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = chip.vaultName,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = chip.amount.formatCurrency(),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeNeon
                                        )
                                    }
                                    if (chip.vaultId != null) {
                                        TextButton(
                                            onClick = {
                                                onNavigateToCostCenter(
                                                    "centro_custos?tab=CONTAS&aporteVaultId=${chip.vaultId}&aporteAmount=${chip.amount.toPlainString()}"
                                                )
                                            }
                                        ) {
                                            Text("Aportar", color = OrangeNeon, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMemorySheet) {
        CalculationMemorySheet(
            metrics = metrics,
            onDismiss = { showMemorySheet = false }
        )
    }
}

@Composable
private fun MetricMiniColumn(label: String, value: String) {
    Column {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalculationMemorySheet(
    metrics: RealProfitMetrics,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MEMÓRIA DE CÁLCULO",
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp,
                        color = OrangeNeon
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Fechar")
                    }
                }
            }
            item {
                Text(
                    text = "Valores estimados — o Saldo (regime de caixa) não é alterado.",
                    fontSize = 12.sp,
                    color = BlueInfo,
                    fontWeight = FontWeight.Medium
                )
            }
            item {
                MemoryLine("Ganho líquido do período", metrics.ganhoLiquidoPeriodo.formatCurrency())
                MemoryLine("(-) Custos variáveis (exceto manutenção)", metrics.custosVariaveisPeriodo.formatCurrency())
                MemoryLine("(-) Custos alocados (fixos por dia corrido + desgaste por km)", metrics.custosAlocadosPeriodo.formatCurrency())
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                MemoryLine("(=) Lucro real estimado", metrics.lucroRealPeriodo.formatCurrency(), bold = true)
            }
            if (metrics.analyticalInfo > BigDecimal.ZERO) {
                item {
                    MemoryLine(
                        "Itens analíticos (informativo, fora do lucro)",
                        metrics.analyticalInfo.formatCurrency()
                    )
                }
            }
            if (metrics.diasSemKm > 0) {
                item {
                    Text(
                        text = "• ${metrics.diasSemKm} dia(s) sem km informado: desgaste não provisionado nesses dias.",
                        fontSize = 12.sp,
                        color = YellowGold
                    )
                }
            }
            if (metrics.expiredParts.isNotEmpty()) {
                item {
                    Text(
                        text = "• Peças vencidas (atualize a troca): ${metrics.expiredParts.joinToString(", ")}",
                        fontSize = 12.sp,
                        color = RedAlert
                    )
                }
            }
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Regras: custos fixos são rateados pelos dias do ciclo (sempre dias corridos no Lucro real). Manutenção entra pelo desgaste por km para evitar contagem dupla.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MemoryLine(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.Black else FontWeight.SemiBold
        )
    }
}
