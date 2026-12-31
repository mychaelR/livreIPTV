package com.livreiptv.app.ui.screens.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity
import com.livreiptv.app.data.local.HealthStatus
import com.livreiptv.app.data.parser.ChannelQuality
import com.livreiptv.app.data.remote.NetworkClient
import com.livreiptv.app.ui.components.ExportChoiceDialog
import com.livreiptv.app.ui.components.GroupOptionsDialog
import com.livreiptv.app.ui.components.RenameDialog
import com.livreiptv.app.ui.components.tvFocusable
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onBackToDashboard: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenHidden: () -> Unit,
    onChannelClick: (ChannelEntity) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchInput by viewModel.searchQueryInput.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val healthProgress by viewModel.healthProgress.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    var channelToRename by remember { mutableStateOf<ChannelEntity?>(null) }
    var groupForOptions by remember { mutableStateOf<GroupEntity?>(null) }
    var groupToRename by remember { mutableStateOf<GroupEntity?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showHealthMenu by remember { mutableStateOf(false) }
    var pendingExportFavoritesOnly by remember { mutableStateOf(false) }

    // Foco inicial no primeiro canal ao entrar na tela (navegação por controle remoto)
    val firstChannelFocusRequester = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    LaunchedEffect(state.visibleChannels.firstOrNull()?.id, state.selectedTab) {
        if (!initialFocusDone && state.visibleChannels.isNotEmpty()) {
            repeat(5) {
                if (runCatching { firstChannelFocusRequester.requestFocus() }.isSuccess) {
                    initialFocusDone = true
                    return@LaunchedEffect
                }
                kotlinx.coroutines.delay(60)
            }
        }
    }

    // Mantém o preview estável durante scans em background:
    // só troca o canal selecionado quando ele não pertence ao filtro atual
    // (mudança de categoria/aba) ou quando ainda não há nenhum selecionado.
    LaunchedEffect(state.visibleChannels, state.selectedTab, state.selectedGroupOriginal) {
        val current = selectedChannel
        val updated = current?.let { c -> state.visibleChannels.find { it.id == c.id } }
        if (updated != null) {
            selectedChannel = updated
            return@LaunchedEffect
        }
        val currentStillMatchesFilter = current != null && matchesCurrentFilter(current, state)
        if (!currentStillMatchesFilter) {
            val firstMatch = state.visibleChannels.firstOrNull { matchesCurrentFilter(it, state) }
            if (firstMatch != null) selectedChannel = firstMatch
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToUri(uri, pendingExportFavoritesOnly)
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = Color(0xFF0A0E1F),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            // === TOP BAR (Voltar | Abas | Busca | Ações) ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1A2240))
                        .tvFocusable(
                            shape = CircleShape,
                            focusedBorderWidth = 2.dp,
                            onClick = onBackToDashboard
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar ao início",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Abas principais estilo Smarters
                TopSectionPill(
                    label = "TV ao Vivo",
                    icon = Icons.Default.LiveTv,
                    selected = state.selectedTab == HomeTab.LIVE,
                    onClick = { viewModel.selectTab(HomeTab.LIVE) }
                )
                TopSectionPill(
                    label = "Filmes",
                    icon = Icons.Default.Movie,
                    selected = state.selectedTab == HomeTab.MOVIES,
                    onClick = { viewModel.selectTab(HomeTab.MOVIES) }
                )
                TopSectionPill(
                    label = "Séries",
                    icon = Icons.Default.VideoLibrary,
                    selected = state.selectedTab == HomeTab.SERIES,
                    onClick = { viewModel.selectTab(HomeTab.SERIES) }
                )
                TopSectionPill(
                    label = "Favoritos",
                    icon = Icons.Default.Favorite,
                    selected = state.selectedTab == HomeTab.FAVORITES,
                    onClick = { viewModel.selectTab(HomeTab.FAVORITES) }
                )

                // Campo de busca
                OutlinedTextField(
                    value = searchInput,
                    onValueChange = viewModel::onSearchQueryChanged,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    placeholder = { Text("Buscar canal...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchInput.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpar", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                )

                // Ações compactas
                Box {
                    IconButton(
                        onClick = { showHealthMenu = true },
                        modifier = Modifier.tvFocusable(
                            shape = CircleShape,
                            focusedBorderWidth = 2.dp,
                            focusedScale = 1.05f
                        )
                    ) {
                        if (healthProgress.isRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF4ADE80)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.NetworkCheck,
                                contentDescription = "Verificar links",
                                tint = Color.White
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showHealthMenu,
                        onDismissRequest = { showHealthMenu = false }
                    ) {
                        if (healthProgress.isRunning) {
                            DropdownMenuItem(
                                text = {
                                    Text("Parar verificação (${healthProgress.checked}/${healthProgress.total})")
                                },
                                onClick = {
                                    showHealthMenu = false
                                    viewModel.cancelHealthCheck()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Verificar visíveis (${state.visibleChannels.size})") },
                            onClick = {
                                showHealthMenu = false
                                viewModel.startHealthCheck()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Escanear até 500 pendentes") },
                            onClick = {
                                showHealthMenu = false
                                viewModel.startBatchHealthCheck(500)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (state.deduplicate) "✓ Só melhor (FHD)" else "Só melhor (FHD)") },
                            onClick = {
                                showHealthMenu = false
                                viewModel.toggleDeduplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (state.onlyOnline) "✓ Só online" else "Só online") },
                            onClick = {
                                showHealthMenu = false
                                viewModel.toggleOnlyOnline()
                            }
                        )
                    }
                }

                IconButton(
                    onClick = { showExportDialog = true },
                    modifier = Modifier.tvFocusable(
                        shape = CircleShape,
                        focusedBorderWidth = 2.dp,
                        focusedScale = 1.05f
                    )
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = "Exportar .m3u", tint = Color.White)
                }
                if (state.hiddenCount > 0) {
                    IconButton(
                        onClick = onOpenHidden,
                        modifier = Modifier.tvFocusable(
                            shape = CircleShape,
                            focusedBorderWidth = 2.dp,
                            focusedScale = 1.05f
                        )
                    ) {
                        Icon(Icons.Default.VisibilityOff, contentDescription = "Ocultos", tint = Color.White)
                    }
                }
                IconButton(
                    onClick = onOpenSources,
                    modifier = Modifier.tvFocusable(
                        shape = CircleShape,
                        focusedBorderWidth = 2.dp,
                        focusedScale = 1.05f
                    )
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = "Fontes", tint = Color.White)
                }
            }

            Spacer(Modifier.height(10.dp))

            // === LAYOUT 3 COLUNAS (Categorias | Canais | Preview Ao Vivo) ===
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // --- COLUNA 1: CATEGORIAS ---
                Column(
                    modifier = Modifier
                        .weight(0.24f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF131A33))
                        .padding(8.dp)
                ) {
                    Text(
                        text = "CATEGORIAS",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "__ALL_CAT__") {
                            CategoryRowItem(
                                label = "Todos os canais",
                                selected = state.selectedGroupOriginal == null,
                                onClick = { viewModel.selectGroup(null) }
                            )
                        }
                        items(state.visibleGroups, key = { it.originalName }) { group ->
                            CategoryRowItem(
                                label = group.displayName,
                                selected = state.selectedGroupOriginal == group.originalName,
                                onClick = { viewModel.selectGroup(group.originalName) }
                            )
                        }
                    }
                }

                // --- COLUNA 2: LISTA NUMERADA DE CANAIS ---
                Column(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF283066))
                        .padding(8.dp)
                ) {
                    if (state.visibleChannels.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Nenhum canal disponível aqui.",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            itemsIndexed(state.visibleChannels, key = { _, ch -> ch.id }) { index, channel ->
                                val isSelected = selectedChannel?.id == channel.id
                                NumberedChannelRow(
                                    index = index + 1,
                                    channel = channel,
                                    selected = isSelected,
                                    modifier = if (index == 0) {
                                        Modifier.focusRequester(firstChannelFocusRequester)
                                    } else {
                                        Modifier
                                    },
                                    onFocus = { selectedChannel = channel },
                                    onClick = {
                                        // Um único OK já abre o canal em tela cheia
                                        selectedChannel = channel
                                        onChannelClick(channel)
                                    }
                                )
                            }
                            if (state.canLoadMore) {
                                item(key = "__MORE__") {
                                    LaunchedEffect(state.visibleChannels.size) {
                                        viewModel.loadMore()
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TextButton(onClick = viewModel::loadMore) {
                                            Text("Carregar mais...", color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // --- COLUNA 3: PREVIEW AO VIVO + INFO + AÇÕES ---
                Column(
                    modifier = Modifier
                        .weight(0.40f)
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    val activeChannel = selectedChannel
                    if (activeChannel == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF131A33)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Selecione um canal para visualizar",
                                color = Color(0xFF94A3B8)
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Preview 16:9 com vídeo ao vivo do canal selecionado
                            ChannelLivePreviewBox(
                                channel = activeChannel,
                                loadCandidates = viewModel::getPlaybackCandidates,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f),
                                onExpandFullscreen = { onChannelClick(activeChannel) }
                            )

                            Spacer(Modifier.height(12.dp))

                            Text(
                                text = activeChannel.displayName,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(4.dp))

                            val groupDisplay = activeChannel.customGroup?.takeIf { it.isNotBlank() }
                                ?: state.groupMap[activeChannel.originalGroup]?.displayName
                                ?: activeChannel.originalGroup

                            val statusText = when (activeChannel.healthStatus) {
                                HealthStatus.ONLINE -> "● Online"
                                HealthStatus.OFFLINE -> "● Offline"
                                else -> "● Não verificado"
                            }
                            val statusColor = when (activeChannel.healthStatus) {
                                HealthStatus.ONLINE -> Color(0xFF4ADE80)
                                HealthStatus.OFFLINE -> Color(0xFFF87171)
                                else -> Color(0xFF94A3B8)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = groupDisplay,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = statusText,
                                    color = statusColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Spacer(Modifier.height(14.dp))

                            // Botões de ação grandes para controle remoto
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onChannelClick(activeChannel) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .tvFocusable(
                                            shape = RoundedCornerShape(10.dp),
                                            focusedBorderWidth = 2.dp
                                        ),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
                                ) {
                                    Icon(Icons.Default.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Tela Cheia", maxLines = 1)
                                }

                                OutlinedButton(
                                    onClick = { viewModel.toggleFavorite(activeChannel) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .tvFocusable(
                                            shape = RoundedCornerShape(10.dp),
                                            focusedBorderWidth = 2.dp
                                        )
                                ) {
                                    Icon(
                                        imageVector = if (activeChannel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (activeChannel.isFavorite) Color(0xFFF472B6) else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (activeChannel.isFavorite) "Favorito" else "Favoritar",
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    channelToRename?.let { ch ->
        RenameDialog(
            title = "Renomear canal",
            currentName = ch.displayName,
            originalName = ch.originalName,
            onDismiss = { channelToRename = null },
            onConfirm = { newName ->
                viewModel.renameChannel(ch, newName)
                channelToRename = null
            }
        )
    }

    groupForOptions?.let { grp ->
        GroupOptionsDialog(
            groupDisplayName = grp.displayName,
            onDismiss = { groupForOptions = null },
            onRename = {
                groupForOptions = null
                groupToRename = grp
            },
            onHide = {
                viewModel.hideGroup(grp)
                groupForOptions = null
            }
        )
    }

    groupToRename?.let { grp ->
        RenameDialog(
            title = "Renomear grupo",
            currentName = grp.displayName,
            originalName = grp.originalName,
            onDismiss = { groupToRename = null },
            onConfirm = { newName ->
                viewModel.renameGroup(grp, newName)
                groupToRename = null
            }
        )
    }

    if (showExportDialog) {
        ExportChoiceDialog(
            activeCount = state.totalActiveCount,
            favoritesCount = state.favoritesCount,
            onDismiss = { showExportDialog = false },
            onExportAllActive = {
                showExportDialog = false
                pendingExportFavoritesOnly = false
                exportLauncher.launch("livreiptv_ativos.m3u")
            },
            onExportFavorites = {
                showExportDialog = false
                pendingExportFavoritesOnly = true
                exportLauncher.launch("livreiptv_favoritos.m3u")
            }
        )
    }
}

private fun matchesCurrentFilter(channel: ChannelEntity, state: HomeUiState): Boolean {
    val tabMatches = when (state.selectedTab) {
        HomeTab.LIVE -> channel.contentType == com.livreiptv.app.data.local.ChannelContentType.LIVE
        HomeTab.MOVIES -> channel.contentType == com.livreiptv.app.data.local.ChannelContentType.MOVIE
        HomeTab.SERIES -> channel.contentType == com.livreiptv.app.data.local.ChannelContentType.SERIES
        HomeTab.FAVORITES -> channel.isFavorite
    }
    if (!tabMatches) return false
    val groupFilter = state.selectedGroupOriginal
    if (groupFilter != null && channel.originalGroup != groupFilter) return false
    val query = state.searchQuery.trim()
    if (query.isNotEmpty()) {
        val inName = channel.displayName.contains(query, ignoreCase = true) ||
            channel.originalName.contains(query, ignoreCase = true)
        val inGroup = channel.originalGroup.contains(query, ignoreCase = true)
        if (!inName && !inGroup) return false
    }
    return true
}

@Composable
private fun TopSectionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFF4F55A5) else Color(0xFF1A2240))
            .tvFocusable(
                shape = RoundedCornerShape(10.dp),
                focusedBorderWidth = 2.dp,
                focusedScale = 1.03f,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun CategoryRowItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF4F55A5) else Color(0xFF1D2545))
            .tvFocusable(
                shape = RoundedCornerShape(8.dp),
                focusedBorderWidth = 2.dp,
                focusedScale = 1.02f,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NumberedChannelRow(
    index: Int,
    channel: ChannelEntity,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val highlight = selected || isFocused

    val qualityBadge = when (channel.qualityRank) {
        ChannelQuality.RANK_FHD -> "FHD"
        ChannelQuality.RANK_4K -> "4K"
        ChannelQuality.RANK_HD -> "HD"
        else -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlight) Color.White else Color.Transparent)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) Color(0xFF38BDF8) else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = String.format(Locale.getDefault(), "%02d", index),
            color = if (highlight) Color(0xFF1E293B) else Color(0xFFCBD5E1),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(28.dp)
        )
        Text(
            text = channel.displayName,
            color = if (highlight) Color(0xFF0F172A) else Color.White,
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (qualityBadge != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = qualityBadge,
                color = if (highlight) Color(0xFF0284C7) else Color(0xFF38BDF8),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (channel.isFavorite) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = if (highlight) Color(0xFF4F55A5) else Color(0xFFF472B6),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ChannelLivePreviewBox(
    channel: ChannelEntity,
    loadCandidates: suspend (Long) -> List<ChannelEntity>,
    modifier: Modifier = Modifier,
    onExpandFullscreen: () -> Unit
) {
    val context = LocalContext.current

    // Preview com fallback automático entre fontes alternativas do mesmo canal
    var candidateUrls by remember(channel.id, channel.streamUrl) {
        mutableStateOf(listOf(channel.streamUrl))
    }
    var urlIndex by remember(channel.id, channel.streamUrl) { mutableIntStateOf(0) }

    LaunchedEffect(channel.id, channel.streamUrl) {
        val loaded = runCatching { loadCandidates(channel.id) }.getOrNull().orEmpty()
        val urls = loaded.map { it.streamUrl }.filter { it.isNotBlank() }.distinct()
        if (urls.isEmpty()) return@LaunchedEffect
        // Usa a ordem de melhor reproducao calculada pelo repositorio
        val ordered = if (urls.contains(channel.streamUrl)) {
            urls
        } else {
            listOf(channel.streamUrl) + urls
        }
        candidateUrls = ordered
    }

    val activeUrl = candidateUrls.getOrElse(urlIndex) { channel.streamUrl }
    var isBuffering by remember(activeUrl) { mutableStateOf(true) }
    var hasError by remember(activeUrl) { mutableStateOf(false) }

    val latestUrls by rememberUpdatedState(candidateUrls)
    val latestIndex by rememberUpdatedState(urlIndex)

    val previewPlayer = remember(activeUrl) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(NetworkClient.PLAYER_USER_AGENT)
            .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(10_000)
            .setAllowCrossProtocolRedirects(true)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(activeUrl))
                playWhenReady = true
                prepare()
            }
    }

    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) hasError = false
            }

            override fun onPlayerError(error: PlaybackException) {
                val nextIndex = latestIndex + 1
                if (nextIndex < latestUrls.size) {
                    isBuffering = true
                    hasError = false
                    urlIndex = nextIndex
                } else {
                    isBuffering = false
                    hasError = true
                }
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .tvFocusable(
                shape = RoundedCornerShape(14.dp),
                focusedBorderWidth = 3.dp,
                focusedScale = 1.02f,
                onClick = onExpandFullscreen
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!hasError) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = previewPlayer
                        useController = false
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                update = { it.player = previewPlayer }
            )
        } else if (channel.logoUrl.isNotBlank()) {
            AsyncImage(
                model = channel.logoUrl,
                contentDescription = channel.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Default.LiveTv,
                contentDescription = null,
                tint = Color(0xFF475569),
                modifier = Modifier.size(48.dp)
            )
        }

        if (isBuffering && !hasError) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.size(30.dp),
                strokeWidth = 2.5.dp
            )
        }

        // Botão de play/expandir discreto sobre o preview
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Assistir em tela cheia",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
