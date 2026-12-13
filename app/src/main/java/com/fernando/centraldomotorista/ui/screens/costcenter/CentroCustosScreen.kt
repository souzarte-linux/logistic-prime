package com.fernando.centraldomotorista.ui.screens.costcenter

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.BankAccount
import com.fernando.centraldomotorista.data.model.FixedCost
import com.fernando.centraldomotorista.data.model.Vault
import com.fernando.centraldomotorista.ui.screens.costcenter.cards.CardsOverviewTab
import com.fernando.centraldomotorista.ui.screens.costcenter.cards.CardsOverviewViewModel
import com.fernando.centraldomotorista.ui.screens.costcenter.summary.CostCenterSummaryTab
import com.fernando.centraldomotorista.ui.screens.costcenter.summary.CostCenterSummaryViewModel
import com.fernando.centraldomotorista.ui.screens.costcenter.components.AccountFormSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.FixedCostCatalogSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.FixedCostFormSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.FixedCostPaymentSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.FixedCostValueSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultFormSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultMovementMode
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultMovementSheet
import com.fernando.centraldomotorista.ui.screens.costcenter.components.VaultStatementSheet
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.RedAlert
import kotlinx.coroutines.launch

enum class CentroCustosTab(@StringRes val labelRes: Int) {
    RESUMO(R.string.cost_center_tab_summary),
    CONTAS(R.string.cost_center_tab_accounts_vaults),
    FIXOS(R.string.cost_center_tab_fixed_costs),
    CARTOES(R.string.cost_center_tab_cards)
}

/**
 * Hub principal do Centro de Custos.
 *
 * @param initialTab Nome da aba inicial ([CentroCustosTab]).
 * @param aporteVaultId ID da caixinha para abrir automaticamente o fluxo de aporte via rota.
 * @param aporteAmount Valor sugerido de aporte recebido pela rota de navegação no formato
 *   `BigDecimal.toPlainString()` (ponto decimal, ex.: `"4.20"`).
 * @param onNavigateBack Callback para voltar à tela anterior.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CentroCustosScreen(
    initialTab: String? = null,
    aporteVaultId: String? = null,
    aporteAmount: String? = null,
    onNavigateBack: () -> Unit,
    onNavigateToCardDetail: (String) -> Unit = {},
    onNavigateToManageCards: () -> Unit = {},
    viewModel: AccountsVaultsViewModel = hiltViewModel(),
    fixedCostsViewModel: FixedCostsViewModel = hiltViewModel(),
    cardsViewModel: CardsOverviewViewModel = hiltViewModel(),
    summaryViewModel: CostCenterSummaryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val fixedCostsState by fixedCostsViewModel.uiState.collectAsStateWithLifecycle()
    val cardsState by cardsViewModel.uiState.collectAsStateWithLifecycle()
    val summaryState by summaryViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedTab by rememberSaveable(initialTab) {
        mutableStateOf(
            CentroCustosTab.entries.find { it.name.equals(initialTab, ignoreCase = true) }
                ?: CentroCustosTab.RESUMO
        )
    }

    var showAccountSheet by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<BankAccount?>(null) }

    var showVaultSheet by remember { mutableStateOf(false) }
    var editingVault by remember { mutableStateOf<Vault?>(null) }
    var preselectedAccountId by remember { mutableStateOf<String?>(null) }

    var movementTarget by remember { mutableStateOf<Pair<Vault, VaultMovementMode>?>(null) }
    var movementInitialAmount by remember { mutableStateOf<String?>(null) }
    var handledAporteRoute by rememberSaveable(aporteVaultId, aporteAmount) { mutableStateOf(false) }

    var pendingArchiveAccount by remember { mutableStateOf<BankAccount?>(null) }
    var pendingArchiveVault by remember { mutableStateOf<Vault?>(null) }

    var showCatalogSheet by remember { mutableStateOf(false) }
    var showFixedCostForm by remember { mutableStateOf(false) }
    var editingFixedCost by remember { mutableStateOf<FixedCost?>(null) }
    var valueSheetItem by remember { mutableStateOf<FixedCostItemUi?>(null) }
    var paymentSheetItem by remember { mutableStateOf<FixedCostItemUi?>(null) }
    var pendingDeleteFixedCost by remember { mutableStateOf<FixedCost?>(null) }

    LaunchedEffect(fixedCostsState.snackbarMessage) {
        fixedCostsState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg.resolve(context))
            fixedCostsViewModel.clearSnackbarMessage()
        }
    }

    LaunchedEffect(fixedCostsState.pendingValuePromptCost, fixedCostsState.items) {
        val pendingCost = fixedCostsState.pendingValuePromptCost ?: return@LaunchedEffect
        val itemUi = fixedCostsState.items.find { it.cost.id == pendingCost.id }
        if (itemUi != null) {
            valueSheetItem = itemUi
            fixedCostsViewModel.consumePendingValuePrompt()
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg.resolve(context))
            viewModel.clearSnackbarMessage()
        }
    }

    LaunchedEffect(aporteVaultId, aporteAmount, uiState.vaults) {
        if (!handledAporteRoute && !aporteVaultId.isNullOrBlank()) {
            val targetVault = uiState.vaults.find { it.id == aporteVaultId }
            if (targetVault != null) {
                selectedTab = CentroCustosTab.CONTAS
                movementInitialAmount = aporteAmount
                movementTarget = targetVault to VaultMovementMode.APORTE
                handledAporteRoute = true
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.cost_center_title),
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cost_center_back_cd),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val selectedIndex = CentroCustosTab.entries.indexOf(selectedTab).coerceAtLeast(0)
            TabRow(
                selectedTabIndex = selectedIndex,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = OrangeNeon,
                indicator = { tabPositions ->
                    if (selectedIndex < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedIndex]),
                            color = OrangeNeon
                        )
                    }
                }
            ) {
                CentroCustosTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                        text = {
                            Text(
                                text = stringResource(tab.labelRes),
                                fontWeight = if (tab == selectedTab) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        selectedContentColor = OrangeNeon,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when (selectedTab) {
                CentroCustosTab.RESUMO -> {
                    CostCenterSummaryTab(
                        uiState = summaryState,
                        onRetryLoad = { summaryViewModel.loadData() },
                        onNavigateToTab = { tab -> selectedTab = tab }
                    )
                }
                CentroCustosTab.CONTAS -> {
                    AccountsVaultsTab(
                        uiState = uiState,
                        onRetryLoad = { viewModel.retryLoad() },
                        onRetrySync = { viewModel.retrySync() },
                        onAddAccount = {
                            editingAccount = null
                            showAccountSheet = true
                        },
                        onEditAccount = { account ->
                            editingAccount = account
                            showAccountSheet = true
                        },
                        onArchiveAccount = { account ->
                            pendingArchiveAccount = account
                        },
                        onAddVault = { accountId ->
                            editingVault = null
                            preselectedAccountId = accountId
                            showVaultSheet = true
                        },
                        onEditVault = { vault ->
                            editingVault = vault
                            preselectedAccountId = vault.accountId
                            showVaultSheet = true
                        },
                        onArchiveVault = { vault ->
                            pendingArchiveVault = vault
                        },
                        onVaultMovement = { vault, mode ->
                            movementInitialAmount = null
                            movementTarget = vault to mode
                        },
                        onOpenStatement = { vault ->
                            viewModel.openStatement(vault)
                        }
                    )
                }
                CentroCustosTab.FIXOS -> {
                    FixedCostsTab(
                        uiState = fixedCostsState,
                        onRetryLoad = { fixedCostsViewModel.retryLoad() },
                        onAddClick = { showCatalogSheet = true },
                        onInformValue = { item ->
                            fixedCostsViewModel.clearActionError()
                            valueSheetItem = item
                        },
                        onRegisterPayment = { item ->
                            fixedCostsViewModel.clearActionError()
                            paymentSheetItem = item
                        },
                        onEditCost = { item ->
                            fixedCostsViewModel.clearActionError()
                            editingFixedCost = item.cost
                            showFixedCostForm = true
                        },
                        onToggleActive = { cost ->
                            fixedCostsViewModel.toggleActive(cost)
                        },
                        onDeleteCost = { cost ->
                            pendingDeleteFixedCost = cost
                        },
                        onUpdateReserveMode = { fixedCostsViewModel.updateReserveMode(it) },
                        onTogglePlannedWeekday = { fixedCostsViewModel.togglePlannedWeekday(it) },
                        onAddDayOff = { fixedCostsViewModel.addDayOff(it) },
                        onRemoveDayOff = { fixedCostsViewModel.removeDayOff(it) }
                    )
                }
                CentroCustosTab.CARTOES -> {
                    CardsOverviewTab(
                        uiState = cardsState,
                        onRetryLoad = { cardsViewModel.loadData() },
                        onOpenCardDetail = onNavigateToCardDetail,
                        onManageCards = onNavigateToManageCards,
                        onNavigateToAccounts = { selectedTab = CentroCustosTab.CONTAS },
                        onLinkDebitCard = { cardId, accountId ->
                            cardsViewModel.linkDebitCardToAccount(cardId, accountId)
                        },
                        onSetReminderEnabled = { cardsViewModel.setReminderEnabled(it) },
                        onToggleReminderOffset = { cardsViewModel.toggleReminderOffset(it) }
                    )
                }
            }
        }
    }

    if (showAccountSheet) {
        AccountFormSheet(
            existing = editingAccount,
            isSubmitting = uiState.isSubmitting,
            onSave = { name, institution, agency, lastDigits, accountType, informedBalance ->
                viewModel.saveAccount(
                    existing = editingAccount,
                    name = name,
                    institution = institution,
                    agency = agency,
                    lastDigits = lastDigits,
                    accountType = accountType,
                    informedBalance = informedBalance
                )
            },
            onDismiss = {
                showAccountSheet = false
                editingAccount = null
            }
        )
    }

    if (showVaultSheet) {
        val currentVault = editingVault
        VaultFormSheet(
            existing = currentVault,
            initialAccountId = preselectedAccountId,
            accounts = uiState.accounts,
            isCurrentMaintenanceVault = currentVault != null && currentVault.id == uiState.maintenanceVaultId,
            isSubmitting = uiState.isSubmitting,
            onSave = { accountId, name, purpose, initialBalance, goalAmount, isMaintenanceVault ->
                viewModel.saveVault(
                    existing = currentVault,
                    accountId = accountId,
                    name = name,
                    purpose = purpose,
                    initialBalance = initialBalance,
                    goalAmount = goalAmount,
                    isMaintenanceVault = isMaintenanceVault
                )
            },
            onDismiss = {
                showVaultSheet = false
                editingVault = null
                preselectedAccountId = null
            }
        )
    }

    movementTarget?.let { (vault, mode) ->
        val currentBalance = uiState.balancesByVaultId[vault.id] ?: vault.initialBalance
        val otherVaults = uiState.vaults.filter { it.id != vault.id }
        VaultMovementSheet(
            mode = mode,
            vault = vault,
            currentBalance = currentBalance,
            otherVaults = otherVaults,
            initialAmount = movementInitialAmount,
            isSubmitting = uiState.isSubmitting,
            onSubmit = { amountOrTarget, toVaultId, note, operationId ->
                when (mode) {
                    VaultMovementMode.APORTE -> viewModel.aportar(vault.id, amountOrTarget, note, operationId)
                    VaultMovementMode.RETIRADA -> viewModel.retirar(vault.id, amountOrTarget, note, operationId)
                    VaultMovementMode.TRANSFERENCIA -> viewModel.transferir(
                        fromVaultId = vault.id,
                        toVaultId = toVaultId.orEmpty(),
                        amount = amountOrTarget,
                        note = note,
                        operationId = operationId
                    )
                    VaultMovementMode.AJUSTE -> viewModel.ajustarSaldo(vault.id, amountOrTarget, note, operationId)
                }
            },
            onDismiss = {
                movementTarget = null
                movementInitialAmount = null
            }
        )
    }

    uiState.statementVault?.let { vault ->
        val vaultNames = remember(uiState.vaults) { uiState.vaults.associate { it.id to it.name } }
        VaultStatementSheet(
            vault = vault,
            currentBalance = uiState.balancesByVaultId[vault.id] ?: vault.initialBalance,
            entries = uiState.statementEntries,
            vaultNamesById = vaultNames,
            onDismiss = { viewModel.closeStatement() }
        )
    }

    pendingArchiveAccount?.let { account ->
        val activeVaultCount = uiState.vaults.count { it.accountId == account.id }
        val baseMessage = stringResource(R.string.cost_center_archive_account_message, account.name)
        val warningText = archiveAccountActiveVaultsWarning(activeVaultCount)?.asString()
        val fullMessage = if (warningText != null) "$baseMessage\n\n$warningText" else baseMessage
        AlertDialog(
            onDismissRequest = { pendingArchiveAccount = null },
            title = { Text(stringResource(R.string.cost_center_archive_account_title)) },
            text = { Text(fullMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingArchiveAccount = null
                        scope.launch { viewModel.archiveAccount(account.id) }
                    }
                ) {
                    Text(
                        stringResource(R.string.cost_center_action_archive),
                        color = RedAlert,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchiveAccount = null }) {
                    Text(stringResource(R.string.cost_center_action_cancel))
                }
            }
        )
    }

    pendingArchiveVault?.let { vault ->
        AlertDialog(
            onDismissRequest = { pendingArchiveVault = null },
            title = { Text(stringResource(R.string.cost_center_archive_vault_title)) },
            text = {
                Text(stringResource(R.string.cost_center_archive_vault_message, vault.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingArchiveVault = null
                        scope.launch { viewModel.archiveVault(vault.id) }
                    }
                ) {
                    Text(
                        stringResource(R.string.cost_center_action_archive),
                        color = RedAlert,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchiveVault = null }) {
                    Text(stringResource(R.string.cost_center_action_cancel))
                }
            }
        )
    }

    if (showCatalogSheet) {
        FixedCostCatalogSheet(
            templates = fixedCostsState.availableTemplates,
            onSelectTemplate = { tpl ->
                showCatalogSheet = false
                fixedCostsViewModel.addFromCatalog(tpl)
            },
            onCustomCost = {
                showCatalogSheet = false
                editingFixedCost = null
                showFixedCostForm = true
            },
            onDismiss = { showCatalogSheet = false }
        )
    }

    if (showFixedCostForm) {
        FixedCostFormSheet(
            existingCost = editingFixedCost,
            vaultOptions = fixedCostsState.vaultOptions,
            isSaving = fixedCostsState.isSaving,
            errorText = fixedCostsState.actionError,
            onSave = { name, category, periodicity, dueDay, dueMonth, vaultId, isVehicleRelated, notes, endDate ->
                val wasNew = editingFixedCost == null
                fixedCostsViewModel.saveFixedCostForm(
                    existingCost = editingFixedCost,
                    name = name,
                    category = category,
                    periodicity = periodicity,
                    dueDay = dueDay,
                    dueMonth = dueMonth,
                    vaultId = vaultId,
                    isVehicleRelated = isVehicleRelated,
                    notes = notes,
                    endDate = endDate,
                    onSuccess = { saved ->
                        showFixedCostForm = false
                        editingFixedCost = null
                        if (wasNew) {
                            fixedCostsState.items.find { it.cost.id == saved.id }?.let {
                                valueSheetItem = it
                            }
                        }
                    }
                )
            },
            onDismiss = {
                showFixedCostForm = false
                editingFixedCost = null
                fixedCostsViewModel.clearActionError()
            }
        )
    }

    valueSheetItem?.let { item ->
        FixedCostValueSheet(
            cost = item.cost,
            versions = item.versions,
            currentVersion = item.currentVersion,
            vaultOptions = fixedCostsState.vaultOptions,
            isSaving = fixedCostsState.isSaving,
            errorText = fixedCostsState.actionError,
            onSave = { amount, periodicity, dueDay, dueMonth, effectiveFrom, vaultId, isCorrection, versionId ->
                fixedCostsViewModel.saveValue(
                    cost = item.cost,
                    versions = item.versions,
                    amount = amount,
                    periodicity = periodicity,
                    dueDay = dueDay,
                    dueMonth = dueMonth,
                    effectiveFrom = effectiveFrom,
                    vaultId = vaultId,
                    isCorrection = isCorrection,
                    versionIdToCorrect = versionId,
                    onSuccess = { valueSheetItem = null }
                )
            },
            onDismiss = {
                valueSheetItem = null
                fixedCostsViewModel.clearActionError()
            }
        )
    }

    paymentSheetItem?.let { item ->
        FixedCostPaymentSheet(
            item = item,
            accounts = fixedCostsState.accounts,
            vaultOptions = fixedCostsState.vaultOptions,
            isSaving = fixedCostsState.isSaving,
            errorText = fixedCostsState.actionError,
            onNavigateToManageAccounts = {
                paymentSheetItem = null
                selectedTab = CentroCustosTab.CONTAS
            },
            onConfirmPayment = { competenceDate, amount, paidAt, paymentSource, operationId, notes ->
                fixedCostsViewModel.payFixedCost(
                    item = item,
                    competenceDate = competenceDate,
                    amount = amount,
                    paidAt = paidAt,
                    paymentSource = paymentSource,
                    operationId = operationId,
                    notes = notes,
                    onSuccess = { paymentSheetItem = null }
                )
            },
            onDismiss = {
                paymentSheetItem = null
                fixedCostsViewModel.clearActionError()
            }
        )
    }

    pendingDeleteFixedCost?.let { cost ->
        AlertDialog(
            onDismissRequest = { pendingDeleteFixedCost = null },
            title = { Text(stringResource(R.string.fixed_cost_delete_title)) },
            text = { Text(stringResource(R.string.fixed_cost_delete_message, cost.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteFixedCost = null
                        fixedCostsViewModel.deleteFixedCost(cost)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.fixed_cost_delete),
                        color = RedAlert,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFixedCost = null }) {
                    Text(stringResource(R.string.cost_center_action_cancel))
                }
            }
        )
    }
}
