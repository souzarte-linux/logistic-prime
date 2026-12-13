package com.fernando.centraldomotorista.ui.screens.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fernando.centraldomotorista.data.model.AppNotification
import com.fernando.centraldomotorista.data.model.PartMaintenance
import com.fernando.centraldomotorista.data.model.Profile
import com.fernando.centraldomotorista.data.model.Route
import com.fernando.centraldomotorista.data.remote.supabase
import com.fernando.centraldomotorista.data.repository.HomeRepository
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal

import com.fernando.centraldomotorista.data.repository.PartMaintenanceAlertItem
import com.fernando.centraldomotorista.data.repository.ReceivableItem
import com.fernando.centraldomotorista.LogisticPrimeApplication
import com.fernando.centraldomotorista.data.repository.TipoAlertaManutencao
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshot
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshotProvider
import com.fernando.centraldomotorista.di.CostCenterEntryPoint
import com.fernando.centraldomotorista.util.CostCenterCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionCalculator
import com.fernando.centraldomotorista.util.ReserveSuggestionResult
import com.fernando.centraldomotorista.util.WearDayResult
import dagger.hilt.android.EntryPointAccessors
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

data class HomeUiState(
    val profile: Profile? = null,
    val lucroHoje: BigDecimal = BigDecimal.ZERO,
    val ganhosHoje: BigDecimal = BigDecimal.ZERO,
    val despesasHoje: BigDecimal = BigDecimal.ZERO,
    val metaDiaria: BigDecimal = BigDecimal("200"),
    val faltamParaMeta: BigDecimal = BigDecimal("200"),
    val sessaoAtiva: Boolean = false,
    val alertasManutencao: List<PartMaintenanceAlertItem> = emptyList(),
    val alertaManutencao: PartMaintenance? = null,
    val tipoAlertaManutencao: TipoAlertaManutencao = TipoAlertaManutencao.NENHUM,
    val kmManutencao: BigDecimal = BigDecimal.ZERO,
    val contasAReceber: BigDecimal = BigDecimal.ZERO,
    val itensAReceber: List<ReceivableItem> = emptyList(),
    val rotasRecentes: List<Route> = emptyList(),
    val plataformasMap: Map<String, String> = emptyMap(),
    val notificacoesNaoLidas: Int = 0,
    val notificacoes: List<AppNotification> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val actionMessage: String? = null,
    val todayReserve: BigDecimal? = null
)

class HomeViewModel(
    private val homeRepository: HomeRepository = HomeRepository(),
    private val costCenterSnapshotProviderParam: CostCenterSnapshotProvider? = null
) : ViewModel() {

    private val snapshotProvider: CostCenterSnapshotProvider? by lazy {
        costCenterSnapshotProviderParam ?: LogisticPrimeApplication.appContext?.let { ctx ->
            runCatching { EntryPointAccessors.fromApplication(ctx, CostCenterEntryPoint::class.java) }
                .getOrNull()?.costCenterSnapshotProvider()
        }
    }

    private val _uiState = MutableStateFlow(HomeUiState(loading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val scrollToTopEvents = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun triggerScrollToTop() {
        scrollToTopEvents.tryEmit(Unit)
    }

    init {
        loadData()
        viewModelScope.launch {
            com.fernando.centraldomotorista.util.AppDataSync.dataChangedEvents.collect {
                loadData()
            }
        }
    }

    fun refresh() {
        loadData()
    }

    fun clearActionMessage() {
        _uiState.value = _uiState.value.copy(actionMessage = null)
    }

    fun updateDailyGoal(newGoal: BigDecimal) {
        val user = supabase.auth.currentUserOrNull() ?: return
        val currentLucro = _uiState.value.lucroHoje
        val newFaltam = maxOf(BigDecimal.ZERO, newGoal.subtract(currentLucro))

        _uiState.value = _uiState.value.copy(
            metaDiaria = newGoal,
            faltamParaMeta = newFaltam,
            actionMessage = "Meta diária atualizada com sucesso!"
        )

        viewModelScope.launch(Dispatchers.IO) {
            val success = homeRepository.updateDailyGoal(user.id, newGoal)
            if (!success) {
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        actionMessage = "Erro ao salvar meta no servidor. Verifique a conexão."
                    )
                }
            }
        }
    }

    private fun loadData() {
        val user = supabase.auth.currentUserOrNull()
        if (user == null) {
            _uiState.value = _uiState.value.copy(
                loading = false,
                error = "Usuário não autenticado."
            )
            return
        }

        val fullName = user.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull
            ?: user.userMetadata?.get("name")?.jsonPrimitive?.contentOrNull
            ?: user.email
        val avatarUrl = user.userMetadata?.get("avatar_url")?.jsonPrimitive?.contentOrNull
            ?: user.userMetadata?.get("picture")?.jsonPrimitive?.contentOrNull

        _uiState.value = _uiState.value.copy(loading = true, error = null)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                Log.d("HomeViewModel", "Carregando dados da tela Início para Supabase UID: ${user.id}")
                val data = homeRepository.loadHomeData(
                    userId = user.id,
                    email = user.email,
                    fullName = fullName,
                    avatarUrl = avatarUrl
                )
                val todayReserve = runCatching {
                    val snapshot = snapshotProvider?.loadSnapshot(user.id) ?: return@runCatching null
                    computeTodayReserve(snapshot)
                }.getOrNull()

                withContext(Dispatchers.Main) {
                    _uiState.value = HomeUiState(
                        profile = data.profile,
                        lucroHoje = data.lucroHoje,
                        ganhosHoje = data.ganhosHoje,
                        despesasHoje = data.despesasHoje,
                        metaDiaria = data.metaDiaria,
                        faltamParaMeta = data.faltamParaMeta,
                        sessaoAtiva = data.sessaoAtiva,
                        alertasManutencao = data.alertasManutencao,
                        alertaManutencao = data.alertaManutencao,
                        tipoAlertaManutencao = data.tipoAlertaManutencao,
                        kmManutencao = data.kmManutencao,
                        contasAReceber = data.contasAReceber,
                        itensAReceber = data.itensAReceber,
                        rotasRecentes = data.rotasRecentes,
                        plataformasMap = data.plataformasMap,
                        notificacoesNaoLidas = data.notificacoesNaoLidas,
                        notificacoes = data.notificacoes,
                        loading = false,
                        error = null,
                        todayReserve = todayReserve
                    )
                }
            } catch (e: Exception) {
                Log.e("HomeViewModel", "Erro ao carregar dados: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        error = "Erro ao carregar dados: ${e.localizedMessage ?: e.message}"
                    )
                }
            }
        }
    }

    fun markNotificationAsRead(notificationId: String) {
        viewModelScope.launch {
            val currentList = _uiState.value.notificacoes
            val updatedList = currentList.filter { it.id != notificationId }
            _uiState.value = _uiState.value.copy(
                notificacoes = updatedList,
                notificacoesNaoLidas = updatedList.size,
                actionMessage = "Notificação marcada como lida!"
            )
            val success = homeRepository.markNotificationAsRead(notificationId)
            if (!success) {
                refresh()
            }
        }
    }

    companion object {
        fun computeTodayReserve(
            snapshot: CostCenterSnapshot,
            today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
            zone: ZoneId = ZoneId.systemDefault()
        ): BigDecimal? {
            if (!snapshot.hasConfiguredCosts) return null
            val wear = if (snapshot.settings?.wearProvisionEnabled != false) {
                CostCenterCalculator.wearProvisionForDay(
                    date = today,
                    parts = snapshot.parts,
                    expensesById = snapshot.expensesById,
                    routes = snapshot.routes,
                    dailyTotals = snapshot.dailyTotals,
                    zone = zone
                )
            } else {
                WearDayResult(CostCenterCalculator.ZERO_6, false, emptyList())
            }
            val result = ReserveSuggestionCalculator.suggestForDay(
                date = today,
                fixedCosts = snapshot.fixedCosts,
                versionsByCost = snapshot.versionsByCost,
                settings = snapshot.settings,
                wearResult = wear
            )
            return when (result) {
                is ReserveSuggestionResult.Computed -> {
                    val rounded = result.total.setScale(2, RoundingMode.HALF_UP)
                    if (rounded > BigDecimal.ZERO) rounded else null
                }
                is ReserveSuggestionResult.Pending -> null
            }
        }
    }
}
