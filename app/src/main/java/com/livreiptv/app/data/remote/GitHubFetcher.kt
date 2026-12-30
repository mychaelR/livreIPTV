package com.livreiptv.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GitHubFetcher(
    private val client: OkHttpClient = NetworkClient.httpClient
) {
    companion object {
        const val DEFAULT_REPO_URL = "https://github.com/mariosanthos/IPTV/tree/main"

        fun classifyUrl(rawUrl: String): SourceType {
            val trimmed = rawUrl.trim()
            return if (parseGitHubTreeUrl(trimmed) != null || parseGitHubRootRepoUrl(trimmed) != null) {
                SourceType.GITHUB_REPO
            } else {
                SourceType.DIRECT_URL
            }
        }

        fun resolveGitHubRef(rawUrl: String): GitHubRepoRef? {
            val trimmed = rawUrl.trim()
            return parseGitHubTreeUrl(trimmed) ?: parseGitHubRootRepoUrl(trimmed)
        }

        /**
         * Converte URLs como:
         * - https://github.com/user/repo/tree/main
         * - https://github.com/user/repo/tree/main/pasta/subpasta
         * - https://github.com/user/repo/blob/main/lista.m3u -> (tratada como raw no fetch)
         */
        fun parseGitHubTreeUrl(rawUrl: String): GitHubRepoRef? {
            val uri = safeUri(rawUrl) ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (host != "github.com" && host != "www.github.com") return null

            val segments = uri.path?.split("/")?.filter { it.isNotBlank() } ?: return null
            if (segments.size < 4) return null
            if (segments[2] != "tree") return null

            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            val branch = segments[3]
            val path = if (segments.size > 4) segments.drop(4).joinToString("/") else ""
            return GitHubRepoRef(owner, repo, branch, path)
        }

        fun parseGitHubRootRepoUrl(rawUrl: String): GitHubRepoRef? {
            val uri = safeUri(rawUrl) ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (host != "github.com" && host != "www.github.com") return null

            val segments = uri.path?.split("/")?.filter { it.isNotBlank() } ?: return null
            if (segments.size != 2) return null

            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            return GitHubRepoRef(owner, repo, branch = "main", path = "")
        }

        fun isMarkdownFile(nameOrUrl: String): Boolean {
            val clean = nameOrUrl.substringBefore('?').substringBefore('#').trim().lowercase()
            return clean.endsWith(".md") || clean.endsWith(".markdown")
        }

        fun isMarkdownUrl(rawUrl: String): Boolean {
            val path = safeUri(rawUrl)?.path ?: rawUrl.substringBefore('?').substringBefore('#')
            return isMarkdownFile(path)
        }

        fun fileNameFromUrl(rawUrl: String): String {
            val path = safeUri(rawUrl)?.path ?: rawUrl.substringBefore('?').substringBefore('#')
            val segment = path.substringAfterLast('/').trim()
            if (segment.isEmpty()) return ""
            return runCatching { java.net.URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment)
        }

        fun normalizeDirectUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            val uri = safeUri(trimmed) ?: return trimmed
            val host = uri.host?.lowercase() ?: return trimmed
            if (host == "github.com" || host == "www.github.com") {
                val segments = uri.path?.split("/")?.filter { it.isNotBlank() } ?: return trimmed
                if (segments.size >= 5 && segments[2] == "blob") {
                    val owner = segments[0]
                    val repo = segments[1].removeSuffix(".git")
                    val branch = segments[3]
                    val filePath = segments.drop(4).joinToString("/")
                    return "https://raw.githubusercontent.com/$owner/$repo/$branch/$filePath"
                }
            }
            return trimmed
        }

        private fun safeUri(rawUrl: String): URI? = runCatching {
            val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                rawUrl
            } else {
                "https://$rawUrl"
            }
            URI(normalized)
        }.getOrNull()
    }

    suspend fun listPlaylistFiles(repoUrl: String): FetchResult<List<GitHubFileItem>> =
        withContext(Dispatchers.IO) {
            val ref = resolveGitHubRef(repoUrl)
                ?: return@withContext FetchResult.Error(
                    "URL do GitHub inválida. Use o formato https://github.com/usuario/repo/tree/branch"
                )

            val request = Request.Builder()
                .url(ref.contentsApiUrl())
                .header("Accept", "application/vnd.github+json")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    val bodyText = response.body?.string().orEmpty()

                    if (!response.isSuccessful) {
                        return@withContext mapHttpError(
                            code = response.code,
                            body = bodyText,
                            rateLimitRemaining = response.header("X-RateLimit-Remaining"),
                            rateLimitReset = response.header("X-RateLimit-Reset")
                        )
                    }

                    val items = parseContentsJson(bodyText)
                    if (items.isEmpty()) {
                        return@withContext FetchResult.Error(
                            "Nenhum arquivo .m3u, .m3u8 ou .md encontrado nesta pasta do repositório."
                        )
                    }
                    FetchResult.Success(items.sortedBy { it.name.lowercase() })
                }
            } catch (e: SocketTimeoutException) {
                FetchResult.Error("Tempo esgotado ao consultar o GitHub. Tente novamente.", isNetworkError = true)
            } catch (e: UnknownHostException) {
                FetchResult.Error("Sem conexão com a internet ou falha de DNS.", isNetworkError = true)
            } catch (e: IOException) {
                FetchResult.Error("Erro de rede ao acessar o GitHub: ${e.message ?: "desconhecido"}", isNetworkError = true)
            } catch (e: Exception) {
                FetchResult.Error("Falha ao ler resposta do GitHub: ${e.message ?: "erro inesperado"}")
            }
        }

    /**
     * Abre a conexão e entrega o [InputStream] diretamente para consumo em streaming,
     * evitando alocar arquivos grandes inteiros na memória RAM.
     */
    suspend fun <T> streamFromUrl(
        url: String,
        consumer: suspend (InputStream) -> T
    ): FetchResult<T> = withContext(Dispatchers.IO) {
        val resolvedUrl = normalizeDirectUrl(url)
        val request = try {
            Request.Builder().url(resolvedUrl).build()
        } catch (e: Exception) {
            return@withContext FetchResult.Error("URL inválida: $resolvedUrl")
        }

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext mapHttpError(
                        code = response.code,
                        body = response.body?.string().orEmpty(),
                        rateLimitRemaining = response.header("X-RateLimit-Remaining"),
                        rateLimitReset = response.header("X-RateLimit-Reset")
                    )
                }
                val stream = response.body?.byteStream()
                    ?: return@withContext FetchResult.Error("Resposta vazia do servidor.")
                FetchResult.Success(consumer(stream))
            }
        } catch (e: SocketTimeoutException) {
            FetchResult.Error("Tempo esgotado ao baixar a lista.", isNetworkError = true)
        } catch (e: UnknownHostException) {
            FetchResult.Error("Sem conexão com a internet. Usando cache offline.", isNetworkError = true)
        } catch (e: IOException) {
            FetchResult.Error("Erro de rede ao baixar lista: ${e.message ?: "desconhecido"}", isNetworkError = true)
        } catch (e: Exception) {
            FetchResult.Error("Erro inesperado ao baixar lista: ${e.message ?: "desconhecido"}")
        }
    }

    suspend fun downloadTextUtf8(url: String): FetchResult<String> =
        withContext(Dispatchers.IO) {
            val resolvedUrl = normalizeDirectUrl(url)
            val request = try {
                Request.Builder().url(resolvedUrl).build()
            } catch (e: Exception) {
                return@withContext FetchResult.Error("URL inválida: $resolvedUrl")
            }

            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext mapHttpError(
                            code = response.code,
                            body = response.body?.string().orEmpty(),
                            rateLimitRemaining = response.header("X-RateLimit-Remaining"),
                            rateLimitReset = response.header("X-RateLimit-Reset")
                        )
                    }
                    val bytes = response.body?.bytes()
                        ?: return@withContext FetchResult.Error("Resposta vazia do servidor.")
                    val content = String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
                    FetchResult.Success(content)
                }
            } catch (e: SocketTimeoutException) {
                FetchResult.Error("Tempo esgotado ao baixar a lista.", isNetworkError = true)
            } catch (e: UnknownHostException) {
                FetchResult.Error("Sem conexão com a internet. Usando cache offline.", isNetworkError = true)
            } catch (e: IOException) {
                FetchResult.Error("Erro de rede ao baixar lista: ${e.message ?: "desconhecido"}", isNetworkError = true)
            } catch (e: Exception) {
                FetchResult.Error("Erro inesperado ao baixar lista: ${e.message ?: "desconhecido"}")
            }
        }

    private fun parseContentsJson(jsonText: String): List<GitHubFileItem> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val result = mutableListOf<GitHubFileItem>()
        if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                objToPlaylistItem(obj)?.let { result.add(it) }
            }
        } else if (trimmed.startsWith("{")) {
            objToPlaylistItem(JSONObject(trimmed))?.let { result.add(it) }
        }
        return result
    }

    private fun objToPlaylistItem(obj: JSONObject): GitHubFileItem? {
        if (obj.optString("type") != "file") return null
        val name = obj.optString("name")
        val lower = name.lowercase()
        val isPlaylist = lower.endsWith(".m3u") || lower.endsWith(".m3u8")
        if (!isPlaylist && !isMarkdownFile(lower)) return null

        val downloadUrl = obj.optString("download_url")
        if (downloadUrl.isBlank()) return null

        return GitHubFileItem(
            name = name,
            path = obj.optString("path", name),
            downloadUrl = downloadUrl,
            sizeBytes = obj.optLong("size", 0L)
        )
    }

    private fun mapHttpError(
        code: Int,
        body: String,
        rateLimitRemaining: String?,
        rateLimitReset: String?
    ): FetchResult.Error {
        val isRateLimit = code == 429 || (code == 403 && (rateLimitRemaining == "0" || body.contains("rate limit", ignoreCase = true)))
        if (isRateLimit) {
            val resetText = rateLimitReset?.toLongOrNull()?.let { epoch ->
                val formatted = SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(Date(epoch * 1000L))
                " Tente novamente após $formatted."
            }.orEmpty()
            return FetchResult.Error(
                message = "Limite de requisições da API do GitHub atingido (rate limit).$resetText",
                isRateLimit = true,
                httpCode = code
            )
        }
        val msg = when (code) {
            404 -> "Repositório, branch ou arquivo não encontrado (HTTP 404)."
            401, 403 -> "Acesso negado pelo servidor (HTTP $code)."
            in 500..599 -> "Servidor temporariamente indisponível (HTTP $code)."
            else -> "Falha na requisição (HTTP $code)."
        }
        return FetchResult.Error(msg, httpCode = code)
    }
}
