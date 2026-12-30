package com.livreiptv.app.data.parser

/**
 * Normaliza nomes hierarquicos de grupos vindos das listas M3U.
 * Ex.: "Canal aberto > Globo" -> "Globo"
 *      "Canais > Esportes > SporTV" -> "SporTV"
 */
object GroupNameFormatter {
    fun leafName(rawGroup: String): String {
        val trimmed = rawGroup.trim()
        if (trimmed.isEmpty()) return rawGroup
        if (trimmed.indexOf('>') < 0 && trimmed.indexOf('\u203A') < 0 && trimmed.indexOf('\u00BB') < 0) {
            return trimmed
        }
        val parts = trimmed.split('>', '\u203A', '\u00BB')
        return parts.lastOrNull { it.isNotBlank() }?.trim()?.takeIf { it.isNotEmpty() } ?: trimmed
    }
}
