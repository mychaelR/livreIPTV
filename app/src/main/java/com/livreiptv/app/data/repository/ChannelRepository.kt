package com.livreiptv.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.livreiptv.app.data.local.AppDatabase
import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity
import com.livreiptv.app.data.local.HealthCheckEntity
import com.livreiptv.app.data.local.HomeCounts
import com.livreiptv.app.data.local.PlaylistSourceEntity
import com.livreiptv.app.data.parser.ChannelQuality
import com.livreiptv.app.data.parser.ContentClassifier
import com.livreiptv.app.data.parser.GroupNameFormatter
import com.livreiptv.app.data.parser.M3uExporter
import com.livreiptv.app.data.parser.M3uParser
import com.livreiptv.app.data.parser.MarkdownPlaylistParser
import com.livreiptv.app.data.parser.ParsedChannel
import com.livreiptv.app.data.remote.FetchResult
import com.livreiptv.app.data.remote.GitHubFetcher
import com.livreiptv.app.data.remote.GitHubFileItem
import com.livreiptv.app.data.remote.HealthCheckProgress
import com.livreiptv.app.data.remote.SourceType
import com.livreiptv.app.data.remote.StreamHealthChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

data class SyncSummary(
    val sourceName: String,
    val totalParsed: Int,
    val inserted: Int,
    val updated: Int
)

data class MarkdownImportResult(
    val summary: SyncSummary,
    val playlistsFound: Int,
    val playlistsImported: Int,
    val failures: List<String>
)

class ChannelRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val gitHubFetcher: GitHubFetcher,
    private val healthChecker: StreamHealthChecker
) {
    private val channelDao = database.channelDao()
    private val groupDao = database.groupDao()
    private val sourceDao = database.sourceDao()

    val sourcesFlow: Flow<List<PlaylistSourceEntity>> = sourceDao.observeAll()
    val hiddenChannelsFlow: Flow<List<ChannelEntity>> = channelDao.observeHidden()
    val groupsFlow: Flow<List<GroupEntity>> = groupDao.observeAll()
    val hiddenGroupsFlow: Flow<List<GroupEntity>> = groupDao.observeHidden()

    fun observeCounts(showOffline: Boolean): Flow<HomeCounts> =
        channelDao.observeCounts(showOffline)

    fun observeFilteredChannels(
        isFavorites: Boolean,
        contentType: Int,
        groupFilter: String?,
        searchQuery: String,
        showOffline: Boolean,
        onlyOnline: Boolean,
        deduplicate: Boolean,
        limit: Int
    ): Flow<List<ChannelEntity>> = channelDao.observeFiltered(
        isFavorites = isFavorites,
        contentType = contentType,
        groupFilter = groupFilter,
        searchQuery = searchQuery,
        showOffline = showOffline,
        onlyOnline = onlyOnline,
        deduplicate = deduplicate,
        limit = limit
    )

    suspend fun getUncheckedChannelsForSection(
        isFavorites: Boolean,
        contentType: Int,
        groupFilter: String?,
        limit: Int
    ): List<ChannelEntity> = withContext(Dispatchers.IO) {
        channelDao.getUncheckedForSection(isFavorites, contentType, groupFilter, limit)
    }

    fun observeGroupsForSection(
        isFavorites: Boolean,
        contentType: Int,
        showOffline: Boolean
    ): Flow<List<GroupEntity>> = channelDao.observeGroupsForSection(
        isFavorites = isFavorites,
        contentType = contentType,
        showOffline = showOffline
    )

    suspend fun getChannelCount(): Int = withContext(Dispatchers.IO) {
        channelDao.countAll()
    }

    suspend fun getTopChannelsForHealthCheck(limit: Int): List<ChannelEntity> =
        withContext(Dispatchers.IO) {
            channelDao.getTopForHealthCheck(limit)
        }

    suspend fun getChannelsDueForHealthCheck(staleBefore: Long, limit: Int): List<ChannelEntity> =
        withContext(Dispatchers.IO) {
            channelDao.getDueForHealthCheck(staleBefore, limit)
        }

    suspend fun countChannelsDueForHealthCheck(staleBefore: Long): Int =
        withContext(Dispatchers.IO) {
            channelDao.countDueForHealthCheck(staleBefore)
        }

    /**
     * Retorna todas as fontes possiveis do mesmo canal logico (outras listas/URLs),
     * ordenadas pela melhor experiencia real de reproducao:
     *  - online antes de nao verificado/offline;
     *  - maior playbackScore (sucessos, falhas e travamentos reais);
     *  - menos travamentos/falhas, menor tempo de inicio, melhor qualidade e menor id.
     * Assim o app escolhe a lista que realmente toca melhor, nao apenas a de maior qualidade.
     */
    suspend fun getPlaybackCandidates(channelId: Long): List<ChannelEntity> =
        withContext(Dispatchers.IO) {
            val primary = channelDao.getById(channelId) ?: return@withContext emptyList()
            val alternatives = if (primary.normalizedBaseName.isNotBlank()) {
                channelDao.getAlternatives(
                    contentType = primary.contentType,
                    baseName = primary.normalizedBaseName,
                    excludeId = primary.id
                )
            } else {
                emptyList()
            }
            (listOf(primary) + alternatives)
                .distinctBy { it.streamUrl }
                .sortedWith(playbackCandidateComparator)
        }

    suspend fun setFavorite(channelId: Long, favorite: Boolean) = withContext(Dispatchers.IO) {
        channelDao.setFavorite(channelId, favorite)
    }

    suspend fun setChannelHidden(channelId: Long, hidden: Boolean) = withContext(Dispatchers.IO) {
        channelDao.setHidden(channelId, hidden)
    }

    suspend fun renameChannel(channelId: Long, newName: String?) = withContext(Dispatchers.IO) {
        val cleaned = newName?.trim()?.takeIf { it.isNotEmpty() }
        channelDao.rename(channelId, cleaned)
    }

    suspend fun setGroupHidden(originalName: String, hidden: Boolean) = withContext(Dispatchers.IO) {
        groupDao.setHidden(originalName, hidden)
    }

    suspend fun renameGroup(originalName: String, newName: String?) = withContext(Dispatchers.IO) {
        val cleaned = newName?.trim()?.takeIf { it.isNotEmpty() }
        groupDao.rename(originalName, cleaned)
    }

    suspend fun exportToUri(
        uri: Uri,
        favoritesOnly: Boolean,
        groups: List<GroupEntity>
    ): FetchResult<Int> = withContext(Dispatchers.IO) {
        try {
            val groupMap = groups.associateBy { it.originalName }
            var totalExported = 0
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(StandardCharsets.UTF_8)?.use { writer ->
                writer.write("#EXTM3U\n")
                var offset = 0
                val pageSize = 1000
                while (true) {
                    val batch = channelDao.getExportBatch(favoritesOnly, pageSize, offset)
                    if (batch.isEmpty()) break
                    val chunk = M3uExporter.buildM3u(batch, groupMap).removePrefix("#EXTM3U\n").removePrefix("#EXTM3U\r\n")
                    writer.write(chunk)
                    totalExported += batch.size
                    offset += batch.size
                    if (batch.size < pageSize) break
                }
                writer.flush()
            } ?: return@withContext FetchResult.Error("Não foi possível gravar no arquivo selecionado.")
            FetchResult.Success(totalExported)
        } catch (e: Exception) {
            FetchResult.Error("Erro ao exportar lista: ${e.message ?: "desconhecido"}")
        }
    }

    suspend fun markChannelOffline(channelId: Long) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        channelDao.updateHealth(
            id = channelId,
            status = com.livreiptv.app.data.local.HealthStatus.OFFLINE,
            checkedAt = now
        )
        touchHealthCheck(channelId, now)
    }

    suspend fun markChannelOnline(channelId: Long) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        channelDao.updateHealth(
            id = channelId,
            status = com.livreiptv.app.data.local.HealthStatus.ONLINE,
            checkedAt = now
        )
        touchHealthCheck(channelId, now)
    }

    suspend fun markChannelHealth(channelId: Long, online: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        channelDao.updateHealth(
            id = channelId,
            status = if (online) com.livreiptv.app.data.local.HealthStatus.ONLINE
            else com.livreiptv.app.data.local.HealthStatus.OFFLINE,
            checkedAt = now
        )
        touchHealthCheck(channelId, now)
    }

    suspend fun recordPlaybackSuccess(channelId: Long, startupMs: Int) =
        withContext(Dispatchers.IO) {
            if (channelId <= 0L) return@withContext
            val now = System.currentTimeMillis()
            channelDao.recordPlaybackSuccess(
                id = channelId,
                startupMs = startupMs.coerceAtLeast(0),
                checkedAt = now
            )
            touchHealthCheck(channelId, now)
        }

    suspend fun recordPlaybackFailure(channelId: Long, markOffline: Boolean) =
        withContext(Dispatchers.IO) {
            if (channelId <= 0L) return@withContext
            val now = System.currentTimeMillis()
            channelDao.recordPlaybackFailure(
                id = channelId,
                markOffline = markOffline,
                checkedAt = now
            )
            touchHealthCheck(channelId, now)
        }

    suspend fun recordPlaybackStall(channelId: Long) =
        withContext(Dispatchers.IO) {
            if (channelId <= 0L) return@withContext
            channelDao.recordPlaybackStall(channelId)
        }

    private suspend fun touchHealthCheck(channelId: Long, checkedAt: Long) {
        channelDao.upsertHealthChecks(listOf(HealthCheckEntity(channelId = channelId, lastCheckedAt = checkedAt)))
    }

    suspend fun runHealthCheck(
        channels: List<ChannelEntity>,
        maxConcurrency: Int = 8,
        onProgress: ((HealthCheckProgress) -> Unit)? = null
    ) {
        val mutex = Mutex()
        val previousStatus = HashMap<Long, Int>(channels.size * 2)
        channels.forEach { previousStatus[it.id] = it.healthStatus }
        // Só grava em channels quando o status muda (online/offline/desconhecido).
        // O horário da checagem vai para health_checks, que não invalida as consultas da UI.
        val pendingTurnedOnline = mutableListOf<Long>()
        val pendingTurnedOffline = mutableListOf<Long>()
        val pendingChecked = mutableListOf<Long>()
        var lastFlushTime = System.currentTimeMillis()

        suspend fun flush(force: Boolean) {
            val onlineBatch: List<Long>
            val offlineBatch: List<Long>
            val checkedBatch: List<Long>
            val now = System.currentTimeMillis()
            mutex.withLock {
                val shouldFlush = force ||
                    pendingChecked.size >= HEALTH_FLUSH_SIZE ||
                    (now - lastFlushTime) >= HEALTH_FLUSH_INTERVAL_MS
                if (!shouldFlush) return
                onlineBatch = pendingTurnedOnline.toList()
                offlineBatch = pendingTurnedOffline.toList()
                checkedBatch = pendingChecked.toList()
                pendingTurnedOnline.clear()
                pendingTurnedOffline.clear()
                pendingChecked.clear()
                lastFlushTime = now
            }
            if (onlineBatch.isNotEmpty()) {
                channelDao.updateHealthBatch(onlineBatch, com.livreiptv.app.data.local.HealthStatus.ONLINE, now)
            }
            if (offlineBatch.isNotEmpty()) {
                channelDao.updateHealthBatch(offlineBatch, com.livreiptv.app.data.local.HealthStatus.OFFLINE, now)
            }
            if (checkedBatch.isNotEmpty()) {
                for (chunk in checkedBatch.chunked(200)) {
                    channelDao.upsertHealthChecks(
                        chunk.map { HealthCheckEntity(channelId = it, lastCheckedAt = now) }
                    )
                }
            }
        }

        try {
            healthChecker.checkChannels(
                channels = channels,
                maxConcurrency = maxConcurrency,
                onChannelResult = { id, status, _ ->
                    val previous = previousStatus[id] ?: com.livreiptv.app.data.local.HealthStatus.UNKNOWN
                    mutex.withLock {
                        pendingChecked.add(id)
                        if (status != previous) {
                            if (status == com.livreiptv.app.data.local.HealthStatus.ONLINE) {
                                pendingTurnedOnline.add(id)
                            } else {
                                pendingTurnedOffline.add(id)
                            }
                            previousStatus[id] = status
                        }
                    }
                    flush(force = false)
                },
                onProgress = onProgress
            )
        } finally {
            flush(force = true)
        }
    }

    suspend fun listGitHubFiles(repoUrl: String): FetchResult<List<GitHubFileItem>> {
        return gitHubFetcher.listPlaylistFiles(repoUrl)
    }

    suspend fun importRemotePlaylist(
        name: String,
        url: String,
        type: SourceType = SourceType.DIRECT_URL
    ): FetchResult<SyncSummary> {
        return when (val result = gitHubFetcher.streamFromUrl(url) { stream ->
            mergeStreamIntoDatabase(
                sourceName = name,
                sourceUrl = url.trim(),
                sourceType = type,
                inputStream = stream
            )
        }) {
            is FetchResult.Error -> result
            is FetchResult.Success -> {
                if (result.data.totalParsed == 0) {
                    FetchResult.Error("A lista \"$name\" foi baixada, mas nenhum canal válido foi encontrado.")
                } else {
                    result
                }
            }
        }
    }

    suspend fun importLocalUri(uri: Uri, displayName: String): FetchResult<SyncSummary> =
        withContext(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext FetchResult.Error("Não foi possível abrir o arquivo selecionado.")
                val summary = inputStream.use { stream ->
                    mergeStreamIntoDatabase(
                        sourceName = displayName,
                        sourceUrl = uri.toString(),
                        sourceType = SourceType.LOCAL_FILE,
                        inputStream = stream
                    )
                }
                if (summary.totalParsed == 0) {
                    FetchResult.Error("Nenhum canal válido encontrado em \"$displayName\".")
                } else {
                    FetchResult.Success(summary)
                }
            } catch (e: Exception) {
                FetchResult.Error("Falha ao ler arquivo local: ${e.message ?: "erro desconhecido"}")
            }
        }

    /**
     * Importa um arquivo .md remoto: extrai todos os links .m3u/.m3u8 e importa cada lista.
     */
    suspend fun importMarkdownRemote(markdownUrl: String, displayName: String): FetchResult<MarkdownImportResult> {
        return when (val content = gitHubFetcher.downloadTextUtf8(markdownUrl)) {
            is FetchResult.Error -> content
            is FetchResult.Success -> importMarkdownContent(
                markdown = content.data,
                baseUrl = GitHubFetcher.normalizeDirectUrl(markdownUrl),
                displayName = displayName
            )
        }
    }

    suspend fun importMarkdownLocal(uri: Uri, displayName: String): FetchResult<MarkdownImportResult> =
        withContext(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.reader(StandardCharsets.UTF_8).readText().removePrefix("\uFEFF")
                } ?: return@withContext FetchResult.Error("Não foi possível abrir o arquivo \"$displayName\".")
                importMarkdownContent(markdown = text, baseUrl = null, displayName = displayName)
            } catch (e: Exception) {
                FetchResult.Error("Falha ao ler arquivo .md: ${e.message ?: "erro desconhecido"}")
            }
        }

    private suspend fun importMarkdownContent(
        markdown: String,
        baseUrl: String?,
        displayName: String
    ): FetchResult<MarkdownImportResult> {
        val links = MarkdownPlaylistParser.extractPlaylistLinks(markdown, baseUrl)
        if (links.isEmpty()) {
            return FetchResult.Error(
                "O arquivo \"$displayName\" não contém links .m3u ou .m3u8."
            )
        }

        val summaries = mutableListOf<SyncSummary>()
        val failures = mutableListOf<String>()
        links.forEachIndexed { index, link ->
            val sourceName = link.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: GitHubFetcher.fileNameFromUrl(link.url).ifBlank { "lista_${index + 1}.m3u" }
            when (val result = importRemotePlaylist(name = sourceName, url = link.url, type = SourceType.DIRECT_URL)) {
                is FetchResult.Success -> summaries.add(result.data)
                is FetchResult.Error -> failures.add("$sourceName: ${result.message}")
            }
        }

        if (summaries.isEmpty()) {
            val details = failures.take(3).joinToString("\n")
            return FetchResult.Error(
                "Nenhuma das ${links.size} lista(s) do arquivo \"$displayName\" pôde ser importada." +
                    if (details.isNotBlank()) "\n$details" else ""
            )
        }

        val combined = SyncSummary(
            sourceName = "$displayName (${summaries.size} ${if (summaries.size == 1) "lista" else "listas"})",
            totalParsed = summaries.sumOf { it.totalParsed },
            inserted = summaries.sumOf { it.inserted },
            updated = summaries.sumOf { it.updated }
        )
        return FetchResult.Success(
            MarkdownImportResult(
                summary = combined,
                playlistsFound = links.size,
                playlistsImported = summaries.size,
                failures = failures
            )
        )
    }

    suspend fun syncSource(source: PlaylistSourceEntity): FetchResult<SyncSummary> {
        return when (source.type) {
            SourceType.LOCAL_FILE.name -> importLocalUri(Uri.parse(source.url), source.name)
            else -> importRemotePlaylist(
                name = source.name,
                url = source.url,
                type = runCatching { SourceType.valueOf(source.type) }.getOrDefault(SourceType.DIRECT_URL)
            )
        }
    }

    /**
     * Estratégia de merge inteligente em streaming:
     * - Faz o parse linha a linha direto do InputStream (zero pico de RAM com String gigante).
     * - Grava no Room em lotes de 500 canais dentro de uma única transação.
     * - Atualiza streamUrl, logoUrl, originalName e originalGroup dos canais existentes.
     * - Insere novos canais.
     * - NÃO apaga nem sobrescreve: isFavorite, isHidden, customName, customGroup,
     *   nem o estado de ocultação/renomeação dos grupos.
     */
    private suspend fun mergeStreamIntoDatabase(
        sourceName: String,
        sourceUrl: String,
        sourceType: SourceType,
        inputStream: java.io.InputStream
    ): SyncSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        var insertedCount = 0
        var updatedCount = 0
        var totalParsed = 0

        database.withTransaction {
            val existingSource = sourceDao.getByUrl(sourceUrl)
            val isNewSource = existingSource == null
            val sourceId = if (existingSource != null) {
                existingSource.id
            } else {
                sourceDao.insert(
                    PlaylistSourceEntity(
                        name = sourceName,
                        url = sourceUrl,
                        type = sourceType.name,
                        lastSyncedAt = now,
                        channelCount = 0
                    )
                )
            }

            // Só carrega canais existentes se a fonte já existia (evita query inútil em lista nova)
            val existingByKey = if (isNewSource) {
                emptyMap()
            } else {
                val existingCount = channelDao.countBySource(sourceId)
                // Para listas gigantes (>30k), evita OOM carregando todas as linhas na RAM: usa INSERT IGNORE
                if (existingCount > 30_000) {
                    emptyMap()
                } else {
                    channelDao.getBySource(sourceId).associateBy { it.stableKey }
                }
            }

            val seenGroups = HashSet<String>()
            val pendingGroups = ArrayList<GroupEntity>(64)
            val seenKeys = HashSet<String>(1024)
            val insertBatch = ArrayList<ChannelEntity>(500)
            val updateBatch = ArrayList<ChannelEntity>(500)

            suspend fun flushInserts() {
                if (insertBatch.isEmpty()) return
                val snapshot = ArrayList(insertBatch)
                insertBatch.clear()
                channelDao.insertAll(snapshot)
                insertedCount += snapshot.size
            }

            suspend fun flushUpdates() {
                if (updateBatch.isEmpty()) return
                val snapshot = ArrayList(updateBatch)
                updateBatch.clear()
                channelDao.updateAll(snapshot)
                updatedCount += snapshot.size
            }

            totalParsed = M3uParser.parseStream(inputStream) { item ->
                val rawGroup = item.groupTitle.ifBlank { "Sem categoria" }
                val groupName = GroupNameFormatter.leafName(rawGroup)
                if (seenGroups.add(groupName)) {
                    pendingGroups.add(GroupEntity(originalName = groupName))
                }

                val baseKey = buildStableKey(item)
                val key = if (seenKeys.add(baseKey)) {
                    baseKey
                } else {
                    val uniqueKey = "${baseKey}_${fastHashHex(item.streamUrl)}"
                    if (!seenKeys.add(uniqueKey)) return@parseStream
                    uniqueKey
                }

                val existing = existingByKey[key]
                val contentType = ContentClassifier.classifyRaw(item.name, groupName, item.streamUrl)
                val qualityRank = ChannelQuality.rank(item.name)
                val baseName = ChannelQuality.normalizeBaseName(item.name)
                if (existing == null) {
                    insertBatch.add(
                        ChannelEntity(
                            sourceId = sourceId,
                            stableKey = key,
                            tvgId = item.tvgId,
                            originalName = item.name,
                            originalGroup = groupName,
                            logoUrl = item.tvgLogo,
                            streamUrl = item.streamUrl,
                            contentType = contentType,
                            qualityRank = qualityRank,
                            normalizedBaseName = baseName,
                            lastSeenAt = now
                        )
                    )
                    if (insertBatch.size >= 500) flushInserts()
                } else {
                    val changed = existing.streamUrl != item.streamUrl ||
                        existing.logoUrl != item.tvgLogo ||
                        existing.originalName != item.name ||
                        existing.originalGroup != groupName ||
                        existing.tvgId != item.tvgId ||
                        existing.contentType != contentType ||
                        existing.qualityRank != qualityRank ||
                        existing.normalizedBaseName != baseName

                    if (changed) {
                        updateBatch.add(
                            existing.copy(
                                tvgId = item.tvgId,
                                originalName = item.name,
                                originalGroup = groupName,
                                logoUrl = item.tvgLogo,
                                streamUrl = item.streamUrl,
                                contentType = contentType,
                                qualityRank = qualityRank,
                                normalizedBaseName = baseName,
                                lastSeenAt = now
                            )
                        )
                        if (updateBatch.size >= 500) flushUpdates()
                    }
                }
            }

            if (pendingGroups.isNotEmpty()) {
                for (chunk in pendingGroups.chunked(250)) {
                    groupDao.insertIgnore(chunk)
                }
            }
            flushInserts()
            flushUpdates()

            val totalForSource = channelDao.countBySource(sourceId)
            sourceDao.updateSyncMeta(sourceId, now, totalForSource)
        }

        SyncSummary(
            sourceName = sourceName,
            totalParsed = totalParsed,
            inserted = insertedCount,
            updated = updatedCount
        )
    }

    suspend fun removeSource(sourceId: Long) = withContext(Dispatchers.IO) {
        database.withTransaction {
            channelDao.deleteHealthChecksBySource(sourceId)
            channelDao.deleteBySource(sourceId)
            sourceDao.deleteById(sourceId)
        }
    }

    private fun buildStableKey(channel: ParsedChannel): String {
        val raw = if (channel.tvgId.isNotBlank()) {
            "id:${channel.tvgId.trim().lowercase()}"
        } else {
            val normName = channel.name.trim().lowercase()
            val normGroup = channel.groupTitle.trim().lowercase()
            "ng:$normGroup|$normName"
        }
        return fastHashHex(raw)
    }

    private fun healthRank(status: Int): Int = when (status) {
        com.livreiptv.app.data.local.HealthStatus.ONLINE -> 0
        com.livreiptv.app.data.local.HealthStatus.UNKNOWN -> 1
        else -> 2
    }

    private val playbackCandidateComparator: Comparator<ChannelEntity> =
        compareBy<ChannelEntity> { healthRank(it.healthStatus) }
            .thenByDescending { it.playbackScore }
            .thenByDescending { it.playbackSuccesses }
            .thenBy { it.playbackStalls }
            .thenBy { it.playbackFailures }
            .thenBy { if (it.lastStartupMs > 0) it.lastStartupMs else Int.MAX_VALUE }
            .thenByDescending { it.qualityRank }
            .thenBy { it.id }

    /**
     * FNV-1a 64-bit: ~50x mais rápido que MessageDigest SHA-1 + String.format em listas grandes.
     */
    private fun fastHashHex(input: String): String {
        var hash = -0x340d631b7bdddcdbL
        for (i in input.indices) {
            hash = hash xor input[i].code.toLong()
            hash *= 0x100000001b3L
        }
        return java.lang.Long.toUnsignedString(hash, 16).padStart(16, '0')
    }

    companion object {
        private const val HEALTH_FLUSH_SIZE = 60
        private const val HEALTH_FLUSH_INTERVAL_MS = 2_500L
    }
}
