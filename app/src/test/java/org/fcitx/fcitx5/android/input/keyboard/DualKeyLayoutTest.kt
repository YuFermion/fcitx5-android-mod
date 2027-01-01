/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DualKeyLayoutTest {

    @Test
    fun layout18MatchesWanxiangMappingAndWidthBudget() {
        val map = DualKeyKeyboard.representativeMap(KeyboardLayoutMode.Dual18)
        assertEquals(26, map.size)

        val qwerty = "qwertyuiopasdfghjklzxcvbnm"
        val expected18 = "qwwrryuiipassffhjjlzxxvbbm"
        val actual18 = qwerty.map { map[it]!! }.joinToString("")
        assertEquals(expected18, actual18)

        // Verify rows 0..2 sum to ~1.0f width
        for (rowIdx in 0..2) {
            val sum = DualKeyKeyboard.Layout18[rowIdx].sumOf { it.appearance.percentWidth.toDouble() }
            assertTrue("Row $rowIdx width sum $sum should be close to 1.0", abs(sum - 1.0) < 0.01)
        }
    }

    @Test
    fun layout14MatchesWanxiangAndCyimeMappingAndWidthBudget() {
        val map = DualKeyKeyboard.representativeMap(KeyboardLayoutMode.Dual14)
        assertEquals(26, map.size)

        val qwerty = "qwertyuiopasdfghjklzxcvbnm"
        val expected14 = "qqeettuuooaaddggjjlzzccbbm"
        val actual14 = qwerty.map { map[it]!! }.joinToString("")
        assertEquals(expected14, actual14)

        // Verify rows 0..2 sum to ~1.0f width
        for (rowIdx in 0..2) {
            val sum = DualKeyKeyboard.Layout14[rowIdx].sumOf { it.appearance.percentWidth.toDouble() }
            assertTrue("Row $rowIdx width sum $sum should be close to 1.0", abs(sum - 1.0) < 0.01)
        }
    }
}
