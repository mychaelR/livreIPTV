package com.livreiptv.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.livreiptv.app.data.parser.GroupNameFormatter

@Database(
    entities = [
        PlaylistSourceEntity::class,
        ChannelEntity::class,
        GroupEntity::class,
        HealthCheckEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun channelDao(): ChannelDao
    abstract fun groupDao(): GroupDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN contentType INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_contentType ON channels(contentType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_healthStatus ON channels(healthStatus)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN qualityRank INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE channels ADD COLUMN normalizedBaseName TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_channels_originalGroup_normalizedBaseName_qualityRank " +
                        "ON channels(originalGroup, normalizedBaseName, qualityRank)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_channels_contentType_normalizedBaseName " +
                        "ON channels(contentType, normalizedBaseName)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_channels_lastCheckedAt " +
                        "ON channels(lastCheckedAt)"
                )

                normalizeExistingGroups(db)
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN playbackScore INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE channels ADD COLUMN playbackSuccesses INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE channels ADD COLUMN playbackFailures INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE channels ADD COLUMN playbackStalls INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE channels ADD COLUMN lastStartupMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS health_checks (" +
                        "channelId INTEGER NOT NULL, " +
                        "lastCheckedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(channelId))"
                )
                normalizeExistingGroups(db)
            }
        }

        /**
         * Normaliza grupos ja salvos e mescla categorias duplicadas:
         * "Canal aberto > Globo HD" -> "Globo", "Abertos HD" -> "Abertos".
         */
        private fun normalizeExistingGroups(db: SupportSQLiteDatabase) {
            val legacyGroups = mutableListOf<Triple<String, String?, Int>>()
            db.query("SELECT originalName, customName, isHidden FROM groups").use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: continue
                    val customName = if (cursor.isNull(1)) null else cursor.getString(1)
                    legacyGroups.add(Triple(name, customName, cursor.getInt(2)))
                }
            }
            for ((raw, custom, hidden) in legacyGroups) {
                val leaf = GroupNameFormatter.leafName(raw)
                if (leaf == raw) continue
                db.execSQL(
                    "UPDATE channels SET originalGroup = ? WHERE originalGroup = ?",
                    arrayOf(leaf, raw)
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO groups (originalName, customName, isHidden) VALUES (?, ?, ?)",
                    arrayOf(leaf, custom, hidden)
                )
                // Mantem o estado do grupo canonico ja existente (nao deixa um alias
                // antigo ocultar uma categoria inteira apos a unificacao).
                db.execSQL(
                    "UPDATE groups SET customName = COALESCE(customName, ?) WHERE originalName = ?",
                    arrayOf(custom, leaf)
                )
                db.execSQL("DELETE FROM groups WHERE originalName = ?", arrayOf(raw))
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "livre_iptv.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
