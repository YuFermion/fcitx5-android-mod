/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard.hit

/**
 * Mandarin full-pinyin language prior model for dynamic invisible hit-target resizing.
 *
 * Given the current composing input string, computes next-character probabilities and
 * strict legality masks across 'a'..'z' using a Trie of all standard Mandarin syllables
 * weighted by empirical corpus frequencies from rime-ice.
 */
object PinyinNextKeyModel {

    enum class PredictionState {
        SYLLABLE_START,
        INCOMPLETE_SYLLABLE,
        COMPLETE_OR_EXTEND,
        ABBREV_FALLBACK
    }

    class Prediction(
        val probs: FloatArray,
        val isLegal: BooleanArray,
        val state: PredictionState
    ) {
        fun probOf(ch: Char): Float {
            val idx = ch - 'a'
            return if (idx in 0..25) probs[idx] else 0f
        }

        fun isLegalChar(ch: Char): Boolean {
            val idx = ch - 'a'
            return if (idx in 0..25) isLegal[idx] else false
        }
    }

    private class TrieNode {
        val children = arrayOfNulls<TrieNode>(26)
        var subtreeWeight: Long = 0L
        var endWeight: Long = 0L
        var isComplete: Boolean = false
        var hasChildren: Boolean = false
    }

    private val root = TrieNode()
    private val startProbs = FloatArray(26)
    private val startLegal = BooleanArray(26)

    // Valid single-letter initials in Mandarin full pinyin (a/e/o are complete syllables, not consonant initials)
    private val consonantInitials = BooleanArray(26).apply {
        for (c in "bpmfdtnlgkhjqxzcsryw") {
            this[c - 'a'] = true
        }
    }

    private const val ILLEGAL_FLOOR = 0.0012f
    private const val MAX_SYLLABLE_LEN = 6
    private const val MAX_WINDOW_LEN = 48

    init {
        var totalStartWeight = 0L
        val startWeights = LongArray(26)

        for ((syllable, weight) in PinyinSyllableTable.syllables) {
            if (syllable.isEmpty()) continue
            val w = weight.toLong().coerceAtLeast(1L)
            var node = root
            node.subtreeWeight += w
            for (i in syllable.indices) {
                val idx = syllable[i] - 'a'
                if (idx !in 0..25) break
                var child = node.children[idx]
                if (child == null) {
                    child = TrieNode()
                    node.children[idx] = child
                    node.hasChildren = true
                }
                child.subtreeWeight += w
                node = child
            }
            node.isComplete = true
            node.endWeight += w

            val firstIdx = syllable[0] - 'a'
            if (firstIdx in 0..25) {
                startWeights[firstIdx] += w
                totalStartWeight += w
            }
        }

        for (i in 0 until 26) {
            if (startWeights[i] > 0L) {
                startLegal[i] = true
                startProbs[i] = startWeights[i].toFloat() / totalStartWeight.toFloat()
            } else {
                startLegal[i] = false
                startProbs[i] = ILLEGAL_FLOOR
            }
        }
    }

    /**
     * Extracts the active lowercase ASCII composing tail from a raw preedit string.
     * Returns null if the composing text is in a special non-pinyin mode (e.g. Rime v/u/`//).
     */
    fun extractActivePinyinTail(rawPreedit: String, cursor: Int = rawPreedit.length): String? {
        if (rawPreedit.isEmpty()) return ""
        val effectiveEnd = if (cursor in 0..rawPreedit.length) cursor else rawPreedit.length
        val prefix = rawPreedit.substring(0, effectiveEnd)
        if (prefix.isEmpty()) return ""

        // Find the last Hanzi or explicit apostrophe boundary so partial commits ("中国 ren m")
        // and manual syllable splits ("xi'an") isolate the active ASCII segment.
        var asciiStart = prefix.length
        for (i in prefix.length - 1 downTo 0) {
            val ch = prefix[i]
            if (ch.code in 0x20..0x7E && ch != '\'') {
                asciiStart = i
            } else {
                break
            }
        }

        val segment = prefix.substring(asciiStart).trim()
        if (segment.isEmpty()) return ""

        // Special Rime modes: leading '/', '`', 'v' (symbols/numbers like "v123"), 'u' (radical lookup)
        val first = segment[0]
        if (first == '/' || first == '`' || first == 'v' || first == 'u') {
            return null
        }

        // If user entered uppercase, digits, or non-letter punctuation inside composing text,
        // treat as non-pinyin (English acronym, formula, path, etc.) and disable dynamic hit-target.
        val letters = buildString(segment.length) {
            for (ch in segment) {
                when {
                    ch in 'a'..'z' -> append(ch)
                    ch == ' ' -> {}
                    else -> return null
                }
            }
        }
        if (letters.isEmpty()) return ""

        return if (letters.length > MAX_WINDOW_LEN) {
            letters.substring(letters.length - MAX_WINDOW_LEN)
        } else {
            letters
        }
    }

    /**
     * Predicts next-letter probability distribution for the given composing string.
     * Returns null when dynamic hit-target should back off (special modes or non-pinyin text).
     */
    fun predict(rawPreedit: String, cursor: Int = rawPreedit.length): Prediction? {
        val raw = extractActivePinyinTail(rawPreedit, cursor) ?: return null
        if (raw.isEmpty()) {
            return makeStartPrediction()
        }

        val n = raw.length

        // 1. Strict full-syllable DP segmentation
        val dpComplete = BooleanArray(n + 1)
        dpComplete[0] = true
        for (i in 1..n) {
            val maxLen = minOf(MAX_SYLLABLE_LEN, i)
            for (len in 1..maxLen) {
                if (dpComplete[i - len]) {
                    val node = findNode(raw, i - len, i)
                    if (node != null && node.isComplete) {
                        dpComplete[i] = true
                        break
                    }
                }
            }
        }

        // Collect all active trailing prefixes that can continue a valid syllable from a complete boundary
        val activeContNodes = ArrayList<Pair<TrieNode, Int>>(4)
        var maxSelfEndWeight = 0L
        var totalContMass = 0L
        val maxTailLen = minOf(MAX_SYLLABLE_LEN, n)
        for (len in 1..maxTailLen) {
            if (dpComplete[n - len]) {
                val node = findNode(raw, n - len, n)
                if (node != null) {
                    if (node.isComplete && node.endWeight > maxSelfEndWeight) {
                        maxSelfEndWeight = node.endWeight
                    }
                    if (node.hasChildren) {
                        activeContNodes.add(node to len)
                        totalContMass += (node.subtreeWeight - node.endWeight).coerceAtLeast(0L)
                    }
                }
            }
        }

        if (dpComplete[n]) {
            if (activeContNodes.isEmpty()) {
                // Sealed complete syllable (e.g. "zhong", "shuang", "ang"): next letter starts a new syllable
                return makeStartPrediction()
            }
            // Complete syllable that can also extend (e.g. "ni", "xi", "ha", "an", "wo")
            return buildCompleteOrExtendPrediction(activeContNodes, maxSelfEndWeight, totalContMass)
        }

        if (activeContNodes.isNotEmpty()) {
            // Incomplete syllable (e.g. "z", "zh", "q", "zhon", "m", "h")
            val canBeAbbrev = activeContNodes.any { (_, len) ->
                isAbbrevInitial(raw, n - len, n)
            }
            return buildIncompletePrediction(activeContNodes, canBeAbbrev)
        }

        // 2. Fallback: abbreviated pinyin (简拼) DP, e.g. "zg", "zgr", "zguo"
        val dpAbbrev = BooleanArray(n + 1)
        dpAbbrev[0] = true
        for (i in 1..n) {
            val maxLen = minOf(MAX_SYLLABLE_LEN, i)
            for (len in 1..maxLen) {
                if (dpAbbrev[i - len] && isCompleteOrAbbrev(raw, i - len, i)) {
                    dpAbbrev[i] = true
                    break
                }
            }
        }

        // Check if trailing letters can continue an incomplete syllable after an abbrev boundary (e.g. "zg" -> "g" continues to "guo")
        val abbrevContNodes = ArrayList<Pair<TrieNode, Int>>(4)
        for (len in 1..maxTailLen) {
            if (dpAbbrev[n - len]) {
                val node = findNode(raw, n - len, n)
                if (node != null && node.hasChildren) {
                    abbrevContNodes.add(node to len)
                }
            }
        }

        // If neither abbrev completion nor continuation explains raw (e.g. "git", "android"), back off (likely English!)
        if (!dpAbbrev[n] && abbrevContNodes.isEmpty()) {
            return null
        }

        // Guard against English acronyms/consonant strings like "http", "ctrl", "html"
        if (countTrailingConsonants(raw) >= 3 && !endsWithZhChSh(raw)) {
            return null
        }

        if (!dpAbbrev[n] && abbrevContNodes.isNotEmpty()) {
            // e.g. "zghon" -> must finish "on" -> "g"
            return buildIncompletePrediction(abbrevContNodes, allowAbbrevStart = false)
        }

        // Pure abbrev state (e.g. "zg"): gently blend continuation of last initial + new syllable start
        return buildAbbrevFallbackPrediction(abbrevContNodes)
    }

    private fun makeStartPrediction(): Prediction {
        return Prediction(
            probs = startProbs.copyOf(),
            isLegal = startLegal.copyOf(),
            state = PredictionState.SYLLABLE_START
        )
    }

    private fun buildIncompletePrediction(
        contNodes: List<Pair<TrieNode, Int>>,
        allowAbbrevStart: Boolean
    ): Prediction {
        val contWeights = DoubleArray(26)
        var sumCont = 0.0
        for ((node, len) in contNodes) {
            // Favor longer prefix match slightly when ambiguous
            val lenBoost = if (len >= 2) 1.5 else 1.0
            for (c in 0 until 26) {
                val child = node.children[c] ?: continue
                val w = child.subtreeWeight.toDouble() * lenBoost
                contWeights[c] += w
                sumCont += w
            }
        }

        val probs = FloatArray(26)
        val isLegal = BooleanArray(26)
        val contBudget = if (allowAbbrevStart) 0.92f else 0.985f
        val abbrevBudget = if (allowAbbrevStart) 0.07f else 0f

        for (c in 0 until 26) {
            val cw = contWeights[c]
            if (cw > 0.0 && sumCont > 0.0) {
                isLegal[c] = true
                val base = (cw / sumCont).toFloat() * contBudget
                val abbrevBonus = if (allowAbbrevStart && startLegal[c]) startProbs[c] * abbrevBudget else 0f
                probs[c] = (base + abbrevBonus).coerceAtLeast(0.01f)
            } else if (allowAbbrevStart && startLegal[c]) {
                // Keep non-legal in strict full-pinyin sense so slipped neighbors rescue easily,
                // while retaining small prior so dead-center taps still type 简拼 cleanly.
                isLegal[c] = false
                probs[c] = (startProbs[c] * abbrevBudget).coerceAtLeast(ILLEGAL_FLOOR * 2f)
            } else {
                isLegal[c] = false
                probs[c] = ILLEGAL_FLOOR
            }
        }
        return Prediction(probs, isLegal, PredictionState.INCOMPLETE_SYLLABLE)
    }

    private fun buildCompleteOrExtendPrediction(
        contNodes: List<Pair<TrieNode, Int>>,
        selfEndWeight: Long,
        totalContMass: Long
    ): Prediction {
        val contWeights = DoubleArray(26)
        var sumCont = 0.0
        for ((node, len) in contNodes) {
            val lenBoost = if (len >= 2) 1.3 else 1.0
            for (c in 0 until 26) {
                val child = node.children[c] ?: continue
                val w = child.subtreeWeight.toDouble() * lenBoost
                contWeights[c] += w
                sumCont += w
            }
        }

        val rawExtRatio = if (selfEndWeight + totalContMass > 0L) {
            totalContMass.toFloat() / (selfEndWeight + totalContMass).toFloat()
        } else {
            0.4f
        }
        val extWeight = rawExtRatio.coerceIn(0.28f, 0.72f)
        val startWeight = 1f - extWeight

        val probs = FloatArray(26)
        val isLegal = BooleanArray(26)
        for (c in 0 until 26) {
            val hasCont = contWeights[c] > 0.0 && sumCont > 0.0
            val canStart = startLegal[c]
            isLegal[c] = hasCont || canStart
            val pCont = if (hasCont) (contWeights[c] / sumCont).toFloat() * extWeight else 0f
            val pStart = if (canStart) startProbs[c] * startWeight else 0f
            probs[c] = if (isLegal[c]) (pCont + pStart).coerceAtLeast(0.005f) else ILLEGAL_FLOOR
        }
        return Prediction(probs, isLegal, PredictionState.COMPLETE_OR_EXTEND)
    }

    private fun buildAbbrevFallbackPrediction(
        contNodes: List<Pair<TrieNode, Int>>
    ): Prediction {
        val contWeights = DoubleArray(26)
        var sumCont = 0.0
        for ((node, _) in contNodes) {
            for (c in 0 until 26) {
                val child = node.children[c] ?: continue
                contWeights[c] += child.subtreeWeight.toDouble()
                sumCont += child.subtreeWeight.toDouble()
            }
        }

        val probs = FloatArray(26)
        val isLegal = BooleanArray(26)
        val extWeight = if (sumCont > 0.0) 0.55f else 0f
        val startWeight = 1f - extWeight
        for (c in 0 until 26) {
            val hasCont = contWeights[c] > 0.0 && sumCont > 0.0
            val canStart = startLegal[c]
            isLegal[c] = hasCont || canStart
            val pCont = if (hasCont) (contWeights[c] / sumCont).toFloat() * extWeight else 0f
            val pStart = if (canStart) startProbs[c] * startWeight else 0f
            probs[c] = if (isLegal[c]) (pCont + pStart).coerceAtLeast(0.005f) else ILLEGAL_FLOOR
        }
        return Prediction(probs, isLegal, PredictionState.ABBREV_FALLBACK)
    }

    private fun findNode(s: String, start: Int, end: Int): TrieNode? {
        var node = root
        for (i in start until end) {
            val idx = s[i] - 'a'
            if (idx !in 0..25) return null
            node = node.children[idx] ?: return null
        }
        return node
    }

    private fun isAbbrevInitial(s: String, start: Int, end: Int): Boolean {
        val len = end - start
        if (len == 1) {
            val idx = s[start] - 'a'
            return idx in 0..25 && consonantInitials[idx]
        }
        if (len == 2 && s[start + 1] == 'h') {
            val c0 = s[start]
            return c0 == 'z' || c0 == 'c' || c0 == 's'
        }
        return false
    }

    private fun isCompleteOrAbbrev(s: String, start: Int, end: Int): Boolean {
        if (isAbbrevInitial(s, start, end)) return true
        val node = findNode(s, start, end)
        return node != null && node.isComplete
    }

    private fun countTrailingConsonants(s: String): Int {
        var count = 0
        for (i in s.length - 1 downTo 0) {
            val c = s[i]
            if (c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u' || c == 'v') break
            count++
        }
        return count
    }

    private fun endsWithZhChSh(s: String): Boolean {
        if (s.length < 2) return false
        val last = s[s.length - 1]
        val prev = s[s.length - 2]
        return last == 'h' && (prev == 'z' || prev == 'c' || prev == 's')
    }
}
