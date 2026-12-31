package com.livreiptv.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.livreiptv.app.data.remote.NetworkClient
import kotlinx.coroutines.delay

private const val INITIAL_BUFFER_TIMEOUT_MS = 15_000L
private const val STALL_TIMEOUT_MS = 8_000L
private const val STALL_REPORT_THRESHOLD_MS = 2_000L
private const val MAX_STALLS_BEFORE_SWITCH = 2

data class PlaybackCandidate(
    val channelId: Long,
    val channelName: String,
    val streamUrl: String
)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    channelName: String,
    streamUrl: String,
    candidates: List<PlaybackCandidate> = emptyList(),
    onBack: () -> Unit,
    onMarkOffline: ((Long) -> Unit)? = null,
    onPlaybackSuccess: ((Long, Int) -> Unit)? = null,
    onPlaybackFailure: ((Long, Boolean) -> Unit)? = null,
    onPlaybackStall: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }

    // Lista efetiva: canal clicado primeiro + alternativas de outras listas.
    val effectiveCandidates = remember(candidates, channelName, streamUrl) {
        if (candidates.isNotEmpty()) {
            candidates
        } else {
            listOf(PlaybackCandidate(channelId = 0L, channelName = channelName, streamUrl = streamUrl))
        }
    }

    var candidateIndex by remember { mutableIntStateOf(0) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // 0 = VLC UA, 1 = Browser UA (fallback automático se servidor retornar 403/406)
    var userAgentAttempt by remember { mutableIntStateOf(0) }
    var retryNonce by remember { mutableIntStateOf(0) }

    val safeIndex = candidateIndex.coerceIn(0, effectiveCandidates.lastIndex)
    val activeCandidate = effectiveCandidates[safeIndex]
    val currentUserAgent = if (userAgentAttempt == 0) {
        NetworkClient.PLAYER_USER_AGENT
    } else {
        NetworkClient.BROWSER_USER_AGENT
    }
    var playbackStarted by remember(
        activeCandidate.channelId,
        activeCandidate.streamUrl,
        currentUserAgent,
        retryNonce
    ) { mutableStateOf(false) }

    // Mantém os callbacks/lista sempre atuais dentro do listener do player
    val latestCandidates by rememberUpdatedState(effectiveCandidates)
    val latestOnPlaybackSuccess by rememberUpdatedState(onPlaybackSuccess)
    val latestOnPlaybackFailure by rememberUpdatedState(onPlaybackFailure)
    val latestOnPlaybackStall by rememberUpdatedState(onPlaybackStall)
    val latestCandidateName by rememberUpdatedState(channelName)

    val exoPlayer = remember(
        activeCandidate.channelId,
        activeCandidate.streamUrl,
        currentUserAgent,
        retryNonce
    ) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(currentUserAgent)
            .setDefaultRequestProperties(
                mapOf(
                    "Accept" to "*/*",
                    "Connection" to "keep-alive"
                )
            )
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(activeCandidate.streamUrl))
                playWhenReady = true
                prepare()
            }
    }

    // Imersivo + manter tela ligada enquanto o player estiver aberto.
    // O app é sempre landscape (definido no Manifest), então nunca alteramos a orientação aqui.
    DisposableEffect(activity, view) {
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Se as alternativas chegarem depois que o link principal já falhou, tenta automaticamente
    LaunchedEffect(effectiveCandidates.size) {
        if (effectiveCandidates.size > 1 && errorMessage != null && userAgentAttempt == 0) {
            val nextIndex = safeIndex + 1
            if (nextIndex < effectiveCandidates.size) {
                isBuffering = true
                errorMessage = null
                candidateIndex = nextIndex
            }
        }
    }

    // Timeout inteligente: se demorar muito para carregar, ou travar depois de iniciado,
    // troca automaticamente para a proxima fonte do mesmo canal em vez de ficar recarregando.
    LaunchedEffect(
        isBuffering,
        playbackStarted,
        errorMessage,
        activeCandidate.channelId,
        activeCandidate.streamUrl,
        currentUserAgent,
        retryNonce,
        effectiveCandidates.size
    ) {
        if (!isBuffering || errorMessage != null) return@LaunchedEffect
        if (safeIndex + 1 >= latestCandidates.size) return@LaunchedEffect
        delay(if (playbackStarted) STALL_TIMEOUT_MS else INITIAL_BUFFER_TIMEOUT_MS)
        if (!isBuffering || errorMessage != null) return@LaunchedEffect
        if (safeIndex + 1 >= latestCandidates.size) return@LaunchedEffect

        val id = activeCandidate.channelId
        if (id > 0L) {
            if (playbackStarted) {
                latestOnPlaybackStall?.invoke(id)
            } else {
                latestOnPlaybackFailure?.invoke(id, false)
            }
        }
        isBuffering = true
        errorMessage = null
        userAgentAttempt = 0
        candidateIndex = safeIndex + 1
    }

    // Listener de estado, telemetria de reproducao e erros + lifecycle
    DisposableEffect(exoPlayer, lifecycleOwner) {
        val currentCandidate = activeCandidate
        val currentIndex = safeIndex
        val currentAttempt = userAgentAttempt
        val startedAtMs = SystemClock.elapsedRealtime()
        var successRecorded = false
        var errorHandled = false
        var bufferingStartedAtMs = 0L
        var stallCount = 0

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                when (playbackState) {
                    Player.STATE_READY -> {
                        errorMessage = null
                        val wasFirstReady = !playbackStarted
                        playbackStarted = true
                        if (!successRecorded) {
                            successRecorded = true
                            val startupMs = (SystemClock.elapsedRealtime() - startedAtMs)
                                .coerceAtLeast(0L)
                                .toInt()
                            if (currentCandidate.channelId > 0L) {
                                latestOnPlaybackSuccess?.invoke(
                                    currentCandidate.channelId,
                                    if (wasFirstReady) startupMs else 0
                                )
                            }
                        } else if (bufferingStartedAtMs > 0L) {
                            val stalledFor = SystemClock.elapsedRealtime() - bufferingStartedAtMs
                            bufferingStartedAtMs = 0L
                            if (stalledFor >= STALL_REPORT_THRESHOLD_MS) {
                                if (currentCandidate.channelId > 0L) {
                                    latestOnPlaybackStall?.invoke(currentCandidate.channelId)
                                }
                                stallCount++
                                val nextIndex = currentIndex + 1
                                if (stallCount >= MAX_STALLS_BEFORE_SWITCH &&
                                    nextIndex < latestCandidates.size
                                ) {
                                    isBuffering = true
                                    errorMessage = null
                                    userAgentAttempt = 0
                                    candidateIndex = nextIndex
                                    return@onPlaybackStateChanged
                                }
                            }
                        }
                    }
                    Player.STATE_BUFFERING -> {
                        if (successRecorded && bufferingStartedAtMs == 0L) {
                            bufferingStartedAtMs = SystemClock.elapsedRealtime()
                        }
                    }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (errorHandled) return
                errorHandled = true
                val httpCode = findHttpStatusCode(error)

                // Se servidor bloqueou o User-Agent (403/406), tenta automaticamente com UA de navegador
                if (currentAttempt == 0 && (httpCode == 403 || httpCode == 406)) {
                    isBuffering = true
                    errorMessage = null
                    userAgentAttempt = 1
                    return
                }

                val nextIndex = currentIndex + 1
                val hasNext = nextIndex < latestCandidates.size
                val markOffline = when {
                    httpCode == 404 || httpCode == 410 -> true
                    hasNext && httpCode != null && httpCode != 429 -> true
                    else -> false
                }
                if (currentCandidate.channelId > 0L) {
                    latestOnPlaybackFailure?.invoke(currentCandidate.channelId, markOffline)
                }

                // Fallback automatico: tenta o mesmo canal em outra lista antes de mostrar erro
                if (hasNext) {
                    isBuffering = true
                    errorMessage = null
                    userAgentAttempt = 0
                    candidateIndex = nextIndex
                    return
                }

                isBuffering = false
                errorMessage = formatPlaybackError(error, httpCode)
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> if (errorMessage == null) exoPlayer.play()
                else -> Unit
            }
        }

        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val currentDisplayName = activeCandidate.channelName.ifBlank { latestCandidateName }
    val titleText = if (safeIndex > 0) {
        "$currentDisplayName • alternativa ${safeIndex + 1}/${effectiveCandidates.size}"
    } else {
        currentDisplayName
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    controllerShowTimeoutMs = 3500
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = { playerView ->
                playerView.player = exoPlayer
                playerView.useController = errorMessage == null
                if (errorMessage != null) {
                    playerView.hideController()
                }
            }
        )

        // Barra superior com voltar e título (app sempre landscape)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                )
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = Color.White
                )
            }
            Text(
                text = titleText,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Buffering indicator
        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Overlay limpo de erro (sem controles por trás)
        errorMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Canal indisponível",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBack) {
                            Text("Voltar", color = Color.White)
                        }
                        Button(
                            onClick = {
                                errorMessage = null
                                isBuffering = true
                                playbackStarted = false
                                candidateIndex = 0
                                userAgentAttempt = 0
                                retryNonce++
                            }
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tentar novamente")
                        }
                    }
                    if (onMarkOffline != null) {
                        Spacer(Modifier.height(10.dp))
                        TextButton(
                            onClick = {
                                val id = activeCandidate.channelId
                                if (id > 0L) onMarkOffline(id) else onBack()
                            }
                        ) {
                            Text(
                                text = "Marcar como offline e voltar",
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun findHttpStatusCode(error: PlaybackException): Int? {
    var cause: Throwable? = error.cause
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return cause.responseCode
        }
        cause = cause.cause
    }
    return null
}

private fun formatPlaybackError(error: PlaybackException, httpCode: Int?): String {
    if (httpCode != null) {
        return when (httpCode) {
            403 -> "Acesso bloqueado pelo servidor (HTTP 403). O canal pode exigir cabeçalho específico ou estar restrito por região."
            404, 410 -> "Stream não encontrada (HTTP $httpCode). Este link saiu do ar."
            429 -> "Muitas requisições ao servidor (HTTP 429). Tente novamente em instantes."
            451 -> "Conteúdo bloqueado por restrição legal ou geográfica (HTTP 451)."
            in 500..599 -> "Servidor de vídeo instável ou fora do ar (HTTP $httpCode)."
            else -> "O servidor recusou a stream (HTTP $httpCode)."
        }
    }

    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Sem resposta do servidor. Verifique sua conexão ou se o canal está offline."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "Formato de vídeo não suportado ou manifesto HLS corrompido."
        else ->
            "Não foi possível reproduzir este canal (${error.errorCodeName})."
    }
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
