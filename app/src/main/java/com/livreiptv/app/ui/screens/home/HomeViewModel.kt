package com.livreiptv.app.ui.screens.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.livreiptv.app.data.local.ChannelContentType
import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity
import com.livreiptv.app.data.local.HomeCounts
import com.livreiptv.app.data.remote.FetchResult
import com.livreiptv.app.data.remote.HealthCheckProgress
import com.livreiptv.app.data.repository.ChannelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HomeTab(val label: String) {
    LIVE("Ao Vivo"),
    MOVIES("Filmes"),
    SERIES("Séries"),
    FAVORITES("Favoritos")
}

data class HomeUiState(
    val selectedTab: HomeTab = HomeTab.LIVE,
    val searchQuery: String = "",
    val selectedGroupOriginal: String? = null,
    val showOffline: Boolean = false,
    val onlyOnline: Boolean = false,
    val deduplicate: Boolean = true,
    val visibleChannels: List<ChannelEntity> = emptyList(),
    val visibleGroups: List<GroupEntity> = emptyList(),
    val groupMap: Map<String, GroupEntity> = emptyMap(),
    val liveCount: Int = 0,
    val moviesCount: Int = 0,
    val seriesCount: Int = 0,
    val favoritesCount: Int = 0,
    val totalActiveCount: Int = 0,
    val totalAvailableCount: Int = 0,
    val offlineCount: Int = 0,
    val hiddenCount: Int = 0,
    val currentLimit: Int = HomeViewModel.PAGE_SIZE,
    val canLoadMore: Boolean = false
)

private data class QueryParams(
    val tab: HomeTab,
    val query: String,
    val groupOriginal: String?,
    val showOffline: Boolean,
    val onlyOnline: Boolean,
    val deduplicate: Boolean,
    val limit: Int
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HomeViewModel(
    private val repository: ChannelRepository
) : ViewModel() {

    companion object {
        const val PAGE_SIZE = 100
        const val AUTO_HEALTH_BATCH = 250
        const val AUTO_STALE_AFTER_MS = 10 * 60 * 1000L
        const val AUTO_POLL_INTERVAL_MS = 10_000L
    }

    private val _selectedTab = MutableStateFlow(HomeTab.LIVE)
    private val _searchQuery = MutableStateFlow("")
    val searchQueryInput: StateFlow<String> = _searchQuery.asStateFlow()
    private val _selectedGroup = MutableStateFlow<String?>(null)
    private val _showOffline = MutableStateFlow(false)
    private val _onlyOnline = MutableStateFlow(false)
    private val _deduplicate = MutableStateFlow(true)
    private val _limit = MutableStateFlow(PAGE_SIZE)
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _healthProgress = MutableStateFlow(HealthCheckProgress())
    val healthProgress: StateFlow<HealthCheckProgress> = _healthProgress.asStateFlow()
    private var healthCheckJob: Job? = null

    private val baseFilterParams = combine(
        _selectedTab,
        _searchQuery.debounce(180L),
        _selectedGroup,
        _limit
    ) { tab, query, group, limit ->
        Triple(tab, query.trim(), group to limit)
    }

    private val flagsParams = combine(
        _showOffline,
        _onlyOnline,
        _deduplicate
    ) { showOffline, onlyOnline, deduplicate ->
        Triple(showOffline, onlyOnline, deduplicate)
    }

    private val queryParams = combine(baseFilterParams, flagsParams) { base, flags ->
        QueryParams(
            tab = base.first,
            query = base.second,
            groupOriginal = base.third.first,
            showOffline = flags.first,
            onlyOnline = flags.second,
            deduplicate = flags.third,
            limit = base.third.second
        )
    }

    private val countsFlow = _showOffline.flatMapLatest { showOffline ->
        repository.observeCounts(showOffline)
    }

    private val channelsFlow = queryParams.flatMapLatest { params ->
        val (isFav, type) = tabToFilter(params.tab)
        repository.observeFilteredChannels(
            isFavorites = isFav,
            contentType = type,
            groupFilter = params.groupOriginal,
            searchQuery = params.query,
            showOffline = params.showOffline,
            onlyOnline = params.onlyOnline,
            deduplicate = params.deduplicate,
            limit = params.limit
        )
    }

    private val groupsFlow = combine(_selectedTab, _showOffline) { tab, showOffline ->
        tab to showOffline
    }.flatMapLatest { (tab, showOffline) ->
        val (isFav, type) = tabToFilter(tab)
        repository.observeGroupsForSection(
            isFavorites = isFav,
            contentType = type,
            showOffline = showOffline
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        queryParams,
        countsFlow,
        channelsFlow,
        groupsFlow,
        repository.hiddenGroupsFlow
    ) { params, counts: HomeCounts, channels, groups, hiddenGroups ->
        val totalAvailable = counts.liveCount + counts.moviesCount + counts.seriesCount
        HomeUiState(
            selectedTab = params.tab,
            searchQuery = params.query,
            selectedGroupOriginal = params.groupOriginal,
            showOffline = params.showOffline,
            onlyOnline = params.onlyOnline,
            deduplicate = params.deduplicate,
            visibleChannels = channels,
            visibleGroups = groups,
            groupMap = groups.associateBy { it.originalName },
            liveCount = counts.liveCount,
            moviesCount = counts.moviesCount,
            seriesCount = counts.seriesCount,
            favoritesCount = counts.favoritesCount,
            totalActiveCount = counts.totalNotHidden,
            totalAvailableCount = totalAvailable,
            offlineCount = counts.offlineCount,
            hiddenCount = counts.hiddenChannelsCount + hiddenGroups.size,
            currentLimit = params.limit,
            canLoadMore = channels.size >= params.limit
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        // Verificacao automatica em background: recheca canais nunca verificados
        // e canais com verificacao antiga, inclusive os marcados offline (podem voltar).
        viewModelScope.launch {
            while (isActive) {
                if (!_healthProgress.value.isRunning && healthCheckJob?.isActive != true) {
                    launchAutoHealthCheck()
                }
                delay(AUTO_POLL_INTERVAL_MS)
            }
        }
    }

    private fun launchAutoHealthCheck() {
        healthCheckJob = viewModelScope.launch {
            try {
                val staleBefore = System.currentTimeMillis() - AUTO_STALE_AFTER_MS
                val first = repository.getChannelsDueForHealthCheck(staleBefore, 1)
                if (first.isEmpty()) return@launch
                val totalDue = repository.countChannelsDueForHealthCheck(staleBefore).coerceAtLeast(1)
                var baseChecked = 0
                var baseOnline = 0
                var baseOffline = 0

                while (isActive) {
                    val batch = repository.getChannelsDueForHealthCheck(staleBefore, AUTO_HEALTH_BATCH)
                    if (batch.isEmpty()) break
                    var lastChecked = 0
                    var lastOnline = 0
                    var lastOffline = 0
                    repository.runHealthCheck(batch) { p ->
                        lastChecked = p.checked
                        lastOnline = p.online
                        lastOffline = p.offline
                        _healthProgress.value = HealthCheckProgress(
                            checked = baseChecked + p.checked,
                            total = maxOf(totalDue, baseChecked + p.total),
                            online = baseOnline + p.online,
                            offline = baseOffline + p.offline,
                            isRunning = true
                        )
                    }
                    baseChecked += lastChecked
                    baseOnline += lastOnline
                    baseOffline += lastOffline
                    _healthProgress.value = HealthCheckProgress(
                        checked = baseChecked,
                        total = maxOf(totalDue, baseChecked),
                        online = baseOnline,
                        offline = baseOffline,
                        isRunning = true
                    )
                }
                _healthProgress.value = HealthCheckProgress(
                    checked = baseChecked,
                    total = maxOf(totalDue, baseChecked),
                    online = baseOnline,
                    offline = baseOffline,
                    isRunning = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _healthProgress.update { it.copy(isRunning = false) }
            }
        }
    }

    suspend fun getPlaybackCandidates(channelId: Long): List<ChannelEntity> =
        repository.getPlaybackCandidates(channelId)

    private fun tabToFilter(tab: HomeTab): Pair<Boolean, Int> = when (tab) {
        HomeTab.LIVE -> false to ChannelContentType.LIVE
        HomeTab.MOVIES -> false to ChannelContentType.MOVIE
        HomeTab.SERIES -> false to ChannelContentType.SERIES
        HomeTab.FAVORITES -> true to ChannelContentType.LIVE
    }

    fun selectTab(tab: HomeTab) {
        _selectedTab.value = tab
        _selectedGroup.value = null
        _limit.value = PAGE_SIZE
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        _limit.value = PAGE_SIZE
    }

    fun selectGroup(groupOriginal: String?) {
        _selectedGroup.value = groupOriginal
        _limit.value = PAGE_SIZE
    }

    fun loadMore() {
        if (uiState.value.canLoadMore) {
            _limit.update { it + PAGE_SIZE }
        }
    }

    fun toggleShowOffline() {
        _showOffline.update { next ->
            if (next) _onlyOnline.value = false
            !next
        }
    }

    fun toggleOnlyOnline() {
        _onlyOnline.update { next ->
            val enabled = !next
            if (enabled) _showOffline.value = false
            enabled
        }
        _limit.value = PAGE_SIZE
    }

    fun toggleDeduplicate() {
        _deduplicate.update { !it }
        _limit.value = PAGE_SIZE
    }

    fun startBatchHealthCheck(limit: Int = 500) {
        if (_healthProgress.value.isRunning || healthCheckJob?.isActive == true) return
        viewModelScope.launch {
            val staleBefore = System.currentTimeMillis() - AUTO_STALE_AFTER_MS
            val targets = repository.getChannelsDueForHealthCheck(staleBefore, limit)
            if (targets.isEmpty()) {
                _message.value = "Todos os canais já foram verificados recentemente."
                return@launch
            }
            runHealthCheckInternal(targets, notifyOnComplete = true)
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun startHealthCheck() {
        if (_healthProgress.value.isRunning) return
        val targets = uiState.value.visibleChannels
        if (targets.isEmpty()) {
            _message.value = "Nenhum canal visível para verificar."
            return
        }
        runHealthCheckInternal(targets, notifyOnComplete = true)
    }

    private fun runHealthCheckInternal(
        targets: List<ChannelEntity>,
        notifyOnComplete: Boolean
    ) {
        if (targets.isEmpty()) return
        healthCheckJob?.cancel()
        healthCheckJob = viewModelScope.launch {
            repository.runHealthCheck(targets) { progress ->
                _healthProgress.value = progress
            }
            val done = _healthProgress.value
            _healthProgress.value = done.copy(isRunning = false)
            if (notifyOnComplete) {
                _message.value = "Verificação concluída: ${done.online} online, ${done.offline} offline ocultos."
            }
        }
    }

    fun cancelHealthCheck() {
        healthCheckJob?.cancel()
        healthCheckJob = null
        _healthProgress.update { it.copy(isRunning = false) }
        _message.value = "Verificação de links cancelada."
    }

    fun toggleFavorite(channel: ChannelEntity) {
        viewModelScope.launch {
            repository.setFavorite(channel.id, !channel.isFavorite)
        }
    }

    fun hideChannel(channel: ChannelEntity) {
        viewModelScope.launch {
            repository.setChannelHidden(channel.id, true)
            _message.update { "\"${channel.displayName}\" ocultado." }
        }
    }

    fun renameChannel(channel: ChannelEntity, newName: String?) {
        viewModelScope.launch {
            repository.renameChannel(channel.id, newName)
            _message.update { "Nome do canal atualizado." }
        }
    }

    fun hideGroup(group: GroupEntity) {
        viewModelScope.launch {
            repository.setGroupHidden(group.originalName, true)
            if (_selectedGroup.value == group.originalName) {
                _selectedGroup.value = null
            }
            _message.update { "Grupo \"${group.displayName}\" ocultado." }
        }
    }

    fun renameGroup(group: GroupEntity, newName: String?) {
        viewModelScope.launch {
            repository.renameGroup(group.originalName, newName)
            _message.update { "Grupo renomeado." }
        }
    }

    fun exportToUri(uri: Uri, favoritesOnly: Boolean) {
        viewModelScope.launch {
            val groups = repository.groupsFlow.first()
            when (val res = repository.exportToUri(uri, favoritesOnly, groups)) {
                is FetchResult.Success -> {
                    _message.value = "Exportado com sucesso: ${res.data} canais salvos em .m3u."
                }
                is FetchResult.Error -> {
                    _message.value = res.message
                }
            }
        }
    }

    class Factory(private val repository: ChannelRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(repository) as T
        }
    }
}
