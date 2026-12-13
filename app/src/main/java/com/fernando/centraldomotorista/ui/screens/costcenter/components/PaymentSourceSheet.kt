package com.fernando.centraldomotorista.ui.screens.costcenter.components

import android.content.res.Configuration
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.data.repository.costcenter.PaymentSplitCalculator
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import com.fernando.centraldomotorista.ui.theme.CentralDoMotoristaTheme
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import com.fernando.centraldomotorista.ui.utils.cleanCurrencyInput
import com.fernando.centraldomotorista.ui.utils.parseCurrency
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentSourceSheet(
    paymentAmount: BigDecimal,
    accounts: List<BankAccount>,
    vaultOptions: List<VaultOption>,
    initialSource: PaymentSource? = null,
    creditBackVaultId: String? = null,
    creditBackAmount: BigDecimal = BigDecimal.ZERO,
    lockedAccountId: String? = null,
    showLinkCardCheckbox: Boolean = false,
    onLinkCardAccountSelected: ((String) -> Unit)? = null,
    onNavigateToManageAccounts: () -> Unit,
    onConfirm: (PaymentSource) -> Unit,
    onDismiss: () -> Unit
) {
    val activeAccounts = remember(accounts) { accounts.filter { it.active && it.deletedAt == null } }
    val safePaymentAmount = remember(paymentAmount) {
        paymentAmount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
    }

    var selectedAccountId by rememberSaveable(activeAccounts.size, initialSource?.accountId, lockedAccountId) {
        mutableStateOf(
            lockedAccountId?.takeIf { id -> activeAccounts.any { it.id == id } }
                ?: initialSource?.accountId?.takeIf { id -> activeAccounts.any { it.id == id } }
                ?: activeAccounts.firstOrNull()?.id.orEmpty()
        )
    }
    var linkCardChecked by rememberSaveable(showLinkCardCheckbox) { mutableStateOf(true) }
    val selectedAccount = activeAccounts.firstOrNull { it.id == selectedAccountId } ?: activeAccounts.firstOrNull()

    val accountVaults = remember(vaultOptions, selectedAccount?.id) {
        if (selectedAccount == null) emptyList()
        else vaultOptions.filter { it.vault.active && it.vault.deletedAt == null && it.vault.accountId == selectedAccount.id }
    }

    var selectedVaultId by rememberSaveable(selectedAccount?.id, initialSource?.vaultId) {
        mutableStateOf(
            when {
                initialSource != null && initialSource.accountId == selectedAccount?.id -> initialSource.vaultId
                else -> accountVaults.firstOrNull()?.vault?.id
            }
        )
    }

    LaunchedEffect(accountVaults) {
        if (selectedVaultId != null && accountVaults.none { it.vault.id == selectedVaultId }) {
            selectedVaultId = accountVaults.firstOrNull()?.vault?.id
        }
    }

    val selectedVaultOption = accountVaults.firstOrNull { it.vault.id == selectedVaultId }
    val effectiveVaultBalance = remember(selectedVaultOption, creditBackVaultId, creditBackAmount) {
        if (selectedVaultOption == null) {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        } else {
            val extra = if (selectedVaultOption.vault.id == creditBackVaultId) creditBackAmount else BigDecimal.ZERO
            (selectedVaultOption.balance + extra).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        }
    }
    val maxVaultAmount = remember(effectiveVaultBalance, safePaymentAmount) {
        effectiveVaultBalance.min(safePaymentAmount).setScale(2, RoundingMode.HALF_UP)
    }

    var vaultAmountText by rememberSaveable(selectedVaultOption?.vault?.id, safePaymentAmount, maxVaultAmount) {
        val defaultAmount = if (
            initialSource != null &&
            initialSource.vaultId == selectedVaultOption?.vault?.id &&
            initialSource.vaultAmount <= maxVaultAmount
        ) {
            initialSource.vaultAmount
        } else {
            maxVaultAmount
        }
        mutableStateOf(defaultAmount.toPlainString().replace('.', ','))
    }

    var accountExpanded by remember { mutableStateOf(false) }
    var vaultExpanded by remember { mutableStateOf(false) }

    val parsedVaultAmount = parseCurrency(vaultAmountText)
    val vaultAmountError: String? = when {
        selectedVaultOption == null -> null
        vaultAmountText.isBlank() -> null
        parsedVaultAmount == null -> stringResource(R.string.payment_source_vault_amount_invalid)
        parsedVaultAmount > maxVaultAmount -> stringResource(
            R.string.payment_source_vault_amount_exceeded,
            maxVaultAmount.formatCurrency()
        )
        else -> null
    }

    val splitPreview = remember(selectedVaultOption, parsedVaultAmount, safePaymentAmount, effectiveVaultBalance) {
        if (selectedVaultOption == null) {
            PaymentSplitCalculator.split(
                total = safePaymentAmount,
                vaultBalance = BigDecimal.ZERO,
                requestedVaultAmount = BigDecimal.ZERO
            )
        } else {
            PaymentSplitCalculator.split(
                total = safePaymentAmount,
                vaultBalance = effectiveVaultBalance,
                requestedVaultAmount = parsedVaultAmount ?: BigDecimal.ZERO
            )
        }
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.payment_source_title),
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        color = OrangeNeon,
                        letterSpacing = 1.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.payment_source_close_cd)
                        )
                    }
                }
            }

            if (activeAccounts.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.payment_source_empty_accounts_title),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.payment_source_empty_accounts_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    Button(
                        onClick = {
                            onDismiss()
                            onNavigateToManageAccounts()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrangeNeon,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("payment_source_open_cost_center")
                    ) {
                        Text(
                            text = stringResource(R.string.payment_source_open_cost_center),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = {
                            onConfirm(
                                PaymentSource(
                                    accountId = null,
                                    vaultId = null,
                                    vaultAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                                    accountAmount = safePaymentAmount
                                )
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("payment_source_continue_unlinked")
                    ) {
                        Text(
                            text = stringResource(R.string.payment_source_continue_unlinked),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = accountExpanded && lockedAccountId == null,
                            onExpandedChange = {
                                if (lockedAccountId == null) {
                                    accountExpanded = !accountExpanded
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = selectedAccount?.name.orEmpty(),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.payment_source_account_label)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountExpanded) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = accountExpanded,
                                onDismissRequest = { accountExpanded = false }
                            ) {
                                activeAccounts.forEach { account ->
                                    DropdownMenuItem(
                                        text = { Text(account.name) },
                                        onClick = {
                                            selectedAccountId = account.id
                                            selectedVaultId = vaultOptions
                                                .firstOrNull { it.vault.active && it.vault.deletedAt == null && it.vault.accountId == account.id }
                                                ?.vault?.id
                                            accountExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                onDismiss()
                                onNavigateToManageAccounts()
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.payment_source_manage_accounts_cd),
                                tint = OrangeNeon
                            )
                        }
                    }
                }

                item {
                    val vaultDisplay = selectedVaultOption?.let {
                        val effective = if (it.vault.id == creditBackVaultId) {
                            (it.balance + creditBackAmount).setScale(2, RoundingMode.HALF_UP)
                        } else {
                            it.balance
                        }
                        stringResource(
                            R.string.payment_source_vault_option_format,
                            it.vault.name,
                            effective.formatCurrency()
                        )
                    } ?: stringResource(R.string.payment_source_no_vault_option)

                    ExposedDropdownMenuBox(
                        expanded = vaultExpanded,
                        onExpandedChange = { vaultExpanded = !vaultExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = vaultDisplay,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.payment_source_vault_label)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vaultExpanded) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = vaultExpanded,
                            onDismissRequest = { vaultExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.payment_source_no_vault_option)) },
                                onClick = {
                                    selectedVaultId = null
                                    vaultExpanded = false
                                }
                            )
                            accountVaults.forEach { option ->
                                val effective = if (option.vault.id == creditBackVaultId) {
                                    (option.balance + creditBackAmount).setScale(2, RoundingMode.HALF_UP)
                                } else {
                                    option.balance
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                R.string.payment_source_vault_option_format,
                                                option.vault.name,
                                                effective.formatCurrency()
                                            )
                                        )
                                    },
                                    onClick = {
                                        selectedVaultId = option.vault.id
                                        vaultExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (selectedVaultOption != null) {
                    item {
                        OutlinedTextField(
                            value = vaultAmountText,
                            onValueChange = { input ->
                                vaultAmountText = cleanCurrencyInput(input)
                            },
                            label = { Text(stringResource(R.string.payment_source_vault_amount_label)) },
                            supportingText = {
                                if (vaultAmountError != null) {
                                    Text(vaultAmountError, color = RedAlert)
                                } else {
                                    Text(
                                        stringResource(
                                            R.string.payment_source_vault_amount_max_hint,
                                            maxVaultAmount.formatCurrency()
                                        )
                                    )
                                }
                            },
                            isError = vaultAmountError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("payment_source_vault_amount_input")
                        )
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(
                                R.string.payment_source_remaining_in_account,
                                splitPreview.accountAmount.formatCurrency()
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                if (showLinkCardCheckbox) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = linkCardChecked,
                                onCheckedChange = { linkCardChecked = it }
                            )
                            Text(
                                text = "Vincular este cartão a esta conta",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val account = selectedAccount ?: return@Button
                            if (showLinkCardCheckbox && linkCardChecked) {
                                onLinkCardAccountSelected?.invoke(account.id)
                            }
                            if (selectedVaultOption == null) {
                                onConfirm(
                                    PaymentSource(
                                        accountId = account.id,
                                        vaultId = null,
                                        vaultAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                                        accountAmount = safePaymentAmount
                                    )
                                )
                            } else {
                                val chosen = (parsedVaultAmount ?: BigDecimal.ZERO)
                                    .setScale(2, RoundingMode.HALF_UP)
                                if (chosen > maxVaultAmount || chosen < BigDecimal.ZERO) return@Button
                                val split = PaymentSplitCalculator.split(
                                    total = safePaymentAmount,
                                    vaultBalance = effectiveVaultBalance,
                                    requestedVaultAmount = chosen
                                )
                                onConfirm(
                                    PaymentSource(
                                        accountId = account.id,
                                        vaultId = selectedVaultOption.vault.id,
                                        vaultAmount = split.vaultAmount,
                                        accountAmount = split.accountAmount
                                    )
                                )
                            }
                        },
                        enabled = vaultAmountError == null && selectedAccount != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrangeNeon,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("payment_source_confirm")
                    ) {
                        Text(
                            text = stringResource(R.string.payment_source_confirm),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Com contas - Claro")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Com contas - Escuro")
@Composable
private fun PaymentSourceSheetPreview() {
    val now = Instant.parse("2026-11-20T10:00:00Z")
    val acc = BankAccount(
        id = "acc-1",
        userId = "u1",
        name = "Nubank Principal",
        createdAt = now,
        updatedAt = now
    )
    val vault = Vault(
        id = "v-1",
        userId = "u1",
        accountId = "acc-1",
        name = "Manutenção",
        purpose = VaultPurpose.MANUTENCAO,
        trackingStartDate = LocalDate.of(2026, 11, 1),
        createdAt = now,
        updatedAt = now
    )
    CentralDoMotoristaTheme {
        PaymentSourceSheet(
            paymentAmount = BigDecimal("100.00"),
            accounts = listOf(acc),
            vaultOptions = listOf(VaultOption(vault, BigDecimal("60.00"))),
            onNavigateToManageAccounts = {},
            onConfirm = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, name = "Sem contas - Claro")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Sem contas - Escuro")
@Composable
private fun PaymentSourceSheetEmptyPreview() {
    CentralDoMotoristaTheme {
        PaymentSourceSheet(
            paymentAmount = BigDecimal("100.00"),
            accounts = emptyList(),
            vaultOptions = emptyList(),
            onNavigateToManageAccounts = {},
            onConfirm = {},
            onDismiss = {}
        )
    }
}
