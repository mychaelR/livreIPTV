package com.livreiptv.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM playlist_sources ORDER BY id ASC")
    fun observeAll(): Flow<List<PlaylistSourceEntity>>

    @Query("SELECT * FROM playlist_sources WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): PlaylistSourceEntity?

    @Query("SELECT * FROM playlist_sources WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PlaylistSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: PlaylistSourceEntity): Long

    @Update
    suspend fun update(source: PlaylistSourceEntity)

    @Query("UPDATE playlist_sources SET lastSyncedAt = :timestamp, channelCount = :count WHERE id = :id")
    suspend fun updateSyncMeta(id: Long, timestamp: Long, count: Int)

    @Query("DELETE FROM playlist_sources WHERE id = :id")
    suspend fun deleteById(id: Long)
}
