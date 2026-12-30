package com.livreiptv.app.ui.screens.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livreiptv.app.ui.components.tvFocusable
import com.livreiptv.app.ui.screens.home.HomeTab
import com.livreiptv.app.ui.screens.home.HomeViewModel
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    viewModel: HomeViewModel,
    onOpenTab: (HomeTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenHidden: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val healthProgress by viewModel.healthProgress.collectAsStateWithLifecycle()
    val firstFocusRequester = remember { FocusRequester() }
    var currentTime by remember { mutableStateOf(formatClock()) }
    var currentDate by remember { mutableStateOf(formatDate()) }

    val numberFormat = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }
    val hasChannels = state.totalActiveCount > 0 || state.hiddenCount > 0

    // Mantém o foco inicial válido mesmo quando os canais terminam de carregar do banco
    LaunchedEffect(hasChannels) {
        repeat(5) {
            if (runCatching { firstFocusRequester.requestFocus() }.isSuccess) {
                return@LaunchedEffect
            }
            delay(60)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            currentTime = formatClock()
            currentDate = formatDate()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF141E38), Color(0xFF090D1A)),
                    radius = 1200f
                )
            )
    ) {
        val isWide = maxWidth >= 680.dp
        val horizontalPadding = if (isWide) 32.dp else 18.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = if (isWide) 22.dp else 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // === TOP BAR ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF0EA5E9), Color(0xFF8B5CF6))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "livreIPTV",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (isWide) {
                            Text(
                                text = "Modo TV",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Search Pill (abre busca rápida)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .tvFocusable(
                            shape = RoundedCornerShape(22.dp),
                            focusedScale = 1.015f,
                            focusedBorderWidth = 2.dp,
                            onClick = onOpenSearch
                        ),
                    color = Color(0xFF161F36)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Buscar",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (isWide) "Buscar canais, filmes ou séries..." else "Buscar...",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isWide) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = currentTime,
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = currentDate,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF161F36))
                        .tvFocusable(
                            shape = CircleShape,
                            focusedBorderWidth = 2.dp,
                            onClick = onOpenSources
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Fontes e configurações",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.height(if (isWide) 28.dp else 22.dp))

            // === CONTEÚDO PRINCIPAL ===
            if (!hasChannels) {
                // Estado vazio amigável para TV: botão grande focado
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isWide) 260.dp else 240.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0284C7), Color(0xFF4F46E5))
                            )
                        )
                        .focusRequester(firstFocusRequester)
                        .tvFocusable(
                            shape = RoundedCornerShape(22.dp),
                            onClick = onOpenSources
                        )
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Importar Lista M3U",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Pressione OK para adicionar um repositório GitHub, link direto ou arquivo local",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                // 3 Hero Cards (TV ao Vivo, Filmes, Séries)
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        HeroCategoryCard(
                            title = "TV ao Vivo",
                            subtitle = "${numberFormat.format(state.liveCount)} canais",
                            badge = "AO VIVO",
                            icon = Icons.Default.LiveTv,
                            gradientColors = listOf(Color(0xFF0284C7), Color(0xFF06B6D4)),
                            modifier = Modifier
                                .weight(1f)
                                .height(205.dp)
                                .focusRequester(firstFocusRequester),
                            onClick = { onOpenTab(HomeTab.LIVE) }
                        )
                        HeroCategoryCard(
                            title = "Filmes",
                            subtitle = "${numberFormat.format(state.moviesCount)} filmes",
                            badge = null,
                            icon = Icons.Default.Movie,
                            gradientColors = listOf(Color(0xFFE11D48), Color(0xFFF97316)),
                            modifier = Modifier
                                .weight(1f)
                                .height(205.dp),
                            onClick = { onOpenTab(HomeTab.MOVIES) }
                        )
                        HeroCategoryCard(
                            title = "Séries",
                            subtitle = "${numberFormat.format(state.seriesCount)} séries",
                            badge = null,
                            icon = Icons.Default.VideoLibrary,
                            gradientColors = listOf(Color(0xFF6D28D9), Color(0xFF4F46E5)),
                            modifier = Modifier
                                .weight(1f)
                                .height(205.dp),
                            onClick = { onOpenTab(HomeTab.SERIES) }
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HeroCategoryCard(
                            title = "TV ao Vivo",
                            subtitle = "${numberFormat.format(state.liveCount)} canais",
                            badge = "AO VIVO",
                            icon = Icons.Default.LiveTv,
                            gradientColors = listOf(Color(0xFF0284C7), Color(0xFF06B6D4)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .focusRequester(firstFocusRequester),
                            onClick = { onOpenTab(HomeTab.LIVE) }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HeroCategoryCard(
                                title = "Filmes",
                                subtitle = "${numberFormat.format(state.moviesCount)} títulos",
                                badge = null,
                                icon = Icons.Default.Movie,
                                gradientColors = listOf(Color(0xFFE11D48), Color(0xFFF97316)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(145.dp),
                                onClick = { onOpenTab(HomeTab.MOVIES) }
                            )
                            HeroCategoryCard(
                                title = "Séries",
                                subtitle = "${numberFormat.format(state.seriesCount)} títulos",
                                badge = null,
                                icon = Icons.Default.VideoLibrary,
                                gradientColors = listOf(Color(0xFF6D28D9), Color(0xFF4F46E5)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(145.dp),
                                onClick = { onOpenTab(HomeTab.SERIES) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                // === QUICK ACTIONS ROW ===
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QuickActionCard(
                        label = "Favoritos",
                        subtitle = "${numberFormat.format(state.favoritesCount)} salvos",
                        icon = Icons.Default.Favorite,
                        iconTint = Color(0xFFF472B6),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenTab(HomeTab.FAVORITES) }
                    )
                    QuickActionCard(
                        label = "Fontes & Sync",
                        subtitle = "GitHub / M3U",
                        icon = Icons.Default.CloudDownload,
                        iconTint = Color(0xFF38BDF8),
                        modifier = Modifier.weight(1f),
                        onClick = onOpenSources
                    )
                    if (isWide || state.hiddenCount > 0) {
                        QuickActionCard(
                            label = if (healthProgress.isRunning) "Parar Scan" else "Verificar Links",
                            subtitle = if (healthProgress.isRunning) {
                                "${healthProgress.checked}/${healthProgress.total}"
                            } else {
                                "${state.offlineCount} offline"
                            },
                            icon = Icons.Default.NetworkCheck,
                            iconTint = Color(0xFF4ADE80),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (healthProgress.isRunning) viewModel.cancelHealthCheck()
                                else viewModel.startBatchHealthCheck(500)
                            }
                        )
                    }
                    if (state.hiddenCount > 0) {
                        QuickActionCard(
                            label = "Ocultos",
                            subtitle = "${state.hiddenCount} itens",
                            icon = Icons.Default.VisibilityOff,
                            iconTint = Color(0xFF94A3B8),
                            modifier = Modifier.weight(1f),
                            onClick = onOpenHidden
                        )
                    }
                }

                if (healthProgress.isRunning) {
                    Spacer(Modifier.height(14.dp))
                    val ratio = if (healthProgress.total > 0) {
                        healthProgress.checked.toFloat() / healthProgress.total.toFloat()
                    } else 0f
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF131B2E))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Verificando disponibilidade em background: ${healthProgress.checked}/${healthProgress.total} (✓ ${healthProgress.online} online · ✕ ${healthProgress.offline} offline)",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // === RODAPÉ TV ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (state.totalActiveCount > 0) {
                        "${numberFormat.format(state.totalAvailableCount)} disponíveis • Só melhor qualidade (FHD)"
                    } else {
                        "livreIPTV • Pronto para TV Box e Android TV"
                    },
                    color = Color(0xFF64748B),
                    fontSize = 12.sp
                )
                if (isWide) {
                    Text(
                        text = "Use as setas para navegar  •  OK para abrir",
                        color = Color(0xFF64748B),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCategoryCard(
    title: String,
    subtitle: String,
    badge: String?,
    icon: ImageVector,
    gradientColors: List<Color>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1f,
        animationSpec = tween(130),
        label = "hero_scale"
    )

    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(gradientColors))
            .onFocusChanged { isFocused = it.isFocused }
            .border(
                width = if (isFocused) 3.5.dp else 0.dp,
                color = if (isFocused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(20.dp)
    ) {
        if (badge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF10B981))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "● $badge",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = Color.White,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }

        if (isFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(64.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun QuickActionCard(
    label: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF131B2E))
            .tvFocusable(
                shape = RoundedCornerShape(14.dp),
                focusedBorderWidth = 2.5.dp,
                focusedScale = 1.03f,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun formatDate(): String =
    SimpleDateFormat("EEE, dd MMM", Locale("pt", "BR")).format(Date())
