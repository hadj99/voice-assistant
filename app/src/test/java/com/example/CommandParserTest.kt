package com.example

import com.example.parser.AliasCategory
import com.example.parser.AliasRule
import com.example.parser.AppTarget
import com.example.parser.CommandParser
import com.example.parser.ContactTarget
import com.example.parser.GlobalControlAction
import com.example.parser.GrammarConfig
import com.example.parser.ParseResult
import com.example.parser.PendingAction
import com.example.parser.SessionContext
import com.example.parser.SlotType
import com.example.safety.SensitiveDataRedactor
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class CommandParserTest {

    private lateinit var grammar: GrammarConfig
    private lateinit var parser: CommandParser

    private val sampleApps = listOf(
        AppTarget("Spotify", "com.spotify.music"),
        AppTarget("Instagram", "com.instagram.android"),
        AppTarget("TikTok", "com.zhiliaoapp.musically"),
        AppTarget("Keep Notes", "com.google.android.keep"),
        AppTarget("YouTube", "com.google.android.youtube")
    )
    private val sampleContacts = listOf(
        ContactTarget("John", "555-0101"),
        ContactTarget("Mom", "555-0102"),
        ContactTarget("Alex Rivera", "555-0103")
    )
    private val sampleAliases = listOf(
        AliasRule(1, "yt", "YouTube", AliasCategory.APP),
        AliasRule(2, "notes", "Keep Notes", AliasCategory.APP),
        AliasRule(3, "skip", "next", AliasCategory.COMMAND)
    )

    @Before
    fun setup() {
        val candidates = listOf(
            File("src/main/assets/commands.json"),
            File("app/src/main/assets/commands.json")
        )
        val jsonFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate commands.json from ${File(".").absolutePath}")
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        grammar = moshi.adapter(GrammarConfig::class.java).fromJson(jsonFile.readText())
            ?: error("Failed to parse commands.json")
        parser = CommandParser(grammar)
    }

    @Test
    fun `starter commands json has at least 40 commands`() {
        assertTrue(
            "Expected >= 40 starter commands, got ${grammar.commands.size}",
            grammar.commands.size >= 40
        )
    }

    @Test
    fun `normalizes filler words and matches open app`() {
        val res = parser.parse(
            "Hey please can you open Spotify!",
            installedApps = sampleApps
        ) as ParseResult.MatchedChain
        assertEquals(1, res.steps.size)
        assertEquals("open_app", res.steps[0].intentId)
        assertEquals("com.spotify.music", res.steps[0].resolvedApp?.packageName)
    }

    @Test
    fun `parses scroll down twice with direction and amount`() {
        val res = parser.parse("scroll down twice") as ParseResult.MatchedChain
        val step = res.steps[0]
        assertEquals("scroll_amount", step.intentId)
        assertEquals("down", step.slots[SlotType.DIRECTION])
        assertEquals("2", step.slots[SlotType.AMOUNT])
    }

    @Test
    fun `parses text John I'm late and requires confirmation`() {
        val res = parser.parse(
            "text John I'm late",
            contacts = sampleContacts
        ) as ParseResult.MatchedChain
        val step = res.steps[0]
        assertEquals("send_sms", step.intentId)
        assertEquals("John", step.slots[SlotType.CONTACT_NAME])
        assertEquals("I'm late", step.slots[SlotType.MESSAGE_TEXT])
        assertTrue(step.requiresConfirmation)
    }

    @Test
    fun `call Mom requires confirmation while call now Mom does not`() {
        val confirmCall = parser.parse("call Mom", contacts = sampleContacts) as ParseResult.MatchedChain
        assertTrue(confirmCall.steps[0].requiresConfirmation)

        val immediateCall = parser.parse("call now Mom", contacts = sampleContacts) as ParseResult.MatchedChain
        assertFalse(immediateCall.steps[0].requiresConfirmation)
    }

    @Test
    fun `parses set a timer for 10 minutes into 600 seconds`() {
        val res = parser.parse("set a timer for 10 minutes") as ParseResult.MatchedChain
        assertEquals("set_timer", res.steps[0].intentId)
        assertEquals("600", res.steps[0].slots[SlotType.DURATION])
    }

    @Test
    fun `parses comment nice setup with confirmation`() {
        val res = parser.parse("comment nice setup") as ParseResult.MatchedChain
        assertEquals("social_draft_comment", res.steps[0].intentId)
        assertEquals("nice setup", res.steps[0].slots[SlotType.COMMENT_TEXT])
        assertTrue(res.steps[0].requiresConfirmation)
    }

    @Test
    fun `parses type this in Notes using app alias`() {
        val res = parser.parse(
            "type this in Notes",
            aliases = sampleAliases,
            installedApps = sampleApps
        ) as ParseResult.MatchedChain
        assertEquals("type_in_app", res.steps[0].intentId)
        assertEquals("this", res.steps[0].slots[SlotType.MESSAGE_TEXT])
        assertEquals("com.google.android.keep", res.steps[0].resolvedApp?.packageName)
    }

    @Test
    fun `supports explicit chaining up to 3 steps and rejects 4`() {
        val three = parser.parse(
            "open Instagram then search john and then open latest post",
            installedApps = sampleApps
        ) as ParseResult.MatchedChain
        assertEquals(3, three.steps.size)
        assertEquals("open_app", three.steps[0].intentId)
        assertEquals("contextual_search", three.steps[1].intentId)
        assertEquals("ig_open_latest_post", three.steps[2].intentId)

        val four = parser.parse(
            "open Spotify then play then next then pause",
            installedApps = sampleApps
        )
        assertTrue(four is ParseResult.Error)
    }

    @Test
    fun `fuzzy matching asks Did you mean X on low confidence`() {
        val res = parser.parse("open Spotf", installedApps = sampleApps)
        assertTrue("Expected NeedsDisambiguation, got $res", res is ParseResult.NeedsDisambiguation)
        val prompt = (res as ParseResult.NeedsDisambiguation).prompt
        assertEquals("Did you mean Spotify?", prompt.question)
    }

    @Test
    fun `wake phrase gates background commands unless confirming`() {
        val blocked = parser.parse(
            "open Spotify",
            installedApps = sampleApps,
            requireWakePhrase = true
        )
        assertTrue(blocked is ParseResult.WakePhraseMissing)

        val allowed = parser.parse(
            "hey pilot open Spotify",
            installedApps = sampleApps,
            requireWakePhrase = true
        )
        assertTrue(allowed is ParseResult.MatchedChain)

        val pendingStep = (allowed as ParseResult.MatchedChain).steps[0]
        val confirmingCtx = SessionContext(
            pendingConfirmation = PendingAction(pendingStep, emptyList(), "Confirm?")
        )
        val confirmed = parser.parse(
            "confirm",
            sessionContext = confirmingCtx,
            requireWakePhrase = true
        ) as ParseResult.GlobalControl
        assertEquals(GlobalControlAction.CONFIRM_YES, confirmed.action)
    }

    @Test
    fun `global stop and cancel always match`() {
        for (phrase in listOf("stop", "cancel", "abort", "never mind")) {
            val res = parser.parse(phrase) as ParseResult.GlobalControl
            assertEquals(GlobalControlAction.STOP_CANCEL, res.action)
        }
    }

    @Test
    fun `sensitive data redactor hides OTPs, card numbers, and blocks password fields`() {
        val otpRedacted = SensitiveDataRedactor.redactForSpeech("Your OTP code is 482910")
        assertFalse(otpRedacted.contains("482910"))

        val cardRedacted = SensitiveDataRedactor.redactForSpeech("Card 4111 2222 3333 4444 charged")
        assertFalse(cardRedacted.contains("4111"))

        assertTrue(
            SensitiveDataRedactor.isSensitiveFieldMetadata(
                isPasswordNode = true,
                packageName = "com.example.app",
                viewId = null,
                hint = null,
                contentDesc = null
            )
        )
        assertTrue(
            SensitiveDataRedactor.isSensitivePackage("com.chase.sig.android")
        )
    }
}
