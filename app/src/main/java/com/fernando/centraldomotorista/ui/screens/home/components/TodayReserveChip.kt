package com.fernando.centraldomotorista.ui.screens.home.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import java.math.BigDecimal

@Composable
fun TodayReserveChip(
    todayReserve: BigDecimal?,
    modifier: Modifier = Modifier
) {
    if (todayReserve == null || todayReserve <= BigDecimal.ZERO) return
    Surface(
        color = OrangeNeon.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = "Reserva de hoje: ${todayReserve.formatCurrency()}",
            color = OrangeNeon,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
