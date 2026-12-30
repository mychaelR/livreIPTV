package com.livreiptv.app.data.parser

import java.net.URI

/**
 * Extrai links de listas M3U/M3U8 de um arquivo Markdown (.md).
 * Aceita links markdown [texto](url), URLs relativas e URLs soltas no texto.
 */
object MarkdownPlaylistParser {
    data class PlaylistLink(
        val url: String,
        val title: String? = null
    )

    private val MD_LINK_REGEX = Regex("""\[([^\]]*)]\(\s*<?([^)\s>]+)>?(?:\s+["'][^"']*["'])?\s*\)""")
    private val BARE_URL_REGEX = Regex("""(?i)https?://[^\s<>"'`)\]]+""")
    private val QUERY_M3U_REGEX = Regex("""[?&](type|format|ext|output)=m3u""", RegexOption.IGNORE_CASE)
    private val XTREAM_USER_REGEX = Regex("""[?&]username=[^&]+""", RegexOption.IGNORE_CASE)
    private val XTREAM_PASS_REGEX = Regex("""[?&]password=[^&]+""", RegexOption.IGNORE_CASE)

    fun extractPlaylistLinks(markdown: String, baseUrl: String? = null): List<PlaylistLink> {
        if (markdown.isBlank()) return emptyList()
        val links = LinkedHashMap<String, PlaylistLink>()

        // 1) Links markdown: [Titulo](url) - suporta URLs relativas
        for (match in MD_LINK_REGEX.findAll(markdown)) {
            val title = match.groupValues[1].trim().takeIf { it.isNotEmpty() }
            val rawUrl = match.groupValues[2].trim().trim('<', '>').replace("&amp;", "&")
            val resolved = resolveUrl(rawUrl, baseUrl) ?: continue
            if (!isPlaylistUrl(resolved)) continue
            if (!links.containsKey(resolved)) {
                links[resolved] = PlaylistLink(url = resolved, title = title)
            }
        }

        // 2) URLs soltas no texto (inclusive dentro de links markdown sem titulo)
        for (match in BARE_URL_REGEX.findAll(markdown)) {
            val rawUrl = match.value
                .trimEnd('.', ',', ';', ':', '!', ')', ']')
                .replace("&amp;", "&")
            if (!isPlaylistUrl(rawUrl)) continue
            if (!links.containsKey(rawUrl)) {
                links[rawUrl] = PlaylistLink(url = rawUrl, title = null)
            }
        }

        return links.values.toList()
    }

    fun isPlaylistUrl(url: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val path = runCatching { URI(clean).path }.getOrNull()
            ?: clean.substringBefore('?').substringBefore('#')
        val lowerPath = path.lowercase()
        if (lowerPath.endsWith(".m3u") || lowerPath.endsWith(".m3u8")) return true
        if (QUERY_M3U_REGEX.containsMatchIn(clean)) return true
        // Links Xtream Codes (get.php?username=...&password=...&output=ts) também são listas M3U
        if (lowerPath.endsWith("/get.php") || lowerPath == "get.php") {
            return XTREAM_USER_REGEX.containsMatchIn(clean) && XTREAM_PASS_REGEX.containsMatchIn(clean)
        }
        return false
    }

    private fun resolveUrl(rawUrl: String, baseUrl: String?): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        if (baseUrl.isNullOrBlank()) return null
        return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrNull()
    }
}
