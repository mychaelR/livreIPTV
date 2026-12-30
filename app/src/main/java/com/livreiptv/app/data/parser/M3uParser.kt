package com.livreiptv.app.data.parser

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class ParsedChannel(
    val name: String,
    val streamUrl: String,
    val tvgId: String = "",
    val tvgLogo: String = "",
    val groupTitle: String = "Sem categoria"
)

object M3uParser {
    private const val READER_BUFFER_SIZE = 64 * 1024

    /**
     * Parser estritamente O(N) em streaming via BufferedReader.
     * Nunca carrega o arquivo inteiro como String na memória.
     * Chama [onChannel] para cada canal válido encontrado.
     */
    suspend fun parseStream(
        inputStream: InputStream,
        onChannel: suspend (ParsedChannel) -> Unit
    ): Int {
        val reader = BufferedReader(
            InputStreamReader(inputStream, StandardCharsets.UTF_8),
            READER_BUFFER_SIZE
        )

        var count = 0
        var isFirstLine = true

        var pendingName = ""
        var pendingTvgId = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var hasPendingExtInf = false

        reader.use { br ->
            while (true) {
                var rawLine = br.readLine() ?: break
                if (isFirstLine) {
                    isFirstLine = false
                    if (rawLine.isNotEmpty() && rawLine[0] == '\uFEFF') {
                        rawLine = rawLine.substring(1)
                    }
                }

                val line = rawLine.trim()
                if (line.isEmpty()) continue

                if (line[0] == '#') {
                    if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                        val commaIndex = findMetadataCommaIndex(line, 8)
                        val attrsEnd = if (commaIndex >= 0) commaIndex else line.length

                        pendingTvgId = extractAttrInLine(line, 8, attrsEnd, "tvg-id")
                        pendingLogo = extractAttrInLine(line, 8, attrsEnd, "tvg-logo")
                        pendingGroup = extractAttrInLine(line, 8, attrsEnd, "group-title")

                        var name = if (commaIndex >= 0 && commaIndex + 1 < line.length) {
                            line.substring(commaIndex + 1).trim()
                        } else ""
                        if (name.isEmpty()) {
                            name = extractAttrInLine(line, 8, attrsEnd, "tvg-name")
                        }
                        pendingName = name
                        hasPendingExtInf = true
                    } else if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                        if (pendingGroup.isEmpty()) {
                            pendingGroup = line.substring(8).trim()
                        }
                    }
                    continue
                }

                if (!isValidStreamUrl(line)) {
                    if (hasPendingExtInf) {
                        hasPendingExtInf = false
                        pendingName = ""
                        pendingTvgId = ""
                        pendingLogo = ""
                        pendingGroup = ""
                    }
                    continue
                }

                val channelName = pendingName.ifBlank { deriveNameFromUrl(line) }
                val groupTitle = pendingGroup.ifBlank { "Sem categoria" }

                onChannel(
                    ParsedChannel(
                        name = channelName,
                        streamUrl = line,
                        tvgId = pendingTvgId,
                        tvgLogo = pendingLogo,
                        groupTitle = groupTitle
                    )
                )
                count++

                hasPendingExtInf = false
                pendingName = ""
                pendingTvgId = ""
                pendingLogo = ""
                pendingGroup = ""
            }
        }

        return count
    }

    /**
     * Conveniência para testes / strings já em memória.
     */
    suspend fun parse(rawContent: String): List<ParsedChannel> {
        if (rawContent.isBlank()) return emptyList()
        val result = ArrayList<ParsedChannel>()
        parseStream(rawContent.byteInputStream(StandardCharsets.UTF_8)) { ch ->
            result.add(ch)
        }
        return result
    }

    /**
     * Extrai um atributo apenas dentro da linha atual [start, end).
     * Estritamente O(tamanho da linha).
     */
    private fun extractAttrInLine(line: String, start: Int, end: Int, key: String): String {
        val keyLen = key.length
        var i = start
        val searchLimit = end - keyLen
        while (i <= searchLimit) {
            val idx = indexOfIgnoreCaseBounded(line, key, i, end)
            if (idx < 0) return ""

            val validBefore = idx == start || line[idx - 1] <= ' ' || line[idx - 1] == ','
            if (!validBefore) {
                i = idx + keyLen
                continue
            }

            var pos = idx + keyLen
            while (pos < end && line[pos] <= ' ') pos++
            if (pos >= end || line[pos] != '=') {
                i = idx + keyLen
                continue
            }
            pos++
            while (pos < end && line[pos] <= ' ') pos++
            if (pos >= end) return ""

            val quote = line[pos]
            return if (quote == '"' || quote == '\'') {
                val valStart = pos + 1
                val valEnd = line.indexOf(quote, valStart)
                if (valEnd in valStart..end) {
                    line.substring(valStart, valEnd).trim()
                } else ""
            } else {
                val valStart = pos
                var valEnd = pos
                while (valEnd < end && line[valEnd] > ' ' && line[valEnd] != ',') valEnd++
                line.substring(valStart, valEnd).trim()
            }
        }
        return ""
    }

    private fun indexOfIgnoreCaseBounded(text: String, target: String, fromIndex: Int, endIndex: Int): Int {
        val targetLen = target.length
        val max = endIndex - targetLen
        var i = fromIndex
        while (i <= max) {
            if (text.regionMatches(i, target, 0, targetLen, ignoreCase = true)) {
                return i
            }
            i++
        }
        return -1
    }

    private fun findMetadataCommaIndex(line: String, start: Int): Int {
        var inDoubleQuote = false
        var inSingleQuote = false
        for (i in start until line.length) {
            when (line[i]) {
                '"' -> if (!inSingleQuote) inDoubleQuote = !inDoubleQuote
                '\'' -> if (!inDoubleQuote) inSingleQuote = !inSingleQuote
                ',' -> if (!inDoubleQuote && !inSingleQuote) return i
            }
        }
        return -1
    }

    private fun isValidStreamUrl(candidate: String): Boolean {
        return candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true) ||
            candidate.startsWith("rtmp://", ignoreCase = true) ||
            candidate.startsWith("rtsp://", ignoreCase = true) ||
            candidate.startsWith("udp://", ignoreCase = true) ||
            candidate.startsWith("mms://", ignoreCase = true)
    }

    private fun deriveNameFromUrl(url: String): String {
        val noQuery = url.substringBefore('?')
        val lastSlash = noQuery.lastIndexOf('/')
        val segment = if (lastSlash >= 0) noQuery.substring(lastSlash + 1).trim() else ""
        return segment.ifBlank { "Canal sem nome" }
    }
}
