package com.livreiptv.app.data.parser

import com.livreiptv.app.data.local.ChannelContentType
import com.livreiptv.app.data.local.ChannelEntity

enum class ContentType(val dbValue: Int) {
    LIVE(ChannelContentType.LIVE),
    MOVIE(ChannelContentType.MOVIE),
    SERIES(ChannelContentType.SERIES)
}

object ContentClassifier {
    private val SERIES_EPISODE_REGEX = Regex("""\b(s\d{1,2}\s*e\d{1,2}|\d{1,2}x\d{1,2}|ep\.?\s*\d+)\b""", RegexOption.IGNORE_CASE)

    private val SERIES_KEYWORDS = listOf(
        "series", "série", "séries", "serie",
        "temporada", "season", "episodio", "episódio", "episode",
        "novela", "novelas", "dorama", "doramas", "anime", "animes", "minissérie", "minisserie"
    )

    private val MOVIE_KEYWORDS = listOf(
        "filme", "filmes", "movie", "movies", "cinema",
        "vod", "lançamento", "lancamento", "lançamentos", "lancamentos",
        "on demand", "ondemand", "4k movies", "pelicula", "películas", "peliculas"
    )

    private val VOD_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".wmv", ".webm")

    fun classifyRaw(name: String, group: String, streamUrl: String): Int {
        val groupLower = group.lowercase()
        val nameLower = name.lowercase()
        val urlLower = streamUrl.substringBefore('?').lowercase()

        if (
            urlLower.contains("/series/") ||
            SERIES_KEYWORDS.any { groupLower.contains(it) } ||
            SERIES_EPISODE_REGEX.containsMatchIn(nameLower)
        ) {
            return ChannelContentType.SERIES
        }

        if (
            urlLower.contains("/movie/") ||
            urlLower.contains("/movies/") ||
            urlLower.contains("/vod/") ||
            MOVIE_KEYWORDS.any { groupLower.contains(it) } ||
            VOD_EXTENSIONS.any { urlLower.endsWith(it) }
        ) {
            return ChannelContentType.MOVIE
        }

        return ChannelContentType.LIVE
    }

    fun classify(channel: ChannelEntity, groupDisplayName: String): ContentType {
        return when (classifyRaw(channel.displayName, "${channel.originalGroup} $groupDisplayName", channel.streamUrl)) {
            ChannelContentType.SERIES -> ContentType.SERIES
            ChannelContentType.MOVIE -> ContentType.MOVIE
            else -> ContentType.LIVE
        }
    }
}
