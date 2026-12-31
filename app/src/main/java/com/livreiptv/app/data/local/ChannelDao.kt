package com.livreiptv.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class HomeCounts(
    val liveCount: Int = 0,
    val moviesCount: Int = 0,
    val seriesCount: Int = 0,
    val favoritesCount: Int = 0,
    val totalNotHidden: Int = 0,
    val offlineCount: Int = 0,
    val hiddenChannelsCount: Int = 0
)

@Dao
interface ChannelDao {
    /**
     * Contagens agregadas direto no SQLite — funciona em milissegundos mesmo com 300k+ canais.
     */
    @Query(
        """
        SELECT
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) AND (:showOffline = 1 OR c.healthStatus != 2) AND c.contentType = 0 THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS liveCount,
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) AND (:showOffline = 1 OR c.healthStatus != 2) AND c.contentType = 1 THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS moviesCount,
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) AND (:showOffline = 1 OR c.healthStatus != 2) AND c.contentType = 2 THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS seriesCount,
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) AND (:showOffline = 1 OR c.healthStatus != 2) AND c.isFavorite = 1 THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS favoritesCount,
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS totalNotHidden,
            COALESCE(COUNT(DISTINCT CASE WHEN c.isHidden = 0 AND (g.isHidden IS NULL OR g.isHidden = 0) AND c.healthStatus = 2 THEN (CASE WHEN c.normalizedBaseName != '' THEN 'k' || c.contentType || ':' || c.normalizedBaseName ELSE 'i' || c.id END) END), 0) AS offlineCount,
            COALESCE(SUM(CASE WHEN c.isHidden = 1 THEN 1 ELSE 0 END), 0) AS hiddenChannelsCount
        FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        """
    )
    fun observeCounts(showOffline: Boolean): Flow<HomeCounts>

    /**
     * Query paginada e filtrada direto no SQLite (evita estourar CursorWindow de 2 MB!).
     */
    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND (
              (:onlyOnline = 1 AND c.healthStatus = 1)
              OR (:onlyOnline = 0 AND (:showOffline = 1 OR c.healthStatus != 2))
          )
          AND (
              (:isFavorites = 1 AND c.isFavorite = 1)
              OR (:isFavorites = 0 AND c.contentType = :contentType)
          )
          AND (:groupFilter IS NULL OR c.originalGroup = :groupFilter)
          AND (
              :searchQuery = ''
              OR c.originalName LIKE '%' || :searchQuery || '%'
              OR c.customName LIKE '%' || :searchQuery || '%'
              OR c.originalGroup LIKE '%' || :searchQuery || '%'
              OR g.customName LIKE '%' || :searchQuery || '%'
          )
          AND (
              :deduplicate = 0
              OR c.normalizedBaseName = ''
              OR NOT EXISTS (
                  SELECT 1 FROM channels c2
                  LEFT JOIN groups g2 ON g2.originalName = c2.originalGroup
                  WHERE c2.contentType = c.contentType
                    AND c2.normalizedBaseName = c.normalizedBaseName
                    AND c2.isHidden = 0
                    AND (g2.isHidden IS NULL OR g2.isHidden = 0)
                    AND (:isFavorites = 0 OR c2.isFavorite = 1)
                    AND (:groupFilter IS NULL OR c2.originalGroup = :groupFilter)
                    AND (:onlyOnline = 0 OR c2.healthStatus = 1)
                    AND (:showOffline = 1 OR c2.healthStatus != 2)
                    AND (
                        (CASE c2.healthStatus WHEN 1 THEN 0 WHEN 0 THEN 1 ELSE 2 END)
                            < (CASE c.healthStatus WHEN 1 THEN 0 WHEN 0 THEN 1 ELSE 2 END)
                        OR (
                            (CASE c2.healthStatus WHEN 1 THEN 0 WHEN 0 THEN 1 ELSE 2 END)
                                = (CASE c.healthStatus WHEN 1 THEN 0 WHEN 0 THEN 1 ELSE 2 END)
                            AND (
                                c2.playbackScore > c.playbackScore
                                OR (
                                    c2.playbackScore = c.playbackScore
                                    AND (
                                        c2.qualityRank > c.qualityRank
                                        OR (c2.qualityRank = c.qualityRank AND c2.id < c.id)
                                    )
                                )
                            )
                        )
                    )
              )
          )
        ORDER BY COALESCE(NULLIF(c.customName, ''), c.originalName) COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    fun observeFiltered(
        isFavorites: Boolean,
        contentType: Int,
        groupFilter: String?,
        searchQuery: String,
        showOffline: Boolean,
        onlyOnline: Boolean,
        deduplicate: Boolean,
        limit: Int
    ): Flow<List<ChannelEntity>>

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND c.healthStatus = 0
          AND (
              (:isFavorites = 1 AND c.isFavorite = 1)
              OR (:isFavorites = 0 AND c.contentType = :contentType)
          )
          AND (:groupFilter IS NULL OR c.originalGroup = :groupFilter)
        ORDER BY c.isFavorite DESC, c.qualityRank DESC, c.id ASC
        LIMIT :limit
        """
    )
    suspend fun getUncheckedForSection(
        isFavorites: Boolean,
        contentType: Int,
        groupFilter: String?,
        limit: Int
    ): List<ChannelEntity>

    @Query(
        """
        SELECT g.* FROM groups g
        WHERE g.isHidden = 0
          AND EXISTS (
              SELECT 1 FROM channels c
              WHERE c.originalGroup = g.originalName
                AND c.isHidden = 0
                AND (:showOffline = 1 OR c.healthStatus != 2)
                AND (
                    (:isFavorites = 1 AND c.isFavorite = 1)
                    OR (:isFavorites = 0 AND c.contentType = :contentType)
                )
          )
        ORDER BY COALESCE(NULLIF(g.customName, ''), g.originalName) COLLATE NOCASE ASC
        LIMIT 200
        """
    )
    fun observeGroupsForSection(
        isFavorites: Boolean,
        contentType: Int,
        showOffline: Boolean
    ): Flow<List<GroupEntity>>

    @Query("SELECT * FROM channels WHERE isHidden = 1 ORDER BY COALESCE(NULLIF(customName, ''), originalName) COLLATE NOCASE ASC LIMIT 200")
    fun observeHidden(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE isHidden = 0 ORDER BY isFavorite DESC, id ASC LIMIT :limit")
    suspend fun getTopForHealthCheck(limit: Int): List<ChannelEntity>

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND c.healthStatus != 2
          AND (:favoritesOnly = 0 OR c.isFavorite = 1)
        ORDER BY c.id ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getExportBatch(favoritesOnly: Boolean, limit: Int, offset: Int): List<ChannelEntity>

    @Query("SELECT stableKey FROM channels WHERE sourceId = :sourceId")
    suspend fun getKeysBySource(sourceId: Long): List<String>

    @Query("SELECT * FROM channels WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ChannelEntity?

    /**
     * Fontes alternativas para o mesmo canal logico (mesmo tipo + nome normalizado),
     * vindas de outras listas/fontes. Prioriza online > nao verificado > offline,
     * depois maior qualidade e menor id.
     */
    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND c.contentType = :contentType
          AND c.normalizedBaseName = :baseName
          AND c.normalizedBaseName != ''
          AND c.id != :excludeId
        ORDER BY
          CASE c.healthStatus WHEN 1 THEN 0 WHEN 0 THEN 1 ELSE 2 END ASC,
          c.playbackScore DESC,
          c.qualityRank DESC,
          c.id ASC
        LIMIT 16
        """
    )
    suspend fun getAlternatives(contentType: Int, baseName: String, excludeId: Long): List<ChannelEntity>

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        LEFT JOIN health_checks h ON h.channelId = c.id
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND (
              c.healthStatus = 0
              OR h.lastCheckedAt IS NULL
              OR h.lastCheckedAt < :staleBefore
          )
        ORDER BY
          CASE c.healthStatus WHEN 0 THEN 0 WHEN 2 THEN 1 ELSE 2 END ASC,
          c.isFavorite DESC,
          c.qualityRank DESC,
          c.id ASC
        LIMIT :limit
        """
    )
    suspend fun getDueForHealthCheck(staleBefore: Long, limit: Int): List<ChannelEntity>

    @Query(
        """
        SELECT COUNT(*) FROM channels c
        LEFT JOIN groups g ON g.originalName = c.originalGroup
        LEFT JOIN health_checks h ON h.channelId = c.id
        WHERE c.isHidden = 0
          AND (g.isHidden IS NULL OR g.isHidden = 0)
          AND (
              c.healthStatus = 0
              OR h.lastCheckedAt IS NULL
              OR h.lastCheckedAt < :staleBefore
          )
        """
    )
    suspend fun countDueForHealthCheck(staleBefore: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHealthChecks(rows: List<HealthCheckEntity>)

    @Query("DELETE FROM health_checks WHERE channelId IN (SELECT id FROM channels WHERE sourceId = :sourceId)")
    suspend fun deleteHealthChecksBySource(sourceId: Long)

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId")
    suspend fun getBySource(sourceId: Long): List<ChannelEntity>

    @Query("SELECT COUNT(*) FROM channels WHERE sourceId = :sourceId")
    suspend fun countBySource(sourceId: Long): Int

    @Query("SELECT COUNT(*) FROM channels")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(channels: List<ChannelEntity>)

    @Update
    suspend fun updateAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE channels SET isHidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean)

    @Query("UPDATE channels SET customName = :customName WHERE id = :id")
    suspend fun rename(id: Long, customName: String?)

    @Query("UPDATE channels SET healthStatus = :status, lastCheckedAt = :checkedAt WHERE id = :id")
    suspend fun updateHealth(id: Long, status: Int, checkedAt: Long)

    /**
     * Registra reproducao bem-sucedida: aumenta a pontuacao de qualidade real,
     * guarda a media do tempo de inicio e confirma que o link esta online.
     */
    @Query(
        """
        UPDATE channels SET
            playbackSuccesses = playbackSuccesses + 1,
            playbackScore = MIN(100, playbackScore + 8),
            lastStartupMs = CASE WHEN :startupMs > 0 THEN ((lastStartupMs * 2) + :startupMs) / 3 ELSE lastStartupMs END,
            healthStatus = 1,
            lastCheckedAt = :checkedAt
        WHERE id = :id
        """
    )
    suspend fun recordPlaybackSuccess(id: Long, startupMs: Int, checkedAt: Long)

    /**
     * Registra falha de reproducao: reduz a pontuacao e, quando o erro veio
     * do servidor/canal, marca como offline para priorizar outras fontes.
     */
    @Query(
        """
        UPDATE channels SET
            playbackFailures = playbackFailures + 1,
            playbackScore = MAX(-100, playbackScore - 15),
            healthStatus = CASE WHEN :markOffline = 1 THEN 2 ELSE healthStatus END,
            lastCheckedAt = :checkedAt
        WHERE id = :id
        """
    )
    suspend fun recordPlaybackFailure(id: Long, markOffline: Boolean, checkedAt: Long)

    /** Registra travamento/buffering depois que o canal ja estava tocando. */
    @Query(
        """
        UPDATE channels SET
            playbackStalls = playbackStalls + 1,
            playbackScore = MAX(-100, playbackScore - 5)
        WHERE id = :id
        """
    )
    suspend fun recordPlaybackStall(id: Long)

    @Query("UPDATE channels SET healthStatus = :status, lastCheckedAt = :checkedAt WHERE id IN (:ids)")
    suspend fun updateHealthBatch(ids: List<Long>, status: Int, checkedAt: Long)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: Long)
}
