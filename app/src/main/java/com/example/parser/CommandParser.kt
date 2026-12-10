package com.example.parser

/**
 * Deterministic rule-based local command parser.
 * Zero LLM/AI dependencies. Uses normalization, alias expansion, pattern templates,
 * explicit chaining ("then" / "and then", max 3 steps), and Levenshtein fuzzy matching.
 */
class CommandParser(
    private val grammar: GrammarConfig
) {
    private data class CompiledPattern(
        val spec: CommandSpec,
        val rawPattern: String,
        val slotOrder: List<SlotType>,
        val regex: Regex,
        val literalWordCount: Int
    )

    private val compiledPatterns: List<CompiledPattern> by lazy {
        grammar.commands.flatMap { spec ->
            spec.patterns.map { pattern -> compilePattern(spec, pattern) }
        }.sortedWith(
            compareByDescending<CompiledPattern> { it.literalWordCount }
                .thenBy { it.slotOrder.size }
                .thenByDescending { it.rawPattern.length }
        )
    }

    private val stopCancelPhrases = setOf(
        "stop", "cancel", "abort", "never mind", "nevermind", "stop listening",
        "panic stop", "no", "nope", "dont", "don't", "cancel that", "stop that"
    )

    private val confirmPhrases = setOf(
        "confirm", "yes", "yeah", "yep", "send", "send it", "post", "post it",
        "do it", "proceed", "go ahead", "ok confirm", "yes send", "yes post", "yes call"
    )

    private val chainSplitter = Regex("""\s+(?:and\s+then|then)\s+""", RegexOption.IGNORE_CASE)

    fun parse(
        rawInput: String,
        sessionContext: SessionContext = SessionContext(),
        aliases: List<AliasRule> = emptyList(),
        installedApps: List<AppTarget> = emptyList(),
        contacts: List<ContactTarget> = emptyList(),
        requireWakePhrase: Boolean = false,
        wakePhraseOverride: String? = null
    ): ParseResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParseResult.Unmatched("", "Empty input")
        }

        // 1. Check global stop/cancel/confirm even BEFORE wake-phrase check when confirming/disambiguating
        val normalizedWhole = normalizeText(trimmed, stripFillers = true)
        if (normalizedWhole in stopCancelPhrases) {
            return ParseResult.GlobalControl(GlobalControlAction.STOP_CANCEL, trimmed)
        }
        val awaitingDecision = sessionContext.pendingConfirmation != null ||
            sessionContext.pendingDisambiguation != null
        if (awaitingDecision && normalizedWhole in confirmPhrases) {
            return ParseResult.GlobalControl(GlobalControlAction.CONFIRM_YES, trimmed)
        }

        // 2. Wake-phrase gating in background listening mode
        var bodyText = trimmed
        val wakePhrases = buildList {
            if (!wakePhraseOverride.isNullOrBlank()) add(wakePhraseOverride.lowercase().trim())
            addAll(grammar.wakePhrases.map { it.lowercase().trim() })
        }.distinct()

        val lowerTrimmed = trimmed.lowercase()
        val matchedWake = wakePhrases
            .sortedByDescending { it.length }
            .firstOrNull { wake ->
                lowerTrimmed == wake ||
                    lowerTrimmed.startsWith("$wake ") ||
                    lowerTrimmed.startsWith("$wake,")
            }

        if (matchedWake != null) {
            bodyText = trimmed.substring(matchedWake.length).trimStart(',', ' ', ':', ';')
        } else if (requireWakePhrase) {
            return ParseResult.WakePhraseMissing(trimmed)
        }

        if (bodyText.isBlank()) {
            return ParseResult.Unmatched("", "Wake phrase heard without a command")
        }

        // Check global control again after stripping wake phrase
        val normAfterWake = normalizeText(bodyText, stripFillers = true)
        if (normAfterWake in stopCancelPhrases) {
            return ParseResult.GlobalControl(GlobalControlAction.STOP_CANCEL, trimmed)
        }
        if (normAfterWake in confirmPhrases) {
            return ParseResult.GlobalControl(GlobalControlAction.CONFIRM_YES, trimmed)
        }

        // 3. Explicit chaining: split ONLY on "then" or "and then", max 3 steps
        val rawSegments = bodyText.split(chainSplitter)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (rawSegments.size > 3) {
            return ParseResult.Error("Maximum 3 chained commands supported per utterance.")
        }

        val parsedSteps = mutableListOf<ParsedStep>()
        for ((index, rawSeg) in rawSegments.withIndex()) {
            val normalizedSeg = applyCommandAliases(
                normalizeText(rawSeg, stripFillers = true),
                aliases
            )

            // Allow global stop/confirm inside single segment
            if (normalizedSeg in stopCancelPhrases) {
                return ParseResult.GlobalControl(GlobalControlAction.STOP_CANCEL, rawSeg)
            }
            if (normalizedSeg in confirmPhrases) {
                return ParseResult.GlobalControl(GlobalControlAction.CONFIRM_YES, rawSeg)
            }

            val stepResult = matchSingleSegment(
                rawSeg = rawSeg,
                normalizedSeg = normalizedSeg,
                aliases = aliases,
                installedApps = installedApps,
                contacts = contacts
            )

            when (stepResult) {
                is SegmentMatch.Success -> parsedSteps.add(stepResult.step)
                is SegmentMatch.NeedsDisambiguation -> {
                    // Attach any remaining parsed or unparsed context
                    return ParseResult.NeedsDisambiguation(stepResult.prompt)
                }
                is SegmentMatch.Fail -> {
                    val hint = if (index > 0) " in step ${index + 1}" else ""
                    return ParseResult.Unmatched(
                        normalizedSeg,
                        "No matching command$hint for \"$normalizedSeg\""
                    )
                }
            }
        }

        return if (parsedSteps.isEmpty()) {
            ParseResult.Unmatched(normAfterWake, "No command recognized")
        } else {
            ParseResult.MatchedChain(parsedSteps)
        }
    }

    fun normalizeText(input: String, stripFillers: Boolean = true): String {
        var text = input.lowercase().trim()
        // Remove outer punctuation while preserving internal apostrophes, colons, dots in URLs/times
        text = text.replace(Regex("^[.,!?;:\"'`]+|[.,!?;:\"'`]+$"), "")
        text = text.replace(Regex("\\s+"), " ").trim()

        if (stripFillers) {
            val fillers = grammar.fillerWords.sortedByDescending { it.length }
            var changed = true
            while (changed) {
                changed = false
                for (filler in fillers) {
                    if (text == filler) break
                    if (text.startsWith("$filler ")) {
                        text = text.removePrefix("$filler ").trim()
                        changed = true
                    } else if (text.endsWith(" $filler")) {
                        text = text.removeSuffix(" $filler").trim()
                        changed = true
                    }
                }
            }
        }
        return text
    }

    private fun applyCommandAliases(normalized: String, aliases: List<AliasRule>): String {
        var result = normalized
        val commandAliases = aliases.filter { it.category == AliasCategory.COMMAND }
            .sortedByDescending { it.phrase.length }
        for (alias in commandAliases) {
            val key = alias.phrase.lowercase().trim()
            val target = alias.replacement.lowercase().trim()
            if (result == key) {
                result = target
            } else if (result.startsWith("$key ")) {
                result = "$target ${result.removePrefix("$key ")}"
            }
        }
        return result.trim()
    }

    private sealed interface SegmentMatch {
        data class Success(val step: ParsedStep) : SegmentMatch
        data class NeedsDisambiguation(val prompt: DisambiguationPrompt) : SegmentMatch
        data class Fail(val reason: String) : SegmentMatch
    }

    private fun matchSingleSegment(
        rawSeg: String,
        normalizedSeg: String,
        aliases: List<AliasRule>,
        installedApps: List<AppTarget>,
        contacts: List<ContactTarget>
    ): SegmentMatch {
        for (compiled in compiledPatterns) {
            val match = compiled.regex.matchEntire(normalizedSeg) ?: continue
            val rawSlots = mutableMapOf<SlotType, String>()
            var slotValid = true

            for ((idx, slotType) in compiled.slotOrder.withIndex()) {
                val rawValue = match.groupValues[idx + 1].trim()
                if (rawValue.isEmpty()) {
                    slotValid = false
                    break
                }
                when (slotType) {
                    SlotType.DIRECTION -> {
                        val dir = SlotNormalizer.normalizeDirection(rawValue)
                        if (dir == null) {
                            slotValid = false
                            break
                        }
                        rawSlots[slotType] = dir
                    }
                    SlotType.AMOUNT -> {
                        val amt = SlotNormalizer.parseAmount(rawValue)
                        if (amt == null) {
                            slotValid = false
                            break
                        }
                        rawSlots[slotType] = amt.toString()
                    }
                    SlotType.DURATION -> {
                        val secs = SlotNormalizer.parseDurationSeconds(rawValue)
                        if (secs == null) {
                            slotValid = false
                            break
                        }
                        rawSlots[slotType] = secs.toString()
                    }
                    SlotType.PHONE_NUMBER -> {
                        val num = SlotNormalizer.normalizePhoneNumber(rawValue)
                        if (num.filter { it.isDigit() }.length < 3) {
                            slotValid = false
                            break
                        }
                        rawSlots[slotType] = num
                    }
                    SlotType.MESSAGE_TEXT, SlotType.COMMENT_TEXT -> {
                        // Preserve original capitalization from rawSeg when possible
                        val preserved = extractCasePreservedPayload(rawSeg, rawValue)
                        rawSlots[slotType] = preserved
                    }
                    else -> rawSlots[slotType] = rawValue
                }
            }
            if (!slotValid) continue

            // Special handling when a pattern has {contact_name} followed immediately by {message_text}
            // e.g. "text John Smith I'm late" vs "text John I'm late"
            if (compiled.slotOrder.contains(SlotType.CONTACT_NAME) &&
                compiled.slotOrder.contains(SlotType.MESSAGE_TEXT)
            ) {
                val refined = refineContactAndMessageSlots(
                    rawSeg = rawSeg,
                    contactRaw = rawSlots[SlotType.CONTACT_NAME].orEmpty(),
                    messageRaw = rawSlots[SlotType.MESSAGE_TEXT].orEmpty(),
                    aliases = aliases,
                    contacts = contacts
                )
                rawSlots[SlotType.CONTACT_NAME] = refined.first
                rawSlots[SlotType.MESSAGE_TEXT] = refined.second
            }

            // Resolve app_name using aliases + Levenshtein
            var resolvedApp: AppTarget? = null
            if (rawSlots.containsKey(SlotType.APP_NAME)) {
                val appQuery = expandAlias(
                    rawSlots.getValue(SlotType.APP_NAME),
                    aliases,
                    AliasCategory.APP
                )
                rawSlots[SlotType.APP_NAME] = appQuery
                if (installedApps.isNotEmpty()) {
                    when (val outcome = LevenshteinMatcher.matchBest(appQuery, installedApps) { it.label }) {
                        is LevenshteinMatcher.MatchOutcome.Exact -> resolvedApp = outcome.item
                        is LevenshteinMatcher.MatchOutcome.HighConfidence -> resolvedApp = outcome.item
                        is LevenshteinMatcher.MatchOutcome.LowConfidence -> {
                            val step = ParsedStep(
                                intentId = compiled.spec.id,
                                category = compiled.spec.category,
                                rawSegment = rawSeg,
                                normalizedSegment = normalizedSeg,
                                slots = rawSlots,
                                requiresConfirmation = compiled.spec.requiresConfirmation,
                                resolvedApp = outcome.item
                            )
                            return SegmentMatch.NeedsDisambiguation(
                                DisambiguationPrompt(
                                    question = "Did you mean ${outcome.label}?",
                                    slotType = SlotType.APP_NAME,
                                    suggestedLabel = outcome.label,
                                    suggestedValue = outcome.item.packageName,
                                    step = step
                                )
                            )
                        }
                        LevenshteinMatcher.MatchOutcome.NoMatch -> {
                            // Keep raw app name so executor can report app not found cleanly
                        }
                    }
                }
            }

            // Resolve contact_name using aliases + Levenshtein
            var resolvedContact: ContactTarget? = null
            if (rawSlots.containsKey(SlotType.CONTACT_NAME)) {
                val contactQuery = expandAlias(
                    rawSlots.getValue(SlotType.CONTACT_NAME),
                    aliases,
                    AliasCategory.CONTACT
                )
                rawSlots[SlotType.CONTACT_NAME] = contactQuery
                if (contacts.isNotEmpty()) {
                    when (val outcome = LevenshteinMatcher.matchBest(contactQuery, contacts) { it.name }) {
                        is LevenshteinMatcher.MatchOutcome.Exact -> resolvedContact = outcome.item
                        is LevenshteinMatcher.MatchOutcome.HighConfidence -> resolvedContact = outcome.item
                        is LevenshteinMatcher.MatchOutcome.LowConfidence -> {
                            val step = ParsedStep(
                                intentId = compiled.spec.id,
                                category = compiled.spec.category,
                                rawSegment = rawSeg,
                                normalizedSegment = normalizedSeg,
                                slots = rawSlots,
                                requiresConfirmation = compiled.spec.requiresConfirmation,
                                resolvedApp = resolvedApp,
                                resolvedContact = outcome.item
                            )
                            return SegmentMatch.NeedsDisambiguation(
                                DisambiguationPrompt(
                                    question = "Did you mean ${outcome.label}?",
                                    slotType = SlotType.CONTACT_NAME,
                                    suggestedLabel = outcome.label,
                                    suggestedValue = outcome.item.phoneNumber,
                                    step = step
                                )
                            )
                        }
                        LevenshteinMatcher.MatchOutcome.NoMatch -> {
                            // Keep raw contact query; executor handles missing contact or WhatsApp/IG name
                        }
                    }
                }
            }

            return SegmentMatch.Success(
                ParsedStep(
                    intentId = compiled.spec.id,
                    category = compiled.spec.category,
                    rawSegment = rawSeg,
                    normalizedSegment = normalizedSeg,
                    slots = rawSlots,
                    requiresConfirmation = compiled.spec.requiresConfirmation,
                    resolvedApp = resolvedApp,
                    resolvedContact = resolvedContact
                )
            )
        }

        return SegmentMatch.Fail("No pattern matched")
    }

    private fun refineContactAndMessageSlots(
        rawSeg: String,
        contactRaw: String,
        messageRaw: String,
        aliases: List<AliasRule>,
        contacts: List<ContactTarget>
    ): Pair<String, String> {
        val combined = "$contactRaw $messageRaw".trim()
        val tokens = combined.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size < 2) return contactRaw to messageRaw

        // Check up to 3-word contact name against aliases or device contacts
        for (len in minOf(3, tokens.size - 1) downTo 1) {
            val candidateName = tokens.take(len).joinToString(" ")
            val expanded = expandAlias(candidateName, aliases, AliasCategory.CONTACT)
            val matchedAlias = !expanded.equals(candidateName, ignoreCase = true)
            val matchedContactObj = contacts.firstOrNull {
                it.name.equals(expanded, ignoreCase = true) ||
                    LevenshteinMatcher.similarity(expanded, it.name) >= 0.85
            }
            if (matchedAlias || matchedContactObj != null) {
                val canonicalContact = matchedContactObj?.name ?: expanded
                val msgLower = tokens.drop(len).joinToString(" ")
                return canonicalContact to extractCasePreservedPayload(rawSeg, msgLower)
            }
        }
        return contactRaw to messageRaw
    }

    private fun expandAlias(
        value: String,
        aliases: List<AliasRule>,
        category: AliasCategory
    ): String {
        val norm = value.lowercase().trim()
        val found = aliases.firstOrNull {
            it.category == category && it.phrase.lowercase().trim() == norm
        }
        return found?.replacement ?: value
    }

    private fun extractCasePreservedPayload(rawSeg: String, lowerPayload: String): String {
        val needle = lowerPayload.lowercase()
        val idx = rawSeg.lowercase().lastIndexOf(needle)
        return if (idx >= 0 && idx + needle.length <= rawSeg.length) {
            rawSeg.substring(idx, idx + needle.length).trim()
        } else {
            lowerPayload
        }
    }

    private fun compilePattern(spec: CommandSpec, pattern: String): CompiledPattern {
        val slotRegex = Regex("""\{([a-z_]+)\}""")
        val slots = mutableListOf<SlotType>()
        val regexBuilder = StringBuilder("^")
        var lastEnd = 0
        var literalWords = 0

        val matches = slotRegex.findAll(pattern).toList()
        for ((i, m) in matches.withIndex()) {
            val literal = pattern.substring(lastEnd, m.range.first)
            if (literal.isNotEmpty()) {
                regexBuilder.append(Regex.escape(literal))
                literalWords += literal.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
            }
            val slotKey = m.groupValues[1]
            val slotType = SlotType.fromKey(slotKey) ?: SlotType.QUERY
            slots.add(slotType)

            val isLastToken = (i == matches.lastIndex) && m.range.last == pattern.lastIndex
            val captureGroup = when {
                slotType == SlotType.CONTACT_NAME && !isLastToken -> """(\S+)"""
                slotType == SlotType.DIRECTION -> """(up|down|left|right|top|bottom|upward|downward|upwards|downwards)"""
                slotType == SlotType.AMOUNT -> """(\d+(?:\s+times?)?|once|twice|thrice|one\s+time|two\s+times|three\s+times|four\s+times|five\s+times)"""
                isLastToken -> """(.+)"""
                else -> """(.+?)"""
            }
            regexBuilder.append(captureGroup)
            lastEnd = m.range.last + 1
        }

        if (lastEnd < pattern.length) {
            val tail = pattern.substring(lastEnd)
            regexBuilder.append(Regex.escape(tail))
            literalWords += tail.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        }
        regexBuilder.append("$")

        return CompiledPattern(
            spec = spec,
            rawPattern = pattern,
            slotOrder = slots,
            regex = Regex(regexBuilder.toString(), RegexOption.IGNORE_CASE),
            literalWordCount = literalWords
        )
    }
}
