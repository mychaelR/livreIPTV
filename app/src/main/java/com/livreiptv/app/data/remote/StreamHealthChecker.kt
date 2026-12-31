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
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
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
    private val maxConcurrency: Int = 8
) {
    /**
     * Testa a disponibilidade de cada canal com limite de concorrência.
     * Estratégia:
     *  - HEAD com User-Agent de player; se 403/405/406/501 tenta GET com Range: bytes=0-0.
     *  - Se o GET retornar 403/406, tenta novamente com User-Agent de navegador.
     *  - Falhas de rede repetidas para o mesmo host (servidor fora do ar) marcam
     *    rapidamente os demais canais daquele host como offline, sem esperar timeout em cada um.
     */
    suspend fun checkChannels(
        channels: List<ChannelEntity>,
        maxConcurrency: Int = this.maxConcurrency,
        onChannelResult: suspend (channelId: Long, status: Int, checkedAt: Long) -> Unit,
        onProgress: ((HealthCheckProgress) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        if (channels.isEmpty()) return@withContext

        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        val total = channels.size
        val checkedCount = AtomicInteger(0)
        val onlineCount = AtomicInteger(0)
        val offlineCount = AtomicInteger(0)
        val hostFailures = ConcurrentHashMap<String, AtomicInteger>()

        onProgress?.invoke(HealthCheckProgress(checked = 0, total = total, isRunning = true))

        coroutineScope {
            channels.map { channel ->
                async {
                    semaphore.withPermit {
                        val isOnline = probeUrl(channel.streamUrl, hostFailures)
                        val status = if (isOnline) HealthStatus.ONLINE else HealthStatus.OFFLINE
                        val now = System.currentTimeMillis()
                        onChannelResult(channel.id, status, now)

                        // Em verificacao silenciosa (background) nao aloca progresso por canal
                        if (onProgress != null) {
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
                }
            }.awaitAll()
        }
    }

    private fun probeUrl(url: String, hostFailures: ConcurrentHashMap<String, AtomicInteger>): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            // Protocolos não-HTTP (rtsp/rtmp/udp) não são testados via OkHttp
            return true
        }

        val host = runCatching { URI(url).host }.getOrNull()?.lowercase()
        if (host != null && (hostFailures[host]?.get() ?: 0) >= HOST_FAILURE_THRESHOLD) {
            return false
        }

        var outcome = executeProbe(
            url = url,
            method = Method.HEAD,
            userAgent = NetworkClient.PLAYER_USER_AGENT
        )
        if (outcome.retryGet) {
            outcome = executeProbe(
                url = url,
                method = Method.GET,
                userAgent = NetworkClient.PLAYER_USER_AGENT
            )
        }
        if (outcome.retryBrowserUa) {
            outcome = executeProbe(
                url = url,
                method = Method.GET,
                userAgent = NetworkClient.BROWSER_USER_AGENT
            )
        }

        if (host != null) {
            val counter = hostFailures.computeIfAbsent(host) { AtomicInteger(0) }
            if (outcome.networkError) {
                counter.incrementAndGet()
            } else {
                counter.set(0)
            }
        }
        return outcome.online
    }

    private fun executeProbe(url: String, method: Method, userAgent: String): ProbeOutcome {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
        when (method) {
            Method.HEAD -> builder.head()
            Method.GET -> builder.get().header("Range", "bytes=0-0")
        }
        return try {
            client.newCall(builder.build()).execute().use { response ->
                val code = response.code
                when {
                    code in 200..399 -> ProbeOutcome(online = true)
                    method == Method.HEAD && (code == 403 || code == 405 || code == 406 || code == 501) ->
                        ProbeOutcome(retryGet = true)
                    method == Method.GET && (code == 403 || code == 406) ->
                        ProbeOutcome(retryBrowserUa = true)
                    else -> ProbeOutcome()
                }
            }
        } catch (_: Exception) {
            ProbeOutcome(networkError = true)
        }
    }

    private enum class Method { HEAD, GET }

    private data class ProbeOutcome(
        val online: Boolean = false,
        val retryGet: Boolean = false,
        val retryBrowserUa: Boolean = false,
        val networkError: Boolean = false
    )

    companion object {
        private const val HOST_FAILURE_THRESHOLD = 3
    }
}
