package com.livreiptv.app.data.parser

/**
 * Classifica a qualidade do canal pelo nome e gera um nome-base normalizado
 * para agrupar variações do mesmo canal (ex.: "Globo SP FHD", "Globo SP HD", "Globo SP SD").
 *
 * Prioridade: FHD (4) > 4K/UHD (3) > HD (2) > SD/Padrão (1)
 */
object ChannelQuality {
    const val RANK_SD = 1
    const val RANK_HD = 2
    const val RANK_4K = 3
    const val RANK_FHD = 4

    private val FHD_REGEX = Regex("""\b(fhd|full\s*hd|1080p?|1080i)\b""", RegexOption.IGNORE_CASE)
    private val UHD_REGEX = Regex("""\b(4k|uhd|2160p?)\b""", RegexOption.IGNORE_CASE)
    private val HD_REGEX = Regex("""\b(hd|720p?)\b""", RegexOption.IGNORE_CASE)

    private val STRIP_TAGS_REGEX = Regex(
        """(\[\s*(fhd|full\s*hd|hd|sd|4k|uhd|1080p?|720p?|h\.?265|hevc|h\.?264|alt|backup|bkp|opt\.?\s*\d*)\s*]|\(\s*(fhd|full\s*hd|hd|sd|4k|uhd|1080p?|720p?|h\.?265|hevc|h\.?264)\s*\)|\b(fhd|full\s*hd|uhd|4k|1080p?|1080i|720p?|480p?|360p?|h\.?265|hevc|h\.?264|hd|sd)\b)""",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_SPACE_REGEX = Regex("""[\s\-_|]+""")

    fun rank(channelName: String): Int {
        return when {
            FHD_REGEX.containsMatchIn(channelName) -> RANK_FHD
            UHD_REGEX.containsMatchIn(channelName) -> RANK_4K
            HD_REGEX.containsMatchIn(channelName) -> RANK_HD
            else -> RANK_SD
        }
    }

    fun normalizeBaseName(channelName: String): String {
        val stripped = STRIP_TAGS_REGEX.replace(channelName, " ")
        val cleaned = MULTI_SPACE_REGEX.replace(stripped, " ").trim().lowercase()
        return cleaned.ifBlank { channelName.trim().lowercase() }
    }
}
