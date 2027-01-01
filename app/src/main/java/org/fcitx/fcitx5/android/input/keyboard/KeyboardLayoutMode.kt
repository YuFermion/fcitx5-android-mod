/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard

import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceEnum

enum class KeyboardLayoutMode(
    override val stringRes: Int,
    val keyboardName: String
) : ManagedPreferenceEnum {
    Qwerty26(R.string.keyboard_layout_qwerty26, TextKeyboard.Name),
    Dual18(R.string.keyboard_layout_dual18, DualKeyKeyboard.Name18),
    Dual14(R.string.keyboard_layout_dual14, DualKeyKeyboard.Name14);
}
