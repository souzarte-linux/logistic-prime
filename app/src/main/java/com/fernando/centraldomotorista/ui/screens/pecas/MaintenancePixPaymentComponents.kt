package com.fernando.centraldomotorista.ui.screens.pecas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.ui.screens.costcenter.components.BalanceCheck
import com.fernando.centraldomotorista.ui.screens.costcenter.components.InsufficientBalanceDialog
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSource
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSourceSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.PaymentSourceValidator
import com.fernando.centraldomotorista.ui.screens.costcenter.components.RemainderAccountSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultOption
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.RedAlert
import java.math.BigDecimal

@Composable
fun MaintenancePixSummaryCard(
    paymentMethod: String,
    paymentSource: PaymentSource?,
    accounts: List<BankAccount>,
    vaults: List<VaultOption>,
    onClick: () -> Unit
) {
    if (paymentMethod != "pix") return
    val activeAccounts = remember(accounts) { accounts.filter { it.active && it.deletedAt == null } }
    if (paymentSource == null && activeAccounts.isEmpty()) return

    val accountName = remember(paymentSource?.accountId, accounts) {
        accounts.firstOrNull { it.id == paymentSource?.accountId }?.name.orEmpty()
    }
    val vaultName = remember(paymentSource?.vaultId, vaults) {
        vaults.firstOrNull { it.vault.id == paymentSource?.vaultId }?.vault?.name
    }

    val isPending = paymentSource == null
    val summaryText = when {
        paymentSource == null -> stringResource(R.string.maintenance_pix_pending)
        vaultName != null && paymentSource.vaultAmount > BigDecimal.ZERO -> stringResource(
            R.string.maintenance_pix_summary_vault_and_account,
            accountName,
            vaultName,
            paymentSource.vaultAmount.formatCurrency(),
            paymentSource.accountAmount.formatCurrency()
        )
        paymentSource.accountId != null -> stringResource(
            R.string.maintenance_pix_summary_account_only,
            accountName,
            paymentSource.accountAmount.formatCurrency()
        )
        else -> stringResource(R.string.maintenance_pix_summary_unlinked)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .testTag("maintenance_pix_summary")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = summaryText,
                color = if (isPending) RedAlert else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isPending) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun MaintenancePixPaymentFlowHost(
    showPixSheet: Boolean,
    paymentAmount: BigDecimal,
    accounts: List<BankAccount>,
    vaultOptions: List<VaultOption>,
    initialSource: PaymentSource?,
    creditBackVaultId: String?,
    creditBackAmount: BigDecimal,
    lockedAccountId: String? = null,
    showLinkCardCheckbox: Boolean = false,
    onLinkCardAccountSelected: ((String) -> Unit)? = null,
    onDismissPixSheet: () -> Unit,
    onNavigateToManageAccounts: () -> Unit,
    onPixSourceConfirmed: (PaymentSource) -> Unit,
    onPixSourceCancelledByUser: () -> Unit
) {
    var pendingSplitSource by remember { mutableStateOf<PaymentSource?>(null) }
    var insufficientVaultName by remember { mutableStateOf("") }
    var insufficientCheck by remember { mutableStateOf<BalanceCheck.Insufficient?>(null) }
    var showRemainderSheet by remember { mutableStateOf(false) }

    if (showPixSheet) {
        PaymentSourceSheet(
            paymentAmount = paymentAmount,
            accounts = accounts,
            vaultOptions = vaultOptions,
            initialSource = initialSource,
            creditBackVaultId = creditBackVaultId,
            creditBackAmount = creditBackAmount,
            lockedAccountId = lockedAccountId,
            showLinkCardCheckbox = showLinkCardCheckbox,
            onLinkCardAccountSelected = onLinkCardAccountSelected,
            onNavigateToManageAccounts = onNavigateToManageAccounts,
            onConfirm = { source ->
                onDismissPixSheet()
                if (source.vaultId != null && paymentAmount > BigDecimal.ZERO) {
                    val vaultOption = vaultOptions.firstOrNull { it.vault.id == source.vaultId }
                    val creditBack = if (source.vaultId == creditBackVaultId) creditBackAmount else BigDecimal.ZERO
                    val check = PaymentSourceValidator.check(
                        amount = paymentAmount,
                        vaultBalance = vaultOption?.balance,
                        creditBack = creditBack
                    )
                    if (check is BalanceCheck.Insufficient) {
                        pendingSplitSource = source
                        insufficientVaultName = vaultOption?.vault?.name.orEmpty()
                        insufficientCheck = check
                    } else {
                        onPixSourceConfirmed(source)
                    }
                } else {
                    onPixSourceConfirmed(source)
                }
            },
            onDismiss = onDismissPixSheet
        )
    }

    val currentInsufficient = insufficientCheck
    val currentPending = pendingSplitSource
    if (currentInsufficient != null && currentPending != null && !showRemainderSheet) {
        InsufficientBalanceDialog(
            vaultName = insufficientVaultName,
            balance = currentInsufficient.balance,
            requiredAmount = currentInsufficient.required,
            shortfall = currentInsufficient.shortfall,
            onContinue = {
                insufficientCheck = null
                showRemainderSheet = true
            },
            onBack = {
                insufficientCheck = null
                pendingSplitSource = null
                showRemainderSheet = false
                onPixSourceCancelledByUser()
            }
        )
    }

    if (showRemainderSheet && currentPending != null) {
        RemainderAccountSheet(
            accounts = accounts,
            defaultAccountId = currentPending.accountId,
            remainderAmount = currentPending.accountAmount,
            onConfirm = { account ->
                val confirmed = currentPending.copy(accountId = account.id)
                showRemainderSheet = false
                pendingSplitSource = null
                insufficientCheck = null
                onPixSourceConfirmed(confirmed)
            },
            onDismiss = {
                showRemainderSheet = false
                pendingSplitSource = null
                insufficientCheck = null
                onPixSourceCancelledByUser()
            }
        )
    }
}
