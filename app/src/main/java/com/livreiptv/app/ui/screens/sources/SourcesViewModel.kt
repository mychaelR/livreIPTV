package com.livreiptv.app.ui.screens.sources

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.livreiptv.app.data.local.PlaylistSourceEntity
import com.livreiptv.app.data.remote.FetchResult
import com.livreiptv.app.data.remote.GitHubFetcher
import com.livreiptv.app.data.remote.GitHubFileItem
import com.livreiptv.app.data.remote.SourceType
import com.livreiptv.app.data.repository.ChannelRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SourcesUiState(
    val urlInput: String = GitHubFetcher.DEFAULT_REPO_URL,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val discoveredFiles: List<GitHubFileItem> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val importingFile: String? = null,
    val navigateToHomeEvent: Boolean = false
)

class SourcesViewModel(
    private val repository: ChannelRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SourcesUiState())
    val uiState: StateFlow<SourcesUiState> = _uiState.asStateFlow()

    val savedSources: StateFlow<List<PlaylistSourceEntity>> = repository.sourcesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onUrlChanged(newUrl: String) {
        _uiState.update { it.copy(urlInput = newUrl, errorMessage = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun consumeNavigateHome() {
        _uiState.update { it.copy(navigateToHomeEvent = false) }
    }

    fun fetchFromInput() {
        val url = _uiState.value.urlInput.trim()
        if (url.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Informe uma URL do GitHub ou link direto .m3u/.m3u8/.md.") }
            return
        }

        when {
            GitHubFetcher.resolveGitHubRef(url) != null -> listGitHubFiles(url)
            GitHubFetcher.isMarkdownUrl(url) -> importMarkdownFromUrl(url)
            else -> importDirectUrl(url)
        }
    }

    private fun importMarkdownFromUrl(url: String) {
        viewModelScope.launch {
            val displayName = GitHubFetcher.fileNameFromUrl(url).ifBlank { "arquivo.md" }
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    statusMessage = "Lendo $displayName e importando listas .m3u...",
                    discoveredFiles = emptyList(),
                    selectedPaths = emptySet()
                )
            }
            when (val result = repository.importMarkdownRemote(url, displayName)) {
                is FetchResult.Success -> {
                    val r = result.data
                    val s = r.summary
                    val warning = if (r.failures.isNotEmpty()) {
                        "\n${r.failures.size} lista(s) falharam: ${r.failures.take(2).joinToString(" | ")}"
                    } else ""
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "${r.playlistsImported}/${r.playlistsFound} listas importadas de ${s.sourceName}: " +
                                "${s.totalParsed} canais (${s.inserted} novos, ${s.updated} atualizados).$warning",
                            errorMessage = null,
                            navigateToHomeEvent = s.totalParsed > 0
                        )
                    }
                }
                is FetchResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = null, errorMessage = result.message)
                    }
                }
            }
        }
    }

    private fun listGitHubFiles(repoUrl: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    statusMessage = "Consultando arquivos no GitHub...",
                    discoveredFiles = emptyList(),
                    selectedPaths = emptySet()
                )
            }
            when (val result = repository.listGitHubFiles(repoUrl)) {
                is FetchResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "${result.data.size} arquivo(s) encontrado(s). Selecione quais importar.",
                            discoveredFiles = result.data,
                            selectedPaths = result.data.map { file -> file.path }.toSet()
                        )
                    }
                }
                is FetchResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = null,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun toggleFileSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedPaths) {
                state.selectedPaths - path
            } else {
                state.selectedPaths + path
            }
            state.copy(selectedPaths = next)
        }
    }

    fun selectAllFiles(selectAll: Boolean) {
        _uiState.update { state ->
            state.copy(
                selectedPaths = if (selectAll) state.discoveredFiles.map { it.path }.toSet() else emptySet()
            )
        }
    }

    fun importSelectedGitHubFiles() {
        val state = _uiState.value
        val filesToImport = state.discoveredFiles.filter { it.path in state.selectedPaths }
        if (filesToImport.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Selecione ao menos um arquivo para importar.") }
            return
        }
        importGitHubItems(filesToImport)
    }

    fun importSingleGitHubFile(item: GitHubFileItem) {
        importGitHubItems(listOf(item))
    }

    private fun importGitHubItems(items: List<GitHubFileItem>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            var totalInserted = 0
            var totalUpdated = 0
            var totalParsed = 0
            val errors = mutableListOf<String>()
            val warnings = mutableListOf<String>()

            for (item in items) {
                _uiState.update {
                    it.copy(
                        importingFile = item.name,
                        statusMessage = "Baixando e processando ${item.name}..."
                    )
                }
                if (GitHubFetcher.isMarkdownFile(item.name)) {
                    when (val result = repository.importMarkdownRemote(item.downloadUrl, item.name)) {
                        is FetchResult.Success -> {
                            val r = result.data
                            totalInserted += r.summary.inserted
                            totalUpdated += r.summary.updated
                            totalParsed += r.summary.totalParsed
                            if (r.failures.isNotEmpty()) {
                                warnings.add("${item.name}: ${r.failures.size} lista(s) falharam")
                            }
                        }
                        is FetchResult.Error -> {
                            errors.add("${item.name}: ${result.message}")
                        }
                    }
                } else {
                    when (val result = repository.importRemotePlaylist(
                        name = item.name,
                        url = item.downloadUrl,
                        type = SourceType.GITHUB_REPO
                    )) {
                        is FetchResult.Success -> {
                            totalInserted += result.data.inserted
                            totalUpdated += result.data.updated
                            totalParsed += result.data.totalParsed
                        }
                        is FetchResult.Error -> {
                            errors.add("${item.name}: ${result.message}")
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    importingFile = null,
                    statusMessage = if (totalParsed > 0) {
                        "Importado: $totalParsed canais ($totalInserted novos, $totalUpdated atualizados)." +
                            if (warnings.isNotEmpty()) " Obs.: ${warnings.joinToString("; ")}" else ""
                    } else null,
                    errorMessage = errors.takeIf { list -> list.isNotEmpty() }?.joinToString("\n"),
                    navigateToHomeEvent = totalParsed > 0 && errors.isEmpty()
                )
            }
        }
    }

    private fun importDirectUrl(url: String) {
        viewModelScope.launch {
            val fileName = url.substringBefore("?").substringAfterLast("/").ifBlank { "Lista remota" }
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    statusMessage = "Baixando $fileName..."
                )
            }
            when (val result = repository.importRemotePlaylist(fileName, url, SourceType.DIRECT_URL)) {
                is FetchResult.Success -> {
                    val s = result.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "${s.sourceName}: ${s.totalParsed} canais (${s.inserted} novos, ${s.updated} atualizados).",
                            navigateToHomeEvent = true
                        )
                    }
                }
                is FetchResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = null,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun importLocalFile(uri: Uri, displayName: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoading = true, errorMessage = null, statusMessage = "Lendo $displayName...")
            }
            if (GitHubFetcher.isMarkdownFile(displayName)) {
                when (val result = repository.importMarkdownLocal(uri, displayName)) {
                    is FetchResult.Success -> {
                        val r = result.data
                        val s = r.summary
                        val warning = if (r.failures.isNotEmpty()) {
                            "\n${r.failures.size} lista(s) falharam: ${r.failures.take(2).joinToString(" | ")}"
                        } else ""
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                statusMessage = "${r.playlistsImported}/${r.playlistsFound} listas importadas de ${s.sourceName}: " +
                                    "${s.totalParsed} canais (${s.inserted} novos, ${s.updated} atualizados).$warning",
                                navigateToHomeEvent = s.totalParsed > 0
                            )
                        }
                    }
                    is FetchResult.Error -> {
                        _uiState.update {
                            it.copy(isLoading = false, statusMessage = null, errorMessage = result.message)
                        }
                    }
                }
                return@launch
            }
            when (val result = repository.importLocalUri(uri, displayName)) {
                is FetchResult.Success -> {
                    val s = result.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "${s.sourceName}: ${s.totalParsed} canais (${s.inserted} novos, ${s.updated} atualizados).",
                            navigateToHomeEvent = true
                        )
                    }
                }
                is FetchResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = null, errorMessage = result.message)
                    }
                }
            }
        }
    }

    fun syncSource(source: PlaylistSourceEntity) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoading = true, errorMessage = null, statusMessage = "Sincronizando ${source.name}...")
            }
            when (val result = repository.syncSource(source)) {
                is FetchResult.Success -> {
                    val s = result.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Sincronizado ${s.sourceName}: ${s.inserted} novos, ${s.updated} atualizados (favoritos/edições preservados)."
                        )
                    }
                }
                is FetchResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = null, errorMessage = result.message)
                    }
                }
            }
        }
    }

    fun removeSource(source: PlaylistSourceEntity) {
        viewModelScope.launch {
            repository.removeSource(source.id)
            _uiState.update { it.copy(statusMessage = "Fonte \"${source.name}\" removida.") }
        }
    }

    class Factory(private val repository: ChannelRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SourcesViewModel(repository) as T
        }
    }
}
