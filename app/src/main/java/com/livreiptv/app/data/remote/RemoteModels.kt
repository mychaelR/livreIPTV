package com.livreiptv.app.data.remote

enum class SourceType {
    GITHUB_REPO,
    DIRECT_URL,
    LOCAL_FILE
}

data class GitHubRepoRef(
    val owner: String,
    val repo: String,
    val branch: String,
    val path: String = ""
) {
    fun contentsApiUrl(): String {
        val cleanPath = path.trim('/')
        val pathSegment = if (cleanPath.isEmpty()) "" else "/$cleanPath"
        return "https://api.github.com/repos/$owner/$repo/contents$pathSegment?ref=$branch"
    }
}

data class GitHubFileItem(
    val name: String,
    val path: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

sealed class FetchResult<out T> {
    data class Success<T>(val data: T) : FetchResult<T>()
    data class Error(
        val message: String,
        val isRateLimit: Boolean = false,
        val isNetworkError: Boolean = false,
        val httpCode: Int? = null
    ) : FetchResult<Nothing>()
}
