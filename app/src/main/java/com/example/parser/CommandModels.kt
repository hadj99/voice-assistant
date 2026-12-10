package com.example.parser

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GrammarConfig(
    val version: Int = 1,
    @Json(name = "wake_phrases") val wakePhrases: List<String> = listOf("hey pilot", "ok pilot", "voice pilot"),
    @Json(name = "filler_words") val fillerWords: List<String> = emptyList(),
    val commands: List<CommandSpec> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CommandSpec(
    val id: String,
    val category: String,
    val description: String,
    val patterns: List<String>,
    val requiresConfirmation: Boolean = false,
    val example: String = ""
)

enum class SlotType(val key: String) {
    APP_NAME("app_name"),
    CONTACT_NAME("contact_name"),
    PHONE_NUMBER("phone_number"),
    MESSAGE_TEXT("message_text"),
    COMMENT_TEXT("comment_text"),
    DIRECTION("direction"),
    AMOUNT("amount"),
    DURATION("duration"),
    QUERY("query"),
    MEDIA_ACTION("media_action");

    companion object {
        fun fromKey(key: String): SlotType? = entries.firstOrNull { it.key == key }
    }
}

data class AppTarget(
    val label: String,
    val packageName: String
)

data class ContactTarget(
    val name: String,
    val phoneNumber: String
)

enum class AliasCategory {
    COMMAND,
    APP,
    CONTACT
}

data class AliasRule(
    val id: Long = 0,
    val phrase: String,
    val replacement: String,
    val category: AliasCategory,
    val isBuiltIn: Boolean = false
)

enum class GlobalControlAction {
    STOP_CANCEL,
    CONFIRM_YES
}

data class ResolvedCandidate(
    val displayName: String,
    val value: String,
    val similarity: Double
)

data class ParsedStep(
    val intentId: String,
    val category: String,
    val rawSegment: String,
    val normalizedSegment: String,
    val slots: Map<SlotType, String>,
    val requiresConfirmation: Boolean,
    val resolvedApp: AppTarget? = null,
    val resolvedContact: ContactTarget? = null
)

data class PendingAction(
    val step: ParsedStep,
    val remainingSteps: List<ParsedStep> = emptyList(),
    val summaryPrompt: String,
    val exactDraftText: String? = null,
    val targetLabel: String? = null
)

data class DisambiguationPrompt(
    val question: String,
    val slotType: SlotType,
    val suggestedLabel: String,
    val suggestedValue: String,
    val step: ParsedStep,
    val remainingSteps: List<ParsedStep> = emptyList()
)

data class SessionContext(
    val activeAppPackage: String? = null,
    val activeAppName: String? = null,
    val lastTargetContact: String? = null,
    val lastDraftText: String? = null,
    val lastIntentId: String? = null,
    val pendingConfirmation: PendingAction? = null,
    val pendingDisambiguation: DisambiguationPrompt? = null
)

sealed interface ParseResult {
    data class GlobalControl(val action: GlobalControlAction, val rawText: String) : ParseResult
    data class MatchedChain(val steps: List<ParsedStep>) : ParseResult
    data class NeedsDisambiguation(val prompt: DisambiguationPrompt) : ParseResult
    data class WakePhraseMissing(val rawText: String) : ParseResult
    data class Unmatched(val normalizedText: String, val reason: String) : ParseResult
    data class Error(val message: String) : ParseResult
}
