package com.livreiptv.app.data.parser

import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity

object M3uExporter {
    fun buildM3u(
        channels: List<ChannelEntity>,
        groupMap: Map<String, GroupEntity>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")

        for (channel in channels) {
            val groupDisplay = channel.customGroup?.takeIf { it.isNotBlank() }
                ?: groupMap[channel.originalGroup]?.displayName
                ?: channel.originalGroup

            val nameDisplay = sanitizeAttr(channel.displayName)
            val attrs = buildString {
                if (channel.tvgId.isNotBlank()) {
                    append(""" tvg-id="${escapeQuotes(channel.tvgId)}"""")
                }
                if (channel.logoUrl.isNotBlank()) {
                    append(""" tvg-logo="${escapeQuotes(channel.logoUrl)}"""")
                }
                if (groupDisplay.isNotBlank()) {
                    append(""" group-title="${escapeQuotes(groupDisplay)}"""")
                }
            }

            sb.appendLine("#EXTINF:-1$attrs,$nameDisplay")
            sb.appendLine(channel.streamUrl)
        }

        return sb.toString()
    }

    private fun escapeQuotes(value: String): String =
        value.replace("\"", "'").replace("\n", " ").replace("\r", " ").trim()

    private fun sanitizeAttr(value: String): String =
        value.replace("\n", " ").replace("\r", " ").trim()
}
