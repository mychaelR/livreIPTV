package com.livreiptv.app

import android.app.Application
import com.livreiptv.app.data.local.AppDatabase
import com.livreiptv.app.data.remote.GitHubFetcher
import com.livreiptv.app.data.remote.StreamHealthChecker
import com.livreiptv.app.data.repository.ChannelRepository

class AppContainer(application: Application) {
    val database: AppDatabase by lazy { AppDatabase.getInstance(application) }
    val gitHubFetcher: GitHubFetcher by lazy { GitHubFetcher() }
    val healthChecker: StreamHealthChecker by lazy { StreamHealthChecker() }
    val repository: ChannelRepository by lazy {
        ChannelRepository(
            context = application,
            database = database,
            gitHubFetcher = gitHubFetcher,
            healthChecker = healthChecker
        )
    }
}

class LivreIptvApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
