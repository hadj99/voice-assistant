package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CommandHistoryEntity::class, AliasEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VoicePilotDatabase : RoomDatabase() {
    abstract fun commandHistoryDao(): CommandHistoryDao
    abstract fun aliasDao(): AliasDao

    companion object {
        @Volatile
        private var INSTANCE: VoicePilotDatabase? = null

        fun getInstance(context: Context): VoicePilotDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VoicePilotDatabase::class.java,
                    "voicepilot_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
