package com.livreiptv.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "playlist_sources")
data class PlaylistSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val type: String, // GITHUB_REPO, DIRECT_URL, LOCAL_FILE
    val lastSyncedAt: Long = 0L,
    val channelCount: Int = 0
)
