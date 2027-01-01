/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard.hit

/**
 * Tracks optimistic composing state and Backspace-backoff state on the UI thread
 * so fast multi-thumb typing has zero lag waiting for asynchronous Fcitx5/Rime preedit callbacks.
 */
class PinyinTouchSession(
    private val clockNanos: () -> Long = { System.nanoTime() }
) {
    private val optimisticBuffer = StringBuilder()
    private var optimisticInvalidated = false
    private var lastLocalEditNs: Long = 0L
    private var awaitingEngineEcho: Boolean = false

    private var lastRedirectedTarget: Char? = null
    private var pendingBackoffTarget: Char? = null
    private var skipNextRedirectionOnce: Boolean = false

    companion object {
        // Window during which local optimistic keystrokes take precedence over slightly stale engine callbacks
        private const val OPTIMISTIC_GRACE_NS = 120_000_000L // 120ms
    }

    val currentComposingText: String
        get() = optimisticBuffer.toString()

    fun shouldSkipRedirection(): Boolean = skipNextRedirectionOnce

    fun currentSuppressedTarget(): Char? = pendingBackoffTarget

    fun reset() {
        optimisticBuffer.clear()
        optimisticInvalidated = false
        lastLocalEditNs = 0L
        awaitingEngineEcho = false
        lastRedirectedTarget = null
        pendingBackoffTarget = null
        skipNextRedirectionOnce = false
    }

    /**
     * Records a letter key emitted by the keyboard.
     */
    fun onLetterCommitted(ch: Char, wasRedirected: Boolean) {
        val lower = ch.lowercaseChar()
        if (lower in 'a'..'z') {
            optimisticBuffer.append(lower)
            lastLocalEditNs = clockNanos()
            awaitingEngineEcho = true
            optimisticInvalidated = false
        }
        lastRedirectedTarget = if (wasRedirected) lower else null
        // Clear one-shot backoff after the user finishes their corrective tap
        skipNextRedirectionOnce = false
        pendingBackoffTarget = null
    }

    /**
     * Records a separator or non-letter action (e.g. apostrophe, space, return, punctuation).
     */
    fun onBoundaryChar(ch: Char) {
        if (ch == '\'') {
            optimisticBuffer.append('\'')
            lastLocalEditNs = clockNanos()
            awaitingEngineEcho = true
            lastRedirectedTarget = null
            skipNextRedirectionOnce = false
            pendingBackoffTarget = null
        } else {
            reset()
        }
    }

    /**
     * Records Backspace press. If the deleted char was just produced by dynamic hit-target redirection,
     * arm Backspace backoff so the user's immediate retry uses raw physical coordinates.
     */
    fun onBackspace() {
        if (optimisticBuffer.isNotEmpty()) {
            optimisticBuffer.deleteCharAt(optimisticBuffer.length - 1)
            lastLocalEditNs = clockNanos()
            awaitingEngineEcho = true
        }
        val prevRedirect = lastRedirectedTarget
        if (prevRedirect != null) {
            pendingBackoffTarget = prevRedirect
            skipNextRedirectionOnce = true
            lastRedirectedTarget = null
        }
    }

    /**
     * Reconciles local optimistic buffer with actual engine preedit update from Fcitx5/Rime.
     */
    fun onEnginePreeditUpdate(rawPreedit: String, cursor: Int = rawPreedit.length) {
        val now = clockNanos()
        if (rawPreedit.isEmpty()) {
            if (!awaitingEngineEcho || now - lastLocalEditNs > OPTIMISTIC_GRACE_NS) {
                optimisticBuffer.clear()
                optimisticInvalidated = false
                awaitingEngineEcho = false
                lastRedirectedTarget = null
            }
            return
        }

        val extracted = PinyinNextKeyModel.extractActivePinyinTail(rawPreedit, cursor)
        if (extracted == null) {
            optimisticBuffer.clear()
            optimisticInvalidated = true
            awaitingEngineEcho = false
            return
        }
        optimisticInvalidated = false

        val local = optimisticBuffer.toString()
        val withinGrace = awaitingEngineEcho && (now - lastLocalEditNs <= OPTIMISTIC_GRACE_NS)
        // Keep optimistic buffer if it is strictly ahead of a slightly delayed engine echo
        if (withinGrace && local.length > extracted.length && local.startsWith(extracted)) {
            return
        }
        optimisticBuffer.clear()
        optimisticBuffer.append(extracted)
        awaitingEngineEcho = false
    }

    fun onEnginePreeditEmpty(empty: Boolean) {
        if (empty && (!awaitingEngineEcho || clockNanos() - lastLocalEditNs > OPTIMISTIC_GRACE_NS)) {
            optimisticBuffer.clear()
            optimisticInvalidated = false
            awaitingEngineEcho = false
            lastRedirectedTarget = null
        }
    }

    fun predict(): PinyinNextKeyModel.Prediction? {
        if (optimisticInvalidated || skipNextRedirectionOnce) return null
        return PinyinNextKeyModel.predict(optimisticBuffer.toString())
    }
}
