package com.livreiptv.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livreiptv.app.data.local.GroupEntity

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupChipsRow(
    groups: List<GroupEntity>,
    selectedGroupOriginal: String?,
    onSelectGroup: (String?) -> Unit,
    onGroupLongPress: (GroupEntity) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "__ALL__") {
            FilterChip(
                selected = selectedGroupOriginal == null,
                onClick = { onSelectGroup(null) },
                label = { Text("Todos") }
            )
        }

        items(groups, key = { it.originalName }) { group ->
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        onClick = { onSelectGroup(group.originalName) },
                        onLongClick = { onGroupLongPress(group) }
                    )
            ) {
                FilterChip(
                    selected = selectedGroupOriginal == group.originalName,
                    onClick = { onSelectGroup(group.originalName) },
                    label = {
                        Text(
                            text = group.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}
