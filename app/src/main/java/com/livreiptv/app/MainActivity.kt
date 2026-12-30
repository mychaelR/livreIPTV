package com.livreiptv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livreiptv.app.ui.player.PlaybackCandidate
import com.livreiptv.app.ui.player.PlayerScreen
import com.livreiptv.app.ui.screens.dashboard.DashboardScreen
import com.livreiptv.app.ui.screens.hidden.HiddenScreen
import com.livreiptv.app.ui.screens.hidden.HiddenViewModel
import com.livreiptv.app.ui.screens.home.HomeScreen
import com.livreiptv.app.ui.screens.home.HomeTab
import com.livreiptv.app.ui.screens.home.HomeViewModel
import com.livreiptv.app.ui.screens.sources.SourcesScreen
import com.livreiptv.app.ui.screens.sources.SourcesViewModel
import com.livreiptv.app.ui.theme.LivreIptvTheme
import kotlinx.coroutines.launch

private enum class AppScreen {
    DASHBOARD,
    BROWSE,
    SOURCES,
    HIDDEN,
    PLAYER
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = (application as LivreIptvApp).container.repository

        setContent {
            LivreIptvTheme {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.Factory(repository)
                )
                var currentScreen by rememberSaveable { mutableStateOf(AppScreen.DASHBOARD) }
                var playingChannelId by rememberSaveable { mutableLongStateOf(-1L) }
                var playingChannelName by rememberSaveable { mutableStateOf("") }
                var playingStreamUrl by rememberSaveable { mutableStateOf("") }
                var playingCandidates by remember { mutableStateOf<List<PlaybackCandidate>>(emptyList()) }
                val scope = rememberCoroutineScope()

                // Suporte ao botão "Voltar" do controle remoto / Android
                BackHandler(enabled = currentScreen != AppScreen.DASHBOARD) {
                    currentScreen = when (currentScreen) {
                        AppScreen.PLAYER -> AppScreen.BROWSE
                        AppScreen.BROWSE, AppScreen.SOURCES, AppScreen.HIDDEN -> AppScreen.DASHBOARD
                        AppScreen.DASHBOARD -> AppScreen.DASHBOARD
                    }
                }

                when (currentScreen) {
                    AppScreen.PLAYER -> {
                        PlayerScreen(
                            channelName = playingChannelName,
                            streamUrl = playingStreamUrl,
                            candidates = playingCandidates,
                            onBack = { currentScreen = AppScreen.BROWSE },
                            onMarkOffline = { id ->
                                scope.launch {
                                    repository.markChannelOffline(id)
                                }
                                currentScreen = AppScreen.BROWSE
                            },
                            onAutoMarkOffline = { id ->
                                scope.launch {
                                    repository.markChannelOffline(id)
                                }
                            },
                            onMarkOnline = { id ->
                                scope.launch {
                                    repository.markChannelOnline(id)
                                }
                            }
                        )
                    }

                    AppScreen.SOURCES -> {
                        val sourcesViewModel: SourcesViewModel = viewModel(
                            factory = SourcesViewModel.Factory(repository)
                        )
                        SourcesScreen(
                            viewModel = sourcesViewModel,
                            onBack = { currentScreen = AppScreen.DASHBOARD }
                        )
                    }

                    AppScreen.HIDDEN -> {
                        val hiddenViewModel: HiddenViewModel = viewModel(
                            factory = HiddenViewModel.Factory(repository)
                        )
                        HiddenScreen(
                            viewModel = hiddenViewModel,
                            onBack = { currentScreen = AppScreen.DASHBOARD }
                        )
                    }

                    AppScreen.DASHBOARD -> {
                        DashboardScreen(
                            viewModel = homeViewModel,
                            onOpenTab = { tab ->
                                homeViewModel.selectTab(tab)
                                currentScreen = AppScreen.BROWSE
                            },
                            onOpenSearch = {
                                homeViewModel.selectTab(HomeTab.LIVE)
                                currentScreen = AppScreen.BROWSE
                            },
                            onOpenSources = { currentScreen = AppScreen.SOURCES },
                            onOpenHidden = { currentScreen = AppScreen.HIDDEN }
                        )
                    }

                    AppScreen.BROWSE -> {
                        HomeScreen(
                            viewModel = homeViewModel,
                            onBackToDashboard = { currentScreen = AppScreen.DASHBOARD },
                            onOpenSources = { currentScreen = AppScreen.SOURCES },
                            onOpenHidden = { currentScreen = AppScreen.HIDDEN },
                            onChannelClick = { channel ->
                                playingChannelId = channel.id
                                playingChannelName = channel.displayName
                                playingStreamUrl = channel.streamUrl
                                playingCandidates = listOf(
                                    PlaybackCandidate(
                                        channelId = channel.id,
                                        channelName = channel.displayName,
                                        streamUrl = channel.streamUrl
                                    )
                                )
                                currentScreen = AppScreen.PLAYER
                                // Carrega alternativas em outras listas para fallback automático
                                scope.launch {
                                    val loaded = homeViewModel.getPlaybackCandidates(channel.id)
                                    if (playingChannelId == channel.id && loaded.isNotEmpty()) {
                                        playingCandidates = loaded.map {
                                            PlaybackCandidate(
                                                channelId = it.id,
                                                channelName = it.displayName,
                                                streamUrl = it.streamUrl
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
