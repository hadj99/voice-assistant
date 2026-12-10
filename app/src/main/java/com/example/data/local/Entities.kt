package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "command_history")
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long = System.currentTimeMillis(),
    val rawTranscript: String,
    val normalizedCommand: String,
    val matchedIntent: String,
    val status: String,
    val replyText: String
)

@Entity(tableName = "alias_rules")
data class AliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phrase: String,
    val replacement: String,
    val category: String,
    val isBuiltIn: Boolean = false
)
