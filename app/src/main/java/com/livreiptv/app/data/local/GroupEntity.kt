package com.livreiptv.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.livreiptv.app.data.parser.GroupNameFormatter

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val originalName: String,
    val customName: String? = null,
    val isHidden: Boolean = false
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() } ?: GroupNameFormatter.leafName(originalName)
}
