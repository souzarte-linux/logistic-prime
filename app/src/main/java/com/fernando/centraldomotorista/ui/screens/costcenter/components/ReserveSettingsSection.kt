package com.fernando.centraldomotorista.ui.screens.costcenter.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.fernando.centraldomotorista.data.model.CostCenterSettings
import com.fernando.centraldomotorista.data.model.ReserveMode
import com.fernando.centraldomotorista.ui.theme.BlueInfo
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val ptBrOffDateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

private val weekdayChips = listOf(
    6 to "Dom",
    0 to "Seg",
    1 to "Ter",
    2 to "Qua",
    3 to "Qui",
    4 to "Sex",
    5 to "Sáb"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReserveSettingsSection(
    settings: CostCenterSettings?,
    onUpdateMode: (ReserveMode) -> Unit,
    onToggleWeekday: (Int) -> Unit,
    onAddDayOff: (LocalDate) -> Unit,
    onRemoveDayOff: (String) -> Unit
) {
    val mode = settings?.reserveMode ?: ReserveMode.CALENDAR
    val weekdays = settings?.plannedWeekdays ?: 127
    val daysOff = settings?.daysOff.orEmpty()
    var dayOffInput by remember { mutableStateOf("") }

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
                text = "COMO SUGERIR RESERVA",
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = OrangeNeon,
                letterSpacing = 0.8.sp
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == ReserveMode.CALENDAR,
                    onClick = { onUpdateMode(ReserveMode.CALENDAR) },
                    label = { Text("Dias corridos", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = mode == ReserveMode.WORKING_DAYS,
                    onClick = { onUpdateMode(ReserveMode.WORKING_DAYS) },
                    label = { Text("Dias trabalhados", fontSize = 12.sp) }
                )
            }

            if (mode == ReserveMode.WORKING_DAYS) {
                Text(
                    text = "Dias da semana planejados:",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    weekdayChips.forEach { (bitIndex, label) ->
                        val selected = (weekdays and (1 shl bitIndex)) != 0
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleWeekday(bitIndex) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }

                Text(
                    text = "Folgas (dd/MM/aaaa):",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dayOffInput,
                        onValueChange = { dayOffInput = it },
                        placeholder = { Text("dd/MM/aaaa") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val parsed = runCatching {
                                LocalDate.parse(dayOffInput.trim(), ptBrOffDateFormatter)
                            }.getOrNull()
                            if (parsed != null) {
                                onAddDayOff(parsed)
                                dayOffInput = ""
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Adicionar folga",
                            tint = OrangeNeon
                        )
                    }
                }

                if (daysOff.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        daysOff.forEach { iso ->
                            val formatted = runCatching {
                                LocalDate.parse(iso).format(ptBrOffDateFormatter)
                            }.getOrDefault(iso)
                            InputChip(
                                selected = false,
                                onClick = { onRemoveDayOff(iso) },
                                label = { Text(formatted, fontSize = 11.sp) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remover folga"
                                    )
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "O Lucro real sempre usa dias corridos.",
                fontSize = 11.sp,
                color = BlueInfo
            )
        }
    }
}
