package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CommandHistoryDao {
    @Query("SELECT * FROM command_history ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<CommandHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: CommandHistoryEntity)

    @Query("DELETE FROM command_history")
    suspend fun clearAll()
}

@Dao
interface AliasDao {
    @Query("SELECT * FROM alias_rules ORDER BY category ASC, phrase ASC")
    fun observeAll(): Flow<List<AliasEntity>>

    @Query("SELECT COUNT(*) FROM alias_rules")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alias: AliasEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(aliases: List<AliasEntity>)

    @Update
    suspend fun update(alias: AliasEntity)

    @Query("DELETE FROM alias_rules WHERE id = :id")
    suspend fun deleteById(id: Long)
}
