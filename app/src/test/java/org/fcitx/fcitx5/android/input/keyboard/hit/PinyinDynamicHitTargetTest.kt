/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard.hit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinDynamicHitTargetTest {

    /**
     * Builds a realistic 1080x600 portrait QWERTY keyboard geometry matching TextKeyboard.Layout.
     */
    private fun buildQwertyGeometry(): List<DynamicHitTargetResolver.KeyGeometry> {
        val keys = mutableListOf<DynamicHitTargetResolver.KeyGeometry>()
        val rowHeight = 150f
        var idx = 0

        // Row 0: Q..P (10 keys, 108px each)
        val row0 = "qwertyuiop"
        row0.forEachIndexed { col, ch ->
            keys.add(
                DynamicHitTargetResolver.KeyGeometry(
                    index = idx++,
                    char = ch,
                    left = col * 108f,
                    top = 0f,
                    right = (col + 1) * 108f,
                    bottom = rowHeight
                )
            )
        }

        // Row 1: A..L (9 keys, 108px each, centered with 54px offset on each side)
        val row1 = "asdfghjkl"
        row1.forEachIndexed { col, ch ->
            val left = 54f + col * 108f
            keys.add(
                DynamicHitTargetResolver.KeyGeometry(
                    index = idx++,
                    char = ch,
                    left = left,
                    top = rowHeight,
                    right = left + 108f,
                    bottom = rowHeight * 2f
                )
            )
        }

        // Row 2: Caps (162px) + Z..M (7 * 108px) + Backspace (162px)
        keys.add(
            DynamicHitTargetResolver.KeyGeometry(
                index = idx++,
                char = null,
                left = 0f,
                top = rowHeight * 2f,
                right = 162f,
                bottom = rowHeight * 3f
            )
        )
        val row2 = "zxcvbnm"
        row2.forEachIndexed { col, ch ->
            val left = 162f + col * 108f
            keys.add(
                DynamicHitTargetResolver.KeyGeometry(
                    index = idx++,
                    char = ch,
                    left = left,
                    top = rowHeight * 2f,
                    right = left + 108f,
                    bottom = rowHeight * 3f
                )
            )
        }
        keys.add(
            DynamicHitTargetResolver.KeyGeometry(
                index = idx++,
                char = null,
                left = 918f,
                top = rowHeight * 2f,
                right = 1080f,
                bottom = rowHeight * 3f
            )
        )

        // Row 3: Spacebar (non-letter)
        keys.add(
            DynamicHitTargetResolver.KeyGeometry(
                index = idx,
                char = null,
                left = 0f,
                top = rowHeight * 3f,
                right = 1080f,
                bottom = rowHeight * 4f
            )
        )
        return keys
    }

    private fun List<DynamicHitTargetResolver.KeyGeometry>.keyOf(ch: Char) =
        first { it.char == ch }

    @Test
    fun startStateExcludesImpossibleInitialsIUV() {
        val pred = PinyinNextKeyModel.predict("")
        assertNotNull(pred)
        pred!!
        assertEquals(PinyinNextKeyModel.PredictionState.SYLLABLE_START, pred.state)
        assertFalse(pred.isLegalChar('i'))
        assertFalse(pred.isLegalChar('u'))
        assertFalse(pred.isLegalChar('v'))
        for (c in "abcdefghjklmnopqrstwxyz") {
            assertTrue("Expected $c to be legal syllable start", pred.isLegalChar(c))
            assertTrue(pred.probOf(c) > pred.probOf('i'))
        }
    }

    @Test
    fun afterZFavorsHAndVowelsOnly() {
        val pred = PinyinNextKeyModel.predict("z")!!
        assertEquals(PinyinNextKeyModel.PredictionState.INCOMPLETE_SYLLABLE, pred.state)
        for (c in "aehiou") {
            assertTrue("Expected $c legal after z", pred.isLegalChar(c))
        }
        for (c in "gjbnrtxk") {
            assertFalse("Expected $c not strict continuation after z", pred.isLegalChar(c))
        }
        assertTrue("Expected h to be top continuation after z", pred.probOf('h') > 0.5f)
    }

    @Test
    fun afterZhonOnlyGIsLegal() {
        val pred = PinyinNextKeyModel.predict("zhon")!!
        assertEquals(PinyinNextKeyModel.PredictionState.INCOMPLETE_SYLLABLE, pred.state)
        assertTrue(pred.isLegalChar('g'))
        assertTrue(pred.probOf('g') > 0.95f)
        for (c in "abcdefhijklmnopqrstuvwxyz") {
            assertFalse("Only g should be legal after zhon, got $c", pred.isLegalChar(c))
        }
    }

    @Test
    fun sealedSyllableReturnsToStartState() {
        val pred = PinyinNextKeyModel.predict("zhong")!!
        assertEquals(PinyinNextKeyModel.PredictionState.SYLLABLE_START, pred.state)
        assertFalse(pred.isLegalChar('i'))
        assertFalse(pred.isLegalChar('u'))
        assertFalse(pred.isLegalChar('v'))
    }

    @Test
    fun handlesRimeFormattedPreeditAndSpecialModes() {
        assertEquals("renm", PinyinNextKeyModel.extractActivePinyinTail("中国 ren m"))
        assertEquals("an", PinyinNextKeyModel.extractActivePinyinTail("xi'an"))
        assertEquals("", PinyinNextKeyModel.extractActivePinyinTail("xi'"))
        assertEquals("zho", PinyinNextKeyModel.extractActivePinyinTail("zhong guo", cursor = 3))

        // Special Rime modes and non-pinyin English words should disable dynamic hit-target
        assertNull(PinyinNextKeyModel.predict("v123"))
        assertNull(PinyinNextKeyModel.predict("uabc"))
        assertNull(PinyinNextKeyModel.predict("/rq"))
        assertNull(PinyinNextKeyModel.predict("github"))
        assertNull(PinyinNextKeyModel.predict("android"))
        assertNull(PinyinNextKeyModel.predict("http"))
        assertNull(PinyinNextKeyModel.predict("ABC"))
    }

    @Test
    fun rescuesSlipFromHIntoGOrJAfterZ() {
        val keys = buildQwertyGeometry()
        val g = keys.keyOf('g')
        val j = keys.keyOf('j')
        val h = keys.keyOf('h')
        val pred = PinyinNextKeyModel.predict("z")

        // Slip 22% inside g's right edge (near h)
        val slipLeft = DynamicHitTargetResolver.resolve(
            x = g.right - g.width * 0.22f,
            y = g.centerY,
            keys = keys,
            prediction = pred,
            strength = 60
        )!!
        assertEquals(h.index, slipLeft.selectedIndex)
        assertTrue(slipLeft.redirected)

        // Slip 22% inside j's left edge (near h)
        val slipRight = DynamicHitTargetResolver.resolve(
            x = j.left + j.width * 0.22f,
            y = j.centerY,
            keys = keys,
            prediction = pred,
            strength = 60
        )!!
        assertEquals(h.index, slipRight.selectedIndex)
        assertTrue(slipRight.redirected)

        // Deliberate dead-center tap on g is protected by Core Safe Zone (allows 简拼 "zg")
        val centerG = DynamicHitTargetResolver.resolve(
            x = g.centerX,
            y = g.centerY,
            keys = keys,
            prediction = pred,
            strength = 60
        )!!
        assertEquals(g.index, centerG.selectedIndex)
        assertFalse(centerG.redirected)
    }

    @Test
    fun rescuesClassicWomrnAndNihspTypos() {
        val keys = buildQwertyGeometry()

        // womrn -> women: after "wom", slipping into left edge of 'r' rescues to 'e'
        val r = keys.keyOf('r')
        val e = keys.keyOf('e')
        val resWom = DynamicHitTargetResolver.resolve(
            x = r.left + r.width * 0.25f,
            y = r.centerY,
            keys = keys,
            prediction = PinyinNextKeyModel.predict("wom"),
            strength = 60
        )!!
        assertEquals(e.index, resWom.selectedIndex)
        assertTrue(resWom.redirected)

        // nihsp -> nihao: after "nih", slipping into left edge of 's' rescues to 'a'
        val s = keys.keyOf('s')
        val a = keys.keyOf('a')
        val resNih = DynamicHitTargetResolver.resolve(
            x = s.left + s.width * 0.25f,
            y = s.centerY,
            keys = keys,
            prediction = PinyinNextKeyModel.predict("nih"),
            strength = 60
        )!!
        assertEquals(a.index, resNih.selectedIndex)
        assertTrue(resNih.redirected)

        // after "niha", slipping into left edge of 'p' rescues to 'o'
        val p = keys.keyOf('p')
        val o = keys.keyOf('o')
        val resNiha = DynamicHitTargetResolver.resolve(
            x = p.left + p.width * 0.18f,
            y = p.centerY,
            keys = keys,
            prediction = PinyinNextKeyModel.predict("niha"),
            strength = 60
        )!!
        assertEquals(o.index, resNiha.selectedIndex)
        assertTrue(resNiha.redirected)
    }

    @Test
    fun nonLetterKeysNeverRedirectAndZeroStrengthDisables() {
        val keys = buildQwertyGeometry()
        val g = keys.keyOf('g')
        val space = keys.last()
        val pred = PinyinNextKeyModel.predict("z")

        // Strength = 0 disables redirection
        val disabled = DynamicHitTargetResolver.resolve(
            x = g.right - g.width * 0.15f,
            y = g.centerY,
            keys = keys,
            prediction = pred,
            strength = 0
        )!!
        assertEquals(g.index, disabled.selectedIndex)
        assertFalse(disabled.redirected)

        // Spacebar never redirects
        val spaceHit = DynamicHitTargetResolver.resolve(
            x = space.centerX,
            y = space.top + 5f,
            keys = keys,
            prediction = pred,
            strength = 100
        )!!
        assertEquals(space.index, spaceHit.selectedIndex)
        assertFalse(spaceHit.redirected)
    }

    @Test
    fun touchSessionHandlesOptimisticBufferAndBackspaceBackoff() {
        var fakeNowNs = 1_000_000_000L
        val session = PinyinTouchSession(clockNanos = { fakeNowNs })

        // Type 'z', then redirected 'h'
        session.onLetterCommitted('z', wasRedirected = false)
        assertEquals("z", session.currentComposingText)

        // Delayed engine echo of empty string within 120ms grace must not wipe optimistic 'z'
        fakeNowNs += 10_000_000L
        session.onEnginePreeditUpdate("")
        assertEquals("z", session.currentComposingText)

        // Engine echoes "z"
        fakeNowNs += 10_000_000L
        session.onEnginePreeditUpdate("z")
        assertEquals("z", session.currentComposingText)

        // Type redirected 'h'
        fakeNowNs += 10_000_000L
        session.onLetterCommitted('h', wasRedirected = true)
        assertEquals("zh", session.currentComposingText)

        // User immediately hits Backspace -> backoff activates for next tap!
        session.onBackspace()
        assertEquals("z", session.currentComposingText)
        assertTrue(session.shouldSkipRedirection())
        assertEquals('h', session.currentSuppressedTarget())
        assertNull(session.predict())

        // User re-taps deliberate 'g' -> backoff clears and prediction resumes
        session.onLetterCommitted('g', wasRedirected = false)
        assertFalse(session.shouldSkipRedirection())
        assertNull(session.currentSuppressedTarget())
        assertNotNull(session.predict())
    }
}
