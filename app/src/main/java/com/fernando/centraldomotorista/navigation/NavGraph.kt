package com.fernando.centraldomotorista.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.fernando.centraldomotorista.auth.AuthViewModel
import com.fernando.centraldomotorista.auth.GoogleAuthClient
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.remote.supabase
import com.fernando.centraldomotorista.ui.screens.home.HomeScreen
import com.fernando.centraldomotorista.ui.screens.home.HomeViewModel
import com.fernando.centraldomotorista.ui.screens.login.LoginScreen
import com.fernando.centraldomotorista.ui.theme.OrangeNeon
import com.fernando.centraldomotorista.ui.theme.BottomNavDark
import com.fernando.centraldomotorista.ui.theme.BottomNavLight
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.fernando.centraldomotorista.auth.BiometricAuthHelper
import com.fernando.centraldomotorista.ui.common.period.PeriodFilter
import com.fernando.centraldomotorista.ui.components.AppDrawerContent
import com.fernando.centraldomotorista.ui.theme.RedAlert
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Login : Screen("login", "Login", Icons.Default.Lock)
    object Inicio : Screen("inicio", "Início", Icons.Default.Home)
    object Painel : Screen("painel", "Painel", Icons.Default.BarChart)
    object Rota : Screen("rota_hub", "Rota", Icons.AutoMirrored.Filled.AltRoute)
    object Relatorios : Screen("relatorios", "Relatórios", Icons.Default.Assessment)
    object Historico : Screen("historico", "Histórico", Icons.Default.History)
    
    // Actions & Forms
    object LancarRota : Screen("lancar_rota", "Lançar Rota", Icons.Default.Navigation)
    object LancarTotalDia : Screen("lancar_total_dia", "Total do Dia", Icons.Default.CalendarToday)
    object FuelExpense : Screen("fuel_expense", "Novo Abastecimento", Icons.Default.LocalGasStation)
    object MealExpense : Screen("meal_expense", "Lançamento de Alimentação", Icons.Default.Restaurant)
    object LancarManutencao : Screen("lancar-manutencao", "Lançar Manutenção", Icons.Default.Build)
    
    // Menu Lateral - Cadastro & Operacional
    object Empresas : Screen("empresas", "Empresas", Icons.Default.Business)
    object GasStations : Screen("postos", "Postos de Gasolina", Icons.Default.LocalGasStation)
    object Emissores : Screen("emissores", "Emissores", Icons.AutoMirrored.Filled.ReceiptLong)
    object Plataformas : Screen("plataformas", "Apps", Icons.Default.Apps)
    companion object {
        val Apps = Plataformas
    }
    object EditPlatform : Screen("edit_platform/{platformId}", "Editar Plataforma", Icons.Default.Edit)
    object CreatePlatform : Screen("create_platform", "Nova Plataforma", Icons.Default.Add)
    object Bandeiras : Screen("bandeiras", "Bandeiras", Icons.Default.CreditCard)
    object MonitoramentoPecas : Screen("monitoramento-pecas", "Monitoramento Peças", Icons.Default.Build)
    object DeliveryRoutes : Screen("delivery_routes", "Rotas", Icons.AutoMirrored.Filled.AltRoute)
    object DeliveryPartners : Screen("delivery_partners", "Entregadores Parceiros", Icons.Default.TwoWheeler)
    object CreateDeliveryPartner : Screen("create_delivery_partner", "Novo Entregador", Icons.Default.PersonAdd)
    
    // Suporte a telas auxiliares existentes
    object CreditCards : Screen("credit_cards", "Gerenciamento de Cartões", Icons.Default.CreditCard)
    object PartProducts : Screen("part_products", "Produtos & Marcas", Icons.Default.Category)
    object Faturas : Screen("faturas", "Contas a Receber", Icons.AutoMirrored.Filled.ReceiptLong)
    object CentroCustos : Screen("centro_custos", "Centro de Custos", Icons.Default.AccountBalance)
    object ReservaASeparar : Screen("reserva_a_separar", "Reserva a separar", Icons.Default.Savings)
}

val bottomNavItems = listOf(
    Screen.Inicio,
    Screen.Painel,
    Screen.Rota,
    Screen.Relatorios,
    Screen.Historico,
)

object MasterRouteHandoffQueue {
    private val queue = ArrayDeque<com.fernando.centraldomotorista.ui.screens.routes.master.MasterRouteHandOffItem>()

    fun setQueue(items: List<com.fernando.centraldomotorista.ui.screens.routes.master.MasterRouteHandOffItem>) {
        queue.clear()
        queue.addAll(items)
    }

    fun poll(): com.fernando.centraldomotorista.ui.screens.routes.master.MasterRouteHandOffItem? = queue.removeFirstOrNull()
    fun hasNext(): Boolean = queue.isNotEmpty()
    fun clear() = queue.clear()
}

@Composable
fun CentralDoMotoristaApp(
    authViewModel: AuthViewModel = viewModel(),
    isDarkMode: Boolean = true,
    onThemeToggle: (Boolean) -> Unit = {}
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val context = LocalContext.current
    val googleAuthClient = remember { GoogleAuthClient(context) }

    val isUserLoggedIn = supabase.auth.currentUserOrNull() != null
    val homeViewModel: HomeViewModel = viewModel()
    val partMaintenanceViewModel: com.fernando.centraldomotorista.ui.screens.pecas.PartMaintenanceViewModel = viewModel()

    val isBiometricEnabled by authViewModel.isBiometricEnabled.collectAsStateWithLifecycle()
    val isBiometricAvailable = remember { BiometricAuthHelper.isBiometricAvailable(context) }
    var isBiometricAuthenticated by remember { mutableStateOf(false) }

    val requireBiometricOnStart = isUserLoggedIn && isBiometricEnabled && isBiometricAvailable

    val startDestination = remember {
        if (isUserLoggedIn && (!isBiometricEnabled || !isBiometricAvailable)) {
            Screen.Inicio.route
        } else {
            Screen.Login.route
        }
    }

    LaunchedEffect(requireBiometricOnStart) {
        if (requireBiometricOnStart && !isBiometricAuthenticated) {
            val activity = context as? FragmentActivity
            if (activity != null) {
                BiometricAuthHelper.showBiometricPrompt(
                    activity = activity,
                    onSuccess = {
                        isBiometricAuthenticated = true
                        homeViewModel.refresh()
                        navController.navigate(Screen.Inicio.route) {
                            popUpTo(Screen.Login.route) { inclusive = true }
                        }
                    },
                    onError = {
                        // Permanece na tela de login
                    }
                )
            }
        }
    }

    val isCurrentDestination: (String) -> Boolean = { route ->
        currentRoute == route || currentRoute?.startsWith("$route?") == true
    }
    val showBottomBar = bottomNavItems.any { isCurrentDestination(it.route) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()
    var showLogoutConfirmation by remember { mutableStateOf(false) }

    if (showLogoutConfirmation) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmation = false },
            title = {
                Text(
                    text = "Sair da Conta",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "Tem certeza de que deseja sair da sua conta? Será necessário fazer login novamente.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirmation = false
                        authViewModel.signOut(googleAuthClient)
                        navController.navigate(Screen.Login.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RedAlert,
                        contentColor = Color.White
                    )
                ) {
                    Text("Sair", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirmation = false }) {
                    Text("Cancelar", color = MaterialTheme.colorScheme.onSurface)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = showBottomBar,
        drawerContent = {
            AppDrawerContent(
                profile = homeUiState.profile,
                currentRoute = currentRoute,
                isDarkMode = isDarkMode,
                onThemeToggle = onThemeToggle,
                onNavigateToRoute = { route ->
                    coroutineScope.launch {
                        drawerState.close()
                        if (route == Screen.Inicio.route) {
                            if (!isCurrentDestination(Screen.Inicio.route)) {
                                navController.navigate(Screen.Inicio.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = false
                                    }
                                    launchSingleTop = true
                                }
                            }
                        } else if (route == Screen.Relatorios.route) {
                            if (!isCurrentDestination(Screen.Relatorios.route)) {
                                navController.navigate(Screen.Relatorios.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        } else {
                            navController.navigate(route)
                        }
                    }
                },
                onSignOutClick = {
                    coroutineScope.launch {
                        drawerState.close()
                        showLogoutConfirmation = true
                    }
                }
            )
        }
    ) {
        Scaffold(
        bottomBar = {
            if (showBottomBar) {
                val bottomNavContainerColor = if (isDarkMode) BottomNavDark else BottomNavLight
                NavigationBar(
                    containerColor = bottomNavContainerColor,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    bottomNavItems.forEach { screen ->
                        val selected = isCurrentDestination(screen.route)
                        NavigationBarItem(
                            icon = {
                                Icon(
                                    imageVector = screen.icon,
                                    contentDescription = screen.title
                                )
                            },
                            label = {
                                Text(
                                    text = screen.title,
                                    fontSize = 10.sp,
                                    letterSpacing = (-0.2).sp,
                                    maxLines = 1,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            selected = selected,
                            onClick = {
                                if (!isCurrentDestination(screen.route)) {
                                    navController.navigate(screen.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = (screen.route != Screen.Inicio.route)
                                        }
                                        launchSingleTop = true
                                        restoreState = (screen.route != Screen.Inicio.route)
                                    }
                                } else if (screen.route == Screen.Inicio.route) {
                                    homeViewModel.triggerScrollToTop()
                                }
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = OrangeNeon,
                                selectedTextColor = OrangeNeon,
                                indicatorColor = OrangeNeon.copy(alpha = 0.15f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Login.route) {
                LoginScreen(
                    authViewModel = authViewModel,
                    onLoginSuccess = {
                        homeViewModel.refresh()
                        navController.navigate(Screen.Inicio.route) {
                            popUpTo(Screen.Login.route) { inclusive = true }
                        }
                    }
                )
            }

            composable(Screen.Inicio.route) {
                HomeScreen(
                    viewModel = homeViewModel,
                    isDarkMode = isDarkMode,
                    onThemeToggle = onThemeToggle,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onNavigateToCreateRoute = {
                        navController.navigate(Screen.LancarRota.route)
                    },
                    onNavigateToCreateDailyTotal = {
                        navController.navigate(Screen.LancarTotalDia.route)
                    },
                    onNavigateToReports = {
                        navController.navigate(Screen.Relatorios.route)
                    },
                    onNavigateToFuelExpense = {
                        navController.navigate(Screen.FuelExpense.route)
                    },
                    onNavigateToMealExpense = {
                        navController.navigate(Screen.MealExpense.route)
                    },
                    onNavigateToMaintenanceExpense = {
                        partMaintenanceViewModel.openAddDialog()
                        navController.navigate(Screen.LancarManutencao.route)
                    },
                    onNavigateToCreateMaintenanceFromAlert = { part ->
                        partMaintenanceViewModel.openAddFromAlert(part)
                        navController.navigate(Screen.LancarManutencao.route)
                    },
                    onNavigateToEditMaintenance = { part ->
                        partMaintenanceViewModel.startEditing(part)
                        navController.navigate(Screen.LancarManutencao.route)
                    },
                    onNavigateToDeliveryPartners = {
                        navController.navigate(Screen.DeliveryPartners.route)
                    },
                    onNavigateToFaturas = {
                        navController.navigate(Screen.Faturas.route)
                    },
                    onNavigateToHistorico = {
                        navController.navigate(Screen.Historico.route)
                    },
                    onNavigateToRoute = { route ->
                        navController.navigate(route)
                    },
                    onSignOut = {
                        authViewModel.signOut(googleAuthClient)
                        navController.navigate(Screen.Login.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }

            composable(
                route = "${Screen.FuelExpense.route}?itemId={itemId}",
                arguments = listOf(navArgument("itemId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                })
            ) { backStackEntry ->
                val itemId = backStackEntry.arguments?.getString("itemId")
                val fuelViewModel: com.fernando.centraldomotorista.ui.screens.expenses.FuelExpenseViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.expenses.FuelExpenseScreen(
                    itemId = itemId,
                    viewModel = fuelViewModel,
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    },
                    onNavigateToGasStations = { navController.navigate(Screen.GasStations.route) },
                    onNavigateToManageCards = { navController.navigate(Screen.CreditCards.route) },
                    onNavigateToManageAccounts = { navController.navigate(Screen.CentroCustos.route) }
                )
            }

            composable(
                route = "${Screen.MealExpense.route}?itemId={itemId}",
                arguments = listOf(navArgument("itemId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                })
            ) { backStackEntry ->
                val itemId = backStackEntry.arguments?.getString("itemId")
                val mealViewModel: com.fernando.centraldomotorista.ui.screens.expenses.MealExpenseViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.expenses.MealExpenseScreen(
                    itemId = itemId,
                    viewModel = mealViewModel,
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    },
                    onNavigateToCompanies = { navController.navigate(Screen.Empresas.route) },
                    onNavigateToManageCards = { navController.navigate(Screen.CreditCards.route) },
                    onNavigateToManageAccounts = { navController.navigate(Screen.CentroCustos.route) }
                )
            }

            // Cadastro - Postos de Gasolina
            composable(Screen.GasStations.route) {
                val gasStationViewModel: com.fernando.centraldomotorista.ui.screens.gasstations.GasStationViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.gasstations.GasStationScreen(
                    viewModel = gasStationViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            // Alias legado
            composable("gas_stations") {
                val gasStationViewModel: com.fernando.centraldomotorista.ui.screens.gasstations.GasStationViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.gasstations.GasStationScreen(
                    viewModel = gasStationViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Empresas
            composable(Screen.Empresas.route) {
                val empresasViewModel: com.fernando.centraldomotorista.ui.screens.empresas.EmpresasViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.empresas.EmpresasScreen(
                    viewModel = empresasViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Emissores
            composable(Screen.Emissores.route) {
                val emissoresViewModel: com.fernando.centraldomotorista.ui.screens.emissores.EmissoresViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.emissores.EmissoresScreen(
                    viewModel = emissoresViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Apps & Plataformas (Acesso exclusivo via Drawer)
            val navigateBackFromPlatforms: () -> Unit = {
                if (!navController.popBackStack()) {
                    navController.navigate(Screen.Inicio.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }

            composable(
                route = "${Screen.Plataformas.route}?fromDrawer={fromDrawer}",
                arguments = listOf(
                    navArgument("fromDrawer") {
                        type = NavType.BoolType
                        defaultValue = true
                    }
                )
            ) {
                val platformsViewModel: com.fernando.centraldomotorista.ui.screens.apps.PlatformsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.apps.PlatformsScreen(
                    viewModel = platformsViewModel,
                    onNavigateBack = navigateBackFromPlatforms,
                    onNavigateToEditPlatform = { platformId ->
                        navController.navigate("edit_platform/$platformId")
                    },
                    onNavigateToCreatePlatform = {
                        navController.navigate("create_platform")
                    }
                )
            }
            composable(Screen.Plataformas.route) {
                val platformsViewModel: com.fernando.centraldomotorista.ui.screens.apps.PlatformsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.apps.PlatformsScreen(
                    viewModel = platformsViewModel,
                    onNavigateBack = navigateBackFromPlatforms,
                    onNavigateToEditPlatform = { platformId ->
                        navController.navigate("edit_platform/$platformId")
                    },
                    onNavigateToCreatePlatform = {
                        navController.navigate("create_platform")
                    }
                )
            }
            composable("apps") {
                val platformsViewModel: com.fernando.centraldomotorista.ui.screens.apps.PlatformsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.apps.PlatformsScreen(
                    viewModel = platformsViewModel,
                    onNavigateBack = navigateBackFromPlatforms,
                    onNavigateToEditPlatform = { platformId ->
                        navController.navigate("edit_platform/$platformId")
                    },
                    onNavigateToCreatePlatform = {
                        navController.navigate("create_platform")
                    }
                )
            }

            // Tela Comum - Edição de Plataforma
            composable(
                route = "edit_platform/{platformId}",
                arguments = listOf(navArgument("platformId") { type = NavType.StringType })
            ) { backStackEntry ->
                val platformId = backStackEntry.arguments?.getString("platformId") ?: ""
                val editPlatformViewModel: com.fernando.centraldomotorista.ui.screens.apps.PlatformsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.apps.EditPlatformScreen(
                    platformId = platformId,
                    viewModel = editPlatformViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Tela Comum - Criação de Nova Plataforma
            composable("create_platform") {
                val editPlatformViewModel: com.fernando.centraldomotorista.ui.screens.apps.PlatformsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.apps.EditPlatformScreen(
                    platformId = null,
                    viewModel = editPlatformViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Financeiro - Contas a Receber / Faturas
            composable(Screen.Faturas.route) {
                val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val reservePort = remember(appContext) {
                    runCatching {
                        dagger.hilt.android.EntryPointAccessors.fromApplication(
                            appContext,
                            com.fernando.centraldomotorista.di.CostCenterEntryPoint::class.java
                        ).reserveAllocationService()
                    }.getOrNull()
                }
                val faturasViewModel: com.fernando.centraldomotorista.ui.screens.faturas.FaturasViewModel =
                    remember(reservePort) {
                        com.fernando.centraldomotorista.ui.screens.faturas.FaturasViewModel(
                            reservePort = reservePort
                        )
                    }
                com.fernando.centraldomotorista.ui.screens.faturas.FaturasScreen(
                    viewModel = faturasViewModel,
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }
            composable("faturas") {
                val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val reservePort = remember(appContext) {
                    runCatching {
                        dagger.hilt.android.EntryPointAccessors.fromApplication(
                            appContext,
                            com.fernando.centraldomotorista.di.CostCenterEntryPoint::class.java
                        ).reserveAllocationService()
                    }.getOrNull()
                }
                val faturasViewModel: com.fernando.centraldomotorista.ui.screens.faturas.FaturasViewModel =
                    remember(reservePort) {
                        com.fernando.centraldomotorista.ui.screens.faturas.FaturasViewModel(
                            reservePort = reservePort
                        )
                    }
                com.fernando.centraldomotorista.ui.screens.faturas.FaturasScreen(
                    viewModel = faturasViewModel,
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            // Cadastro - Bandeiras
            composable(Screen.Bandeiras.route) {
                val bandeirasViewModel: com.fernando.centraldomotorista.ui.screens.bandeiras.BandeirasViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.bandeiras.BandeirasScreen(
                    viewModel = bandeirasViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Rotas de Entrega
            composable(Screen.DeliveryRoutes.route) {
                val deliveryRoutesViewModel: com.fernando.centraldomotorista.ui.screens.deliveryroutes.DeliveryRoutesViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliveryroutes.DeliveryRoutesScreen(
                    viewModel = deliveryRoutesViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable("rotas") {
                val deliveryRoutesViewModel: com.fernando.centraldomotorista.ui.screens.deliveryroutes.DeliveryRoutesViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliveryroutes.DeliveryRoutesScreen(
                    viewModel = deliveryRoutesViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Entregadores Parceiros (Tela 1: Listagem)
            composable(Screen.DeliveryPartners.route) {
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersScreen(
                    viewModel = deliveryPartnersViewModel,
                    onNavigateToPartnerRoutes = { partnerId ->
                        navController.navigate("partner_routes/$partnerId")
                    },
                    onNavigateToCreatePartner = {
                        navController.navigate("create_delivery_partner")
                    },
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable("entregadores") {
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersScreen(
                    viewModel = deliveryPartnersViewModel,
                    onNavigateToPartnerRoutes = { partnerId ->
                        navController.navigate("partner_routes/$partnerId")
                    },
                    onNavigateToCreatePartner = {
                        navController.navigate("create_delivery_partner")
                    },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Tela 2: Rotas dos Parceiros (Detalhes do parceiro + sessões)
            composable(
                route = "partner_routes/{partnerId}",
                arguments = listOf(navArgument("partnerId") { type = NavType.StringType })
            ) { backStackEntry ->
                val partnerId = backStackEntry.arguments?.getString("partnerId") ?: ""
                val partnerRoutesViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.PartnerRoutesViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.PartnerRoutesScreen(
                    partnerId = partnerId,
                    viewModel = partnerRoutesViewModel,
                    onNavigateToNewSession = { id ->
                        navController.navigate("new_partner_session/$id")
                    },
                    onNavigateToCloseSession = { sessionId ->
                        navController.navigate("close_partner_session/$sessionId")
                    },
                    onNavigateToEditPartner = { id ->
                        navController.navigate("edit_delivery_partner/$id")
                    },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Formulário de Cadastro de Novo Entregador
            composable(Screen.CreateDeliveryPartner.route) {
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnerFormScreen(
                    partnerId = null,
                    viewModel = deliveryPartnersViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToPartnerPlatformEdit = { pId, platId ->
                        navController.navigate("partner_platform_edit?partnerId=${pId ?: ""}&platformId=${platId ?: ""}")
                    }
                )
            }
            composable("novo_entregador") {
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnerFormScreen(
                    partnerId = null,
                    viewModel = deliveryPartnersViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToPartnerPlatformEdit = { pId, platId ->
                        navController.navigate("partner_platform_edit?partnerId=${pId ?: ""}&platformId=${platId ?: ""}")
                    }
                )
            }

            // Formulário de Edição de Entregador Existente
            composable(
                route = "edit_delivery_partner/{partnerId}",
                arguments = listOf(navArgument("partnerId") { type = NavType.StringType })
            ) { backStackEntry ->
                val partnerId = backStackEntry.arguments?.getString("partnerId") ?: ""
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnerFormScreen(
                    partnerId = partnerId,
                    viewModel = deliveryPartnersViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToPartnerPlatformEdit = { pId, platId ->
                        navController.navigate("partner_platform_edit?partnerId=${pId ?: ""}&platformId=${platId ?: ""}")
                    }
                )
            }

            // Tela Replicada Nova/Editar Plataforma no contexto do Entregador
            composable(
                route = "partner_platform_edit?partnerId={partnerId}&platformId={platformId}",
                arguments = listOf(
                    navArgument("partnerId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("platformId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val partnerId = backStackEntry.arguments?.getString("partnerId")
                val platformId = backStackEntry.arguments?.getString("platformId")
                val deliveryPartnersViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.DeliveryPartnersViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.PartnerPlatformEditScreen(
                    partnerId = partnerId,
                    platformId = platformId,
                    deliveryPartnersViewModel = deliveryPartnersViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Sessão de Trabalho - Iniciar Nova Sessão
            composable(
                route = "new_partner_session/{partnerId}",
                arguments = listOf(navArgument("partnerId") { type = NavType.StringType })
            ) { backStackEntry ->
                val partnerId = backStackEntry.arguments?.getString("partnerId") ?: ""
                val newSessionViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.NewPartnerSessionViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.NewPartnerSessionScreen(
                    partnerId = partnerId,
                    viewModel = newSessionViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onSessionCreated = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            // Sessão de Trabalho - Fechar Sessão e Pagar
            composable(
                route = "close_partner_session/{sessionId}",
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { backStackEntry ->
                val sessionId = backStackEntry.arguments?.getString("sessionId") ?: ""
                val closeSessionViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.ClosePartnerSessionViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.ClosePartnerSessionScreen(
                    sessionId = sessionId,
                    viewModel = closeSessionViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onSessionClosed = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            // Sessão da Rota - Visualização e Edição
            composable(
                route = "session_route?sessionId={sessionId}&expenseId={expenseId}&readOnly={readOnly}",
                arguments = listOf(
                    navArgument("sessionId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("expenseId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("readOnly") {
                        type = NavType.BoolType
                        defaultValue = true
                    }
                )
            ) { backStackEntry ->
                val sessionId = backStackEntry.arguments?.getString("sessionId")
                val expenseId = backStackEntry.arguments?.getString("expenseId")
                val readOnly = backStackEntry.arguments?.getBoolean("readOnly") ?: true
                val sessionRouteViewModel: com.fernando.centraldomotorista.ui.screens.deliverypartners.SessionRouteViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.deliverypartners.SessionRouteScreen(
                    sessionId = sessionId,
                    expenseId = expenseId,
                    initialReadOnly = readOnly,
                    viewModel = sessionRouteViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Cadastro - Monitoramento Peças
            composable(Screen.MonitoramentoPecas.route) {
                com.fernando.centraldomotorista.ui.screens.pecas.PartMaintenanceScreen(
                    viewModel = partMaintenanceViewModel,
                    onNavigateToLancarManutencao = { navController.navigate(Screen.LancarManutencao.route) },
                    onNavigateToPartProducts = { navController.navigate("part_products") },
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }
            composable("part_maintenance") {
                com.fernando.centraldomotorista.ui.screens.pecas.PartMaintenanceScreen(
                    viewModel = partMaintenanceViewModel,
                    onNavigateToLancarManutencao = { navController.navigate(Screen.LancarManutencao.route) },
                    onNavigateToPartProducts = { navController.navigate("part_products") },
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            // Formulário Dedicado - Lançar / Editar Manutenção
            composable(
                route = "${Screen.LancarManutencao.route}?itemId={itemId}",
                arguments = listOf(navArgument("itemId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                })
            ) { backStackEntry ->
                val itemId = backStackEntry.arguments?.getString("itemId")
                com.fernando.centraldomotorista.ui.screens.pecas.LancarManutencaoScreen(
                    itemId = itemId,
                    viewModel = partMaintenanceViewModel,
                    onNavigateToManageCards = { navController.navigate(Screen.CreditCards.route) },
                    onNavigateToManageAccounts = { navController.navigate(Screen.CentroCustos.route) },
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            // Produtos & Marcas de Peças (acessada a partir do Monitoramento de Peças)
            composable("part_products") {
                val partProductsViewModel: com.fernando.centraldomotorista.ui.screens.partproducts.PartProductsViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.partproducts.PartProductsScreen(
                    viewModel = partProductsViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Gerenciamento de Cartões (Cartões, Emissores e Bandeiras em abas)
            composable(Screen.CreditCards.route) {
                com.fernando.centraldomotorista.ui.screens.cards.CardManagementScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToCardDetail = { cardId ->
                        navController.navigate("card_detail/$cardId")
                    }
                )
            }

            composable(
                route = "${Screen.LancarRota.route}?itemId={itemId}&platformId={platformId}&deliveredPackages={deliveredPackages}&origin={origin}&destination={destination}&masterRouteId={masterRouteId}&smallPackagesCount={smallPackagesCount}&largePackagesCount={largePackagesCount}&distanceKm={distanceKm}&startKm={startKm}&endKm={endKm}&routeDate={routeDate}&startTime={startTime}&endTime={endTime}&notes={notes}",
                arguments = listOf(
                    navArgument("itemId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("platformId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("deliveredPackages") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                    navArgument("origin") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("destination") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("masterRouteId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("smallPackagesCount") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                    navArgument("largePackagesCount") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                    navArgument("distanceKm") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("startKm") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("endKm") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("routeDate") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("startTime") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("endTime") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("notes") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val itemId = backStackEntry.arguments?.getString("itemId")
                val platformId = backStackEntry.arguments?.getString("platformId")
                val deliveredPackages = backStackEntry.arguments?.getInt("deliveredPackages") ?: 0
                val rawOrigin = backStackEntry.arguments?.getString("origin")
                val origin = if (!rawOrigin.isNullOrBlank()) java.net.URLDecoder.decode(rawOrigin, "UTF-8") else null
                val destination = backStackEntry.arguments?.getString("destination")
                val masterRouteId = backStackEntry.arguments?.getString("masterRouteId")

                val smallPackagesCount = backStackEntry.arguments?.getInt("smallPackagesCount") ?: 0
                val largePackagesCount = backStackEntry.arguments?.getInt("largePackagesCount") ?: 0
                val distanceKm = backStackEntry.arguments?.getString("distanceKm")?.toBigDecimalOrNull()
                val startKm = backStackEntry.arguments?.getString("startKm")?.toBigDecimalOrNull()
                val endKm = backStackEntry.arguments?.getString("endKm")?.toBigDecimalOrNull()
                val routeDateStr = backStackEntry.arguments?.getString("routeDate")
                val routeDate = routeDateStr?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                val startTimeStr = backStackEntry.arguments?.getString("startTime")
                val startTime = startTimeStr?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
                val endTimeStr = backStackEntry.arguments?.getString("endTime")
                val endTime = endTimeStr?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
                val rawNotes = backStackEntry.arguments?.getString("notes")
                val notes = if (!rawNotes.isNullOrBlank()) java.net.URLDecoder.decode(rawNotes, "UTF-8") else null

                val routeViewModel: com.fernando.centraldomotorista.ui.screens.routes.NewRouteViewModel = viewModel()

                LaunchedEffect(backStackEntry) {
                    if (itemId == null && (deliveredPackages > 0 || smallPackagesCount > 0 || largePackagesCount > 0)) {
                        routeViewModel.applyMasterRouteHandOff(
                            platformId = platformId,
                            packagesCount = deliveredPackages,
                            origin = origin,
                            destination = destination,
                            masterRouteId = masterRouteId,
                            smallPackagesCount = smallPackagesCount,
                            largePackagesCount = largePackagesCount,
                            routeDate = routeDate,
                            startTime = startTime,
                            endTime = endTime,
                            startKm = startKm,
                            endKm = endKm,
                            distanceKm = distanceKm,
                            notes = notes
                        )
                    }
                }

                com.fernando.centraldomotorista.ui.screens.routes.NewRouteScreen(
                    itemId = itemId,
                    viewModel = routeViewModel,
                    onNavigateBack = {
                        MasterRouteHandoffQueue.clear()
                        navController.popBackStack()
                    },
                    onRouteSaved = {
                        homeViewModel.refresh()
                        if (MasterRouteHandoffQueue.hasNext()) {
                            val nextItem = MasterRouteHandoffQueue.poll()!!
                            val encodedOrigin = java.net.URLEncoder.encode(nextItem.origin ?: "", "UTF-8")
                            val encodedNotes = java.net.URLEncoder.encode(nextItem.notes, "UTF-8")
                            navController.popBackStack()
                            navController.navigate(
                                "${Screen.LancarRota.route}?platformId=${nextItem.platformId ?: ""}&deliveredPackages=${nextItem.totalPackages}&origin=$encodedOrigin&masterRouteId=${nextItem.masterRouteId}&smallPackagesCount=${nextItem.smallPackagesCount}&largePackagesCount=${nextItem.largePackagesCount}&distanceKm=${nextItem.proratedKm}&startKm=${nextItem.startKm}&endKm=${nextItem.endKm}&routeDate=${nextItem.routeDate}&startTime=${nextItem.startTime}&endTime=${nextItem.endTime}&notes=$encodedNotes"
                            )
                        } else {
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable(
                route = "${Screen.LancarTotalDia.route}?itemId={itemId}",
                arguments = listOf(navArgument("itemId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                })
            ) { backStackEntry ->
                val itemId = backStackEntry.arguments?.getString("itemId")
                val totalDiaViewModel: com.fernando.centraldomotorista.ui.screens.dailytotal.LancarTotalDiaViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.dailytotal.LancarTotalDiaScreen(
                    itemId = itemId,
                    viewModel = totalDiaViewModel,
                    onNavigateBack = {
                        homeViewModel.refresh()
                        navController.popBackStack()
                    }
                )
            }

            composable(Screen.Painel.route) {
                val painelViewModel: com.fernando.centraldomotorista.ui.screens.painel.PainelViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.painel.PainelScreen(
                    viewModel = painelViewModel,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onNavigateToCreateRoute = {
                        navController.navigate(Screen.LancarRota.route)
                    },
                    onNavigateToCreateDailyTotal = {
                        navController.navigate(Screen.LancarTotalDia.route)
                    },
                    onNavigateToFuelExpense = {
                        navController.navigate(Screen.FuelExpense.route)
                    },
                    onNavigateToMaintenanceExpense = {
                        partMaintenanceViewModel.openAddDialog()
                        navController.navigate(Screen.LancarManutencao.route)
                    },
                    onNavigateToMealExpense = {
                        navController.navigate(Screen.MealExpense.route)
                    },
                    onNavigateToApps = {
                        navController.navigate(Screen.Plataformas.route)
                    },
                    onNavigateToHistory = {
                        navController.navigate(Screen.Historico.route)
                    },
                    onNavigateToPartners = {
                        navController.navigate(Screen.DeliveryPartners.route)
                    }
                )
            }

            // 5ª Aba: Aba "Rota" do Usuário Master (Hub, Scanner e Cockpit)
            composable(Screen.Rota.route) {
                val routeHomeViewModel: com.fernando.centraldomotorista.ui.screens.routes.master.RouteHomeViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.routes.master.RouteHomeScreen(
                    viewModel = routeHomeViewModel,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onNavigateToScanner = { routeId ->
                        navController.navigate("route_scanner/$routeId")
                    },
                    onNavigateToCockpit = { routeId ->
                        navController.navigate("route_cockpit/$routeId")
                    }
                )
            }

            composable(
                route = "route_scanner/{routeId}",
                arguments = listOf(navArgument("routeId") { type = NavType.StringType })
            ) { backStackEntry ->
                val routeId = backStackEntry.arguments?.getString("routeId") ?: ""
                val routeScannerViewModel: com.fernando.centraldomotorista.ui.screens.routes.master.RouteScannerViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.routes.master.RouteScannerScreen(
                    routeId = routeId,
                    viewModel = routeScannerViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToCockpit = { rId ->
                        navController.navigate("route_cockpit/$rId") {
                            popUpTo(Screen.Rota.route)
                        }
                    }
                )
            }

            composable(
                route = "route_cockpit/{routeId}",
                arguments = listOf(navArgument("routeId") { type = NavType.StringType })
            ) { backStackEntry ->
                val routeId = backStackEntry.arguments?.getString("routeId") ?: ""
                val routeCockpitViewModel: com.fernando.centraldomotorista.ui.screens.routes.master.RouteCockpitViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.routes.master.RouteCockpitScreen(
                    routeId = routeId,
                    viewModel = routeCockpitViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToScanner = { rId ->
                        navController.navigate("route_scanner/$rId")
                    },
                    onNavigateToNewRouteWithHandOff = { handoffs ->
                        if (handoffs.isEmpty()) {
                            navController.popBackStack()
                        } else {
                            MasterRouteHandoffQueue.setQueue(handoffs)
                            val firstItem = MasterRouteHandoffQueue.poll()!!
                            val encodedOrigin = java.net.URLEncoder.encode(firstItem.origin ?: "", "UTF-8")
                            val encodedNotes = java.net.URLEncoder.encode(firstItem.notes, "UTF-8")
                            navController.navigate(
                                "${Screen.LancarRota.route}?platformId=${firstItem.platformId ?: ""}&deliveredPackages=${firstItem.totalPackages}&origin=$encodedOrigin&masterRouteId=${firstItem.masterRouteId}&smallPackagesCount=${firstItem.smallPackagesCount}&largePackagesCount=${firstItem.largePackagesCount}&distanceKm=${firstItem.proratedKm}&startKm=${firstItem.startKm}&endKm=${firstItem.endKm}&routeDate=${firstItem.routeDate}&startTime=${firstItem.startTime}&endTime=${firstItem.endTime}&notes=$encodedNotes"
                            )
                        }
                    }
                )
            }

            composable(Screen.Relatorios.route) {
                val relatoriosViewModel: com.fernando.centraldomotorista.ui.screens.relatorios.RelatoriosViewModel = viewModel()
                com.fernando.centraldomotorista.ui.screens.relatorios.RelatoriosScreen(
                    viewModel = relatoriosViewModel,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onNavigateToHistoricoCategory = { category, periodFilter ->
                        val presetStr = periodFilter.preset.name
                        val startStr = periodFilter.customStart?.toString() ?: ""
                        val endStr = periodFilter.customEnd?.toString() ?: ""
                        navController.navigate("${Screen.Historico.route}?category=$category&preset=$presetStr&startDate=$startStr&endDate=$endStr")
                    },
                    onNavigateToEditMaintenance = { expenseId ->
                        navController.navigate("${Screen.LancarManutencao.route}?itemId=$expenseId")
                    }
                )
            }

            composable(
                route = "${Screen.Historico.route}?category={category}&preset={preset}&startDate={startDate}&endDate={endDate}",
                arguments = listOf(
                    navArgument("category") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("preset") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("startDate") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("endDate") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val category = backStackEntry.arguments?.getString("category")
                val presetStr = backStackEntry.arguments?.getString("preset")
                val startDateStr = backStackEntry.arguments?.getString("startDate")
                val endDateStr = backStackEntry.arguments?.getString("endDate")

                val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
                val snapshotProvider = remember(appContext) {
                    runCatching {
                        dagger.hilt.android.EntryPointAccessors.fromApplication(
                            appContext,
                            com.fernando.centraldomotorista.di.CostCenterEntryPoint::class.java
                        ).costCenterSnapshotProvider()
                    }.getOrNull()
                }
                val historicoViewModel: com.fernando.centraldomotorista.ui.screens.historico.HistoricoViewModel =
                    remember(snapshotProvider) {
                        com.fernando.centraldomotorista.ui.screens.historico.HistoricoViewModel(
                            costCenterSnapshotProvider = snapshotProvider
                        )
                    }

                LaunchedEffect(category, presetStr, startDateStr, endDateStr) {
                    if (!category.isNullOrBlank() || !presetStr.isNullOrBlank()) {
                        historicoViewModel.applyExternalFilter(
                            categoryKey = category,
                            presetStr = presetStr,
                            startDateStr = startDateStr,
                            endDateStr = endDateStr
                        )
                    }
                }

                com.fernando.centraldomotorista.ui.screens.historico.HistoricoScreen(
                    viewModel = historicoViewModel,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onNavigateToEdit = { editRoute ->
                        navController.navigate(editRoute)
                    },
                    onNavigateToCostCenter = { route ->
                        navController.navigate(route)
                    }
                )
            }

            composable(
                route = "${Screen.CentroCustos.route}?tab={tab}&aporteVaultId={aporteVaultId}&aporteAmount={aporteAmount}",
                arguments = listOf(
                    navArgument("tab") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("aporteVaultId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("aporteAmount") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val tab = backStackEntry.arguments?.getString("tab")
                val aporteVaultId = backStackEntry.arguments?.getString("aporteVaultId")
                val aporteAmount = backStackEntry.arguments?.getString("aporteAmount")
                val centroCustosViewModel: com.fernando.centraldomotorista.ui.screens.costcenter.AccountsVaultsViewModel =
                    androidx.hilt.navigation.compose.hiltViewModel()

                com.fernando.centraldomotorista.ui.screens.costcenter.CentroCustosScreen(
                    initialTab = tab,
                    aporteVaultId = aporteVaultId,
                    aporteAmount = aporteAmount,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToCardDetail = { cardId -> navController.navigate("card_detail/$cardId") },
                    onNavigateToManageCards = { navController.navigate(Screen.CreditCards.route) },
                    viewModel = centroCustosViewModel
                )
            }

            composable(
                route = "card_detail/{cardId}",
                arguments = listOf(navArgument("cardId") { type = NavType.StringType })
            ) {
                com.fernando.centraldomotorista.ui.screens.costcenter.cards.CardDetailScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToAccounts = { navController.navigate("centro_custos?tab=CONTAS") }
                )
            }

            composable(Screen.ReservaASeparar.route) {
                com.fernando.centraldomotorista.ui.screens.costcenter.reserve.ReserveToSeparateScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToFaturas = { navController.navigate(Screen.Faturas.route) },
                    onNavigateToAccounts = { navController.navigate("centro_custos?tab=CONTAS") },
                    onNavigateToFixedCosts = { navController.navigate("centro_custos?tab=FIXOS") }
                )
            }
        }
    }
}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceholderActionScreen(
    title: String,
    description: String,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Construction,
                        contentDescription = null,
                        tint = OrangeNeon,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Em breve!",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onBack,
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeNeon, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Voltar para o Início", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun GenericScreenPlaceholder(title: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
