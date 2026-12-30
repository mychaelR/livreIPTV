package com.livreiptv.app.data.remote

import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.HealthStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicInteger

data class HealthCheckProgress(
    val checked: Int = 0,
    val total: Int = 0,
    val online: Int = 0,
    val offline: Int = 0,
    val isRunning: Boolean = false
)

class StreamHealthChecker(
    private val client: OkHttpClient = NetworkClient.healthCheckClient,
    private val maxConcurrency: Int = 6
) {
    /**
     * Testa a disponibilidade de cada canal com limite de concorrência.
     * Envia HEAD; caso o servidor responda 403/405/501, tenta GET com Range: bytes=0-0.
     */
    suspend fun checkChannels(
        channels: List<ChannelEntity>,
        onChannelResult: suspend (channelId: Long, status: Int, checkedAt: Long) -> Unit,
        onProgress: (HealthCheckProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (channels.isEmpty()) return@withContext

        val semaphore = Semaphore(maxConcurrency)
        val total = channels.size
        val checkedCount = AtomicInteger(0)
        val onlineCount = AtomicInteger(0)
        val offlineCount = AtomicInteger(0)

        onProgress(HealthCheckProgress(checked = 0, total = total, isRunning = true))

        coroutineScope {
            channels.map { channel ->
                async {
                    semaphore.withPermit {
                        val isOnline = probeUrl(channel.streamUrl)
                        val status = if (isOnline) HealthStatus.ONLINE else HealthStatus.OFFLINE
                        val now = System.currentTimeMillis()
                        onChannelResult(channel.id, status, now)

                        val c = checkedCount.incrementAndGet()
                        val on = if (isOnline) onlineCount.incrementAndGet() else onlineCount.get()
                        val off = if (!isOnline) offlineCount.incrementAndGet() else offlineCount.get()
                        onProgress(
                            HealthCheckProgress(
                                checked = c,
                                total = total,
                                online = on,
                                offline = off,
                                isRunning = c < total
                            )
                        )
                    }
                }
            }.awaitAll()
        }
    }

    private fun probeUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            // Protocolos não-HTTP (rtsp/rtmp/udp) não são testados via OkHttp
            return true
        }

        val headOk = executeProbe(
            Request.Builder()
                .url(url)
                .head()
                .build()
        )
        if (headOk == ProbeResult.ONLINE) return true
        if (headOk == ProbeResult.RETRY_WITH_GET) {
            val getResult = executeProbe(
                Request.Builder()
                    .url(url)
                    .get()
                    .header("Range", "bytes=0-0")
                    .build()
            )
            return getResult == ProbeResult.ONLINE
        }
        return false
    }

    private fun executeProbe(request: Request): ProbeResult {
        return try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299, in 300..399 -> ProbeResult.ONLINE
                    403, 405, 501 -> ProbeResult.RETRY_WITH_GET
                    else -> ProbeResult.OFFLINE
                }
            }
        } catch (_: Exception) {
            ProbeResult.OFFLINE
        }
    }

    private enum class ProbeResult {
        ONLINE,
        OFFLINE,
        RETRY_WITH_GET
    }
}
