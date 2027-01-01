/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard.hit

import kotlin.math.abs
import kotlin.math.ln

/**
 * Bayesian 2D spatial + language-prior dynamic hit-target resolver for 26-key QWERTY keyboards.
 *
 * Keeps visual key geometry untouched while smoothly shifting hit boundaries toward high-probability
 * valid Mandarin pinyin continuations (Gboard-style invisible hit-target expansion).
 */
object DynamicHitTargetResolver {

    data class KeyGeometry(
        val index: Int,
        val char: Char?,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = (right - left).coerceAtLeast(1f)
        val height: Float get() = (bottom - top).coerceAtLeast(1f)
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f

        fun contains(x: Float, y: Float): Boolean =
            x >= left && x < right && y >= top && y < bottom
    }

    data class Resolution(
        val selectedIndex: Int,
        val physicalIndex: Int,
        val redirected: Boolean
    )

    /**
     * Resolves the winning key index for touch coordinate (x, y).
     *
     * @param x Touch X in keyboard coordinates
     * @param y Touch Y in keyboard coordinates
     * @param keys All visible keys on the keyboard
     * @param prediction Next-key language prior from [PinyinNextKeyModel], or null to disable
     * @param strength User-configurable strength in [0, 100] (0 disables resizing, 60 default)
     * @param suppressedTargetChar Optional target char blocked by Backspace backoff
     */
    fun resolve(
        x: Float,
        y: Float,
        keys: List<KeyGeometry>,
        prediction: PinyinNextKeyModel.Prediction?,
        strength: Int,
        suppressedTargetChar: Char? = null
    ): Resolution? {
        val physical = keys.firstOrNull { it.contains(x, y) } ?: return null
        val physicalChar = physical.char
        if (
            prediction == null ||
            strength <= 0 ||
            physicalChar == null ||
            physicalChar !in 'a'..'z'
        ) {
            return Resolution(physical.index, physical.index, redirected = false)
        }

        val t = (strength.coerceIn(0, 100)) / 100f
        val isAbbrev = prediction.state == PinyinNextKeyModel.PredictionState.ABBREV_FALLBACK
        val lambda = (if (isAbbrev) 0.65f else 1.0f) * (0.20f + 0.45f * t)
        val maxExpandX = 0.16f + 0.34f * t
        val maxExpandY = 0.12f + 0.24f * t

        // Core safe zone: deliberate taps near the center of a key are never stolen.
        val physicalIsLegal = prediction.isLegalChar(physicalChar)
        val coreSafeRatio = if (physicalIsLegal) {
            (0.60f - 0.25f * t).coerceIn(0.30f, 0.65f)
        } else {
            (0.42f - 0.28f * t).coerceIn(0.14f, 0.45f)
        }
        val nx = abs(x - physical.centerX) / (physical.width * 0.5f)
        val ny = abs(y - physical.centerY) / (physical.height * 0.5f)
        if (nx <= coreSafeRatio && ny <= coreSafeRatio) {
            return Resolution(physical.index, physical.index, redirected = false)
        }

        val sigmaXFactor = 0.42f
        val sigmaYFactor = 0.38f

        var bestKey = physical
        var bestScore = scoreKey(x, y, physical, prediction.probOf(physicalChar), sigmaXFactor, sigmaYFactor, lambda)

        for (candidate in keys) {
            if (candidate.index == physical.index) continue
            val ch = candidate.char ?: continue
            if (ch !in 'a'..'z') continue
            if (ch == suppressedTargetChar) continue
            if (!prediction.isLegalChar(ch)) continue

            // Only evaluate direct physical neighbors whose expanded hit zone covers (x, y)
            val expandPxX = candidate.width * maxExpandX
            val expandPxY = candidate.height * maxExpandY
            if (
                x < candidate.left - expandPxX ||
                x > candidate.right + expandPxX ||
                y < candidate.top - expandPxY ||
                y > candidate.bottom + expandPxY
            ) {
                continue
            }

            // Also ensure center-to-center distance stays within 1-key neighborhood
            if (
                abs(candidate.centerX - physical.centerX) > physical.width * 1.45f ||
                abs(candidate.centerY - physical.centerY) > physical.height * 1.20f
            ) {
                continue
            }

            val score = scoreKey(x, y, candidate, prediction.probOf(ch), sigmaXFactor, sigmaYFactor, lambda)
            if (score > bestScore) {
                bestScore = score
                bestKey = candidate
            }
        }

        return Resolution(
            selectedIndex = bestKey.index,
            physicalIndex = physical.index,
            redirected = bestKey.index != physical.index
        )
    }

    private fun scoreKey(
        x: Float,
        y: Float,
        key: KeyGeometry,
        prob: Float,
        sigmaXFactor: Float,
        sigmaYFactor: Float,
        lambda: Float
    ): Float {
        val dx = (x - key.centerX) / (key.width * sigmaXFactor)
        val dy = (y - key.centerY) / (key.height * sigmaYFactor)
        val spatialLog = -0.5f * (dx * dx + dy * dy)
        val langLog = ln(prob.coerceAtLeast(1e-4f))
        return spatialLog + lambda * langLog
    }
}
