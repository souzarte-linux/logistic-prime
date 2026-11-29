package com.fernando.centraldomotorista.ui.screens.costcenter.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.CentralDoMotoristaTheme
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import java.math.BigDecimal

@Composable
fun InsufficientBalanceDialog(
    vaultName: String,
    balance: BigDecimal,
    requiredAmount: BigDecimal,
    shortfall: BigDecimal,
    onContinue: () -> Unit,
    onBack: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onBack,
        title = {
            Text(
                text = stringResource(R.string.insufficient_balance_title),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = stringResource(
                    R.string.insufficient_balance_message,
                    vaultName,
                    balance.formatCurrency(),
                    requiredAmount.formatCurrency(),
                    shortfall.formatCurrency()
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onContinue,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrangeNeon,
                    contentColor = Color.Black
                ),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("insufficient_balance_continue")
            ) {
                Text(
                    text = stringResource(R.string.insufficient_balance_continue),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onBack,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("insufficient_balance_back")
            ) {
                Text(
                    text = stringResource(R.string.insufficient_balance_back),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Preview(showBackground = true, name = "Claro")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Escuro")
@Composable
private fun InsufficientBalanceDialogPreview() {
    CentralDoMotoristaTheme {
        InsufficientBalanceDialog(
            vaultName = "Manutenção",
            balance = BigDecimal("60.00"),
            requiredAmount = BigDecimal("100.00"),
            shortfall = BigDecimal("40.00"),
            onContinue = {},
            onBack = {}
        )
    }
}
