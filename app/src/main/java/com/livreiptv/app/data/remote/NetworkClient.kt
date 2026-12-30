package com.livreiptv.app.data.remote

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object NetworkClient {
    const val USER_AGENT = "livreIPTV/1.0 (Android; OkHttp)"
    const val PLAYER_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    val healthCheckClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", PLAYER_USER_AGENT)
                }
                if (original.header("Accept") == null) {
                    builder.header("Accept", "*/*")
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}
