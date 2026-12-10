package com.example.parser

import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic Levenshtein fuzzy matcher for installed apps and device contacts.
 */
object LevenshteinMatcher {

    sealed interface MatchOutcome<out T> {
        data class Exact<T>(val item: T, val label: String) : MatchOutcome<T>
        data class HighConfidence<T>(val item: T, val label: String, val score: Double) : MatchOutcome<T>
        data class LowConfidence<T>(val item: T, val label: String, val score: Double) : MatchOutcome<T>
        data object NoMatch : MatchOutcome<Nothing>
    }

    fun distance(a: String, b: String): Int {
        val s1 = a.lowercase().trim()
        val s2 = b.lowercase().trim()
        if (s1 == s2) return 0
        if (s1.isEmpty()) return s2.length
        if (s2.isEmpty()) return s1.length

        var prev = IntArray(s2.length + 1) { it }
        var curr = IntArray(s2.length + 1)

        for (i in 1..s1.length) {
            curr[0] = i
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[s2.length]
    }

    fun similarity(a: String, b: String): Double {
        val s1 = a.lowercase().trim()
        val s2 = b.lowercase().trim()
        if (s1.isEmpty() && s2.isEmpty()) return 1.0
        val maxLen = max(s1.length, s2.length)
        if (maxLen == 0) return 1.0
        return 1.0 - (distance(s1, s2).toDouble() / maxLen.toDouble())
    }

    fun <T> matchBest(
        query: String,
        candidates: List<T>,
        labelSelector: (T) -> String
    ): MatchOutcome<T> {
        val q = query.lowercase().trim()
        if (q.isEmpty() || candidates.isEmpty()) return MatchOutcome.NoMatch

        // 1. Exact case-insensitive match
        candidates.firstOrNull { labelSelector(it).lowercase().trim() == q }?.let {
            return MatchOutcome.Exact(it, labelSelector(it))
        }

        // 2. Prefix or whole-word match when query is specific (>= 3 chars)
        if (q.length >= 3) {
            val wordMatches = candidates.filter {
                val label = labelSelector(it).lowercase().trim()
                label.split(Regex("\\s+")).any { word -> word == q } || label.startsWith("$q ")
            }
            if (wordMatches.size == 1) {
                val best = wordMatches.first()
                return MatchOutcome.HighConfidence(best, labelSelector(best), 0.92)
            }
        }

        // 3. Levenshtein scoring across all candidates
        val scored = candidates.map { item ->
            val label = labelSelector(item)
            val normLabel = label.lowercase().trim()
            val fullSim = similarity(q, normLabel)
            // Also compare against individual words in multi-word labels (e.g. "John" vs "John Smith")
            val tokenBestSim = normLabel.split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .maxOfOrNull { similarity(q, it) } ?: 0.0
            val bestSim = max(fullSim, tokenBestSim * 0.96)
            Triple(item, label, bestSim)
        }.sortedByDescending { it.third }

        val top = scored.firstOrNull() ?: return MatchOutcome.NoMatch
        val secondScore = scored.getOrNull(1)?.third ?: 0.0
        val margin = top.third - secondScore

        return when {
            top.third >= 0.84 && margin >= 0.06 -> MatchOutcome.HighConfidence(top.first, top.second, top.third)
            top.third >= 0.88 -> MatchOutcome.HighConfidence(top.first, top.second, top.third)
            top.third >= 0.55 -> MatchOutcome.LowConfidence(top.first, top.second, top.third)
            else -> MatchOutcome.NoMatch
        }
    }
}
