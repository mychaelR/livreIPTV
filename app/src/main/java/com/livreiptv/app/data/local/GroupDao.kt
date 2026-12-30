package com.livreiptv.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups ORDER BY COALESCE(NULLIF(customName, ''), originalName) COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups WHERE isHidden = 1 ORDER BY COALESCE(NULLIF(customName, ''), originalName) COLLATE NOCASE ASC")
    fun observeHidden(): Flow<List<GroupEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(groups: List<GroupEntity>)

    @Query("UPDATE groups SET customName = :customName WHERE originalName = :originalName")
    suspend fun rename(originalName: String, customName: String?)

    @Query("UPDATE groups SET isHidden = :hidden WHERE originalName = :originalName")
    suspend fun setHidden(originalName: String, hidden: Boolean)
}
