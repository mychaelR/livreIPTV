package com.livreiptv.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.livreiptv.app.data.local.AppDatabase
import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity
import com.livreiptv.app.data.local.HomeCounts
import com.livreiptv.app.data.local.PlaylistSourceEntity
import com.livreiptv.app.data.parser.ChannelQuality
import com.livreiptv.app.data.parser.ContentClassifier
import com.livreiptv.app.data.parser.M3uExporter
import com.livreiptv.app.data.parser.M3uParser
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
        channelDao.updateHealth(
            id = channelId,
            status = com.livreiptv.app.data.local.HealthStatus.OFFLINE,
            checkedAt = System.currentTimeMillis()
        )
    }

    suspend fun runHealthCheck(
        channels: List<ChannelEntity>,
        onProgress: (HealthCheckProgress) -> Unit
    ) {
        val mutex = Mutex()
        val pendingOnline = mutableListOf<Long>()
        val pendingOffline = mutableListOf<Long>()
        var lastFlushTime = System.currentTimeMillis()

        suspend fun flush(force: Boolean) {
            val onlineBatch: List<Long>
            val offlineBatch: List<Long>
            val now = System.currentTimeMillis()
            mutex.withLock {
                val shouldFlush = force ||
                    (pendingOnline.size + pendingOffline.size) >= 25 ||
                    (now - lastFlushTime) >= 800L
                if (!shouldFlush) return
                onlineBatch = pendingOnline.toList()
                offlineBatch = pendingOffline.toList()
                pendingOnline.clear()
                pendingOffline.clear()
                lastFlushTime = now
            }
            if (onlineBatch.isNotEmpty()) {
                channelDao.updateHealthBatch(onlineBatch, com.livreiptv.app.data.local.HealthStatus.ONLINE, now)
            }
            if (offlineBatch.isNotEmpty()) {
                channelDao.updateHealthBatch(offlineBatch, com.livreiptv.app.data.local.HealthStatus.OFFLINE, now)
            }
        }

        try {
            healthChecker.checkChannels(
                channels = channels,
                onChannelResult = { id, status, _ ->
                    mutex.withLock {
                        if (status == com.livreiptv.app.data.local.HealthStatus.ONLINE) {
                            pendingOnline.add(id)
                        } else {
                            pendingOffline.add(id)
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
                val groupName = item.groupTitle.ifBlank { "Sem categoria" }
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
}
