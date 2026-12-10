package com.example.data.local

import android.content.Context
import com.example.parser.AliasCategory
import com.example.parser.AliasRule
import com.example.parser.GrammarConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GrammarRepository(
    private val context: Context,
    private val aliasDao: AliasDao,
    private val historyDao: CommandHistoryDao
) {
    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    val grammarConfig: GrammarConfig by lazy {
        val json = context.assets.open("commands.json").bufferedReader().use { it.readText() }
        moshi.adapter(GrammarConfig::class.java).fromJson(json) ?: GrammarConfig()
    }

    val aliasesFlow: Flow<List<AliasRule>> = aliasDao.observeAll().map { entities ->
        entities.map { entity ->
            AliasRule(
                id = entity.id,
                phrase = entity.phrase,
                replacement = entity.replacement,
                category = runCatching { AliasCategory.valueOf(entity.category) }
                    .getOrDefault(AliasCategory.COMMAND),
                isBuiltIn = entity.isBuiltIn
            )
        }
    }

    val historyFlow: Flow<List<CommandHistoryEntity>> = historyDao.observeRecent()

    suspend fun seedStarterAliasesIfEmpty() {
        if (aliasDao.count() > 0) return
        val starterAliases = listOf(
            AliasEntity(phrase = "ig", replacement = "Instagram", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "insta", replacement = "Instagram", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "tt", replacement = "TikTok", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "yt", replacement = "YouTube", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "wa", replacement = "WhatsApp", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "tg", replacement = "Telegram", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "notes", replacement = "Keep Notes", category = AliasCategory.APP.name, isBuiltIn = true),
            AliasEntity(phrase = "skip", replacement = "next", category = AliasCategory.COMMAND.name, isBuiltIn = true),
            AliasEntity(phrase = "turn it up", replacement = "volume up", category = AliasCategory.COMMAND.name, isBuiltIn = true),
            AliasEntity(phrase = "turn it down", replacement = "volume down", category = AliasCategory.COMMAND.name, isBuiltIn = true),
            AliasEntity(phrase = "shut up", replacement = "stop", category = AliasCategory.COMMAND.name, isBuiltIn = true),
            AliasEntity(phrase = "mother", replacement = "Mom", category = AliasCategory.CONTACT.name, isBuiltIn = true)
        )
        aliasDao.insertAll(starterAliases)
    }

    suspend fun addOrUpdateAlias(alias: AliasRule) {
        val entity = AliasEntity(
            id = alias.id,
            phrase = alias.phrase.lowercase().trim(),
            replacement = alias.replacement.trim(),
            category = alias.category.name,
            isBuiltIn = alias.isBuiltIn
        )
        if (alias.id == 0L) aliasDao.insert(entity) else aliasDao.update(entity)
    }

    suspend fun deleteAlias(id: Long) {
        aliasDao.deleteById(id)
    }

    suspend fun recordHistory(
        rawTranscript: String,
        normalizedCommand: String,
        matchedIntent: String,
        status: String,
        replyText: String
    ) {
        historyDao.insert(
            CommandHistoryEntity(
                rawTranscript = rawTranscript,
                normalizedCommand = normalizedCommand,
                matchedIntent = matchedIntent,
                status = status,
                replyText = replyText
            )
        )
    }

    suspend fun clearHistory() {
        historyDao.clearAll()
    }
}
