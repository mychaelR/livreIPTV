package com.livreiptv.app.ui.screens.hidden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livreiptv.app.ui.components.tvFocusable
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HiddenScreen(
    viewModel: HiddenViewModel,
    onBack: () -> Unit
) {
    val hiddenGroups by viewModel.hiddenGroups.collectAsStateWithLifecycle()
    val hiddenChannels by viewModel.hiddenChannels.collectAsStateWithLifecycle()
    val firstActionFocusRequester = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    LaunchedEffect(hiddenGroups.size, hiddenChannels.size) {
        if (initialFocusDone) return@LaunchedEffect
        if (hiddenGroups.isEmpty() && hiddenChannels.isEmpty()) return@LaunchedEffect
        repeat(5) {
            if (runCatching { firstActionFocusRequester.requestFocus() }.isSuccess) {
                initialFocusDone = true
                return@LaunchedEffect
            }
            delay(60)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ocultos") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.tvFocusable(
                            shape = CircleShape,
                            focusedBorderWidth = 2.dp,
                            focusedScale = 1.05f
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        if (hiddenGroups.isEmpty() && hiddenChannels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Nenhum canal ou grupo oculto.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hiddenGroups.isNotEmpty()) {
                    item {
                        Text(
                            text = "Grupos ocultos (${hiddenGroups.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(hiddenGroups, key = { "g_${it.originalName}" }) { group ->
                        HiddenRow(
                            title = group.displayName,
                            subtitle = if (group.displayName != group.originalName) "Original: ${group.originalName}" else "Grupo inteiro",
                            buttonModifier = if (group == hiddenGroups.first()) {
                                Modifier.focusRequester(firstActionFocusRequester)
                            } else {
                                Modifier
                            },
                            onUnhide = { viewModel.unhideGroup(group.originalName) }
                        )
                    }
                }

                if (hiddenChannels.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Canais ocultos (${hiddenChannels.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(hiddenChannels, key = { "c_${it.id}" }) { channel ->
                        HiddenRow(
                            title = channel.displayName,
                            subtitle = channel.displayGroup,
                            buttonModifier = if (hiddenGroups.isEmpty() && channel == hiddenChannels.first()) {
                                Modifier.focusRequester(firstActionFocusRequester)
                            } else {
                                Modifier
                            },
                            onUnhide = { viewModel.unhideChannel(channel.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenRow(
    title: String,
    subtitle: String,
    buttonModifier: Modifier = Modifier,
    onUnhide: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onUnhide,
                modifier = buttonModifier.tvFocusable(
                    shape = RoundedCornerShape(10.dp),
                    focusedBorderWidth = 2.dp,
                    focusedScale = 1.04f
                )
            ) {
                Icon(Icons.Default.Visibility, contentDescription = null)
                Text(" Mostrar")
            }
        }
    }
}
