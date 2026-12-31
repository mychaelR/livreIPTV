package com.livreiptv.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.livreiptv.app.data.parser.GroupNameFormatter

object HealthStatus {
    const val UNKNOWN = 0
    const val ONLINE = 1
    const val OFFLINE = 2
}

object ChannelContentType {
    const val LIVE = 0
    const val MOVIE = 1
    const val SERIES = 2
}

@Entity(
    tableName = "channels",
    indices = [
        Index(value = ["sourceId", "stableKey"], unique = true),
        Index(value = ["originalGroup"]),
        Index(value = ["contentType"]),
        Index(value = ["isFavorite"]),
        Index(value = ["isHidden"]),
        Index(value = ["healthStatus"]),
        Index(value = ["lastCheckedAt"]),
        Index(value = ["contentType", "normalizedBaseName"]),
        Index(value = ["originalGroup", "normalizedBaseName", "qualityRank"])
    ]
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    /**
     * Chave estável para merge inteligente:
     * baseada em tvgId (quando presente) ou nome+grupo normalizados.
     */
    val stableKey: String,
    val tvgId: String,
    val originalName: String,
    val customName: String? = null,
    val originalGroup: String,
    val customGroup: String? = null,
    val logoUrl: String,
    val streamUrl: String,
    val contentType: Int = ChannelContentType.LIVE,
    val qualityRank: Int = 1,
    val normalizedBaseName: String = "",
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val healthStatus: Int = HealthStatus.UNKNOWN,
    val lastCheckedAt: Long = 0L,
    val lastSeenAt: Long = System.currentTimeMillis(),
    /**
     * Pontuacao de reproducao real (nao apenas teste HTTP):
     * aumenta quando o canal toca, diminui com falhas e travamentos.
     * Usada para escolher a melhor fonte entre listas diferentes.
     */
    val playbackScore: Int = 0,
    val playbackSuccesses: Int = 0,
    val playbackFailures: Int = 0,
    val playbackStalls: Int = 0,
    val lastStartupMs: Int = 0
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() } ?: originalName

    val displayGroup: String
        get() = customGroup?.takeIf { it.isNotBlank() } ?: GroupNameFormatter.leafName(originalGroup)
}
