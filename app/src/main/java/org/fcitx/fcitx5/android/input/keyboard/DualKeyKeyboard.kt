/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import androidx.annotation.Keep
import androidx.core.view.allViews
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.core.KeyState
import org.fcitx.fcitx5.android.core.KeyStates
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.AutoScaleTextView
import org.fcitx.fcitx5.android.input.popup.PopupAction
import splitties.views.imageResource

/**
 * Dual-key keyboard supporting 18-key (recommended for Full Pinyin) and 14-key (large keys) layouts.
 *
 * Tap emits the merged group's representative letter (compatible with Wanxiang & rime-ice 18/14 algebra);
 * horizontal left/right swipe emits exact left/right letters for single-character disambiguation;
 * vertical swipe preserves number/punctuation input; long-press shows exact letters & symbol popup.
 */
@SuppressLint("ViewConstructor")
class DualKeyKeyboard(
    context: Context,
    theme: Theme,
    val layoutMode: KeyboardLayoutMode
) : BaseKeyboard(context, theme, layoutForMode(layoutMode)) {

    enum class CapsState { None, Once, Lock }

    companion object {
        const val Name18 = "Dual18"
        const val Name14 = "Dual14"

        /**
         * Wanxiang / standard 18-key QWERTY dual layout:
         * Mapping: qwertyuiopasdfghjklzxcvbnm -> qwwrryuiipassffhjjlzxxvbbm
         * Independent high-frequency keys: Q, Y, U, P, A, H, L, Z, V, M
         * Merged pairs: WE(w), RT(r), IO(i), SD(s), FG(f), JK(j), XC(x), BN(b)
         */
        val Layout18: List<List<KeyDef>> = listOf(
            listOf(
                AlphabetKey("Q", "1", percentWidth = 1f / 7f),
                DualAlphabetKey("W", "E", "2", percentWidth = 1f / 7f),
                DualAlphabetKey("R", "T", "3", percentWidth = 1f / 7f),
                AlphabetKey("Y", "4", percentWidth = 1f / 7f),
                AlphabetKey("U", "5", percentWidth = 1f / 7f),
                DualAlphabetKey("I", "O", "6", percentWidth = 1f / 7f),
                AlphabetKey("P", "7", percentWidth = 1f / 7f)
            ),
            listOf(
                AlphabetKey("A", "8", percentWidth = 1f / 6f),
                DualAlphabetKey("S", "D", "9", percentWidth = 1f / 6f),
                DualAlphabetKey("F", "G", "0", percentWidth = 1f / 6f),
                AlphabetKey("H", "-", percentWidth = 1f / 6f),
                DualAlphabetKey("J", "K", "(", percentWidth = 1f / 6f),
                AlphabetKey("L", ")", percentWidth = 1f / 6f)
            ),
            listOf(
                CapsKey(percentWidth = 0.13f),
                AlphabetKey("Z", "'", percentWidth = 0.148f),
                DualAlphabetKey("X", "C", ":", percentWidth = 0.148f),
                AlphabetKey("V", "?", percentWidth = 0.148f),
                DualAlphabetKey("B", "N", "!", percentWidth = 0.148f),
                AlphabetKey("M", "~", percentWidth = 0.148f),
                BackspaceKey(percentWidth = 0.13f)
            ),
            listOf(
                LayoutSwitchKey(
                    "?123",
                    "",
                    popup = layoutModeSwitchMenuPopup()
                ),
                CommaKey(0.1f, KeyDef.Appearance.Variant.Alternative),
                LanguageKey(),
                SpaceKey(),
                SymbolKey(".", 0.1f, KeyDef.Appearance.Variant.Alternative),
                ReturnKey()
            )
        )

        /**
         * Standard 14-key QWERTY dual layout (iFlytek / Wanxiang / CyIME):
         * Mapping: qwertyuiopasdfghjklzxcvbnm -> qqeettuuooaaddggjjlzzccbbm
         * Merged pairs: QW(q), ER(e), TY(t), UI(u), OP(o), AS(a), DF(d), GH(g), JK(j), ZX(z), CV(c), BN(b)
         * Independent keys: L, M
         */
        val Layout14: List<List<KeyDef>> = listOf(
            listOf(
                DualAlphabetKey("Q", "W", "1", percentWidth = 0.2f),
                DualAlphabetKey("E", "R", "2", percentWidth = 0.2f),
                DualAlphabetKey("T", "Y", "3", percentWidth = 0.2f),
                DualAlphabetKey("U", "I", "4", percentWidth = 0.2f),
                DualAlphabetKey("O", "P", "5", percentWidth = 0.2f)
            ),
            listOf(
                DualAlphabetKey("A", "S", "6", percentWidth = 0.2f),
                DualAlphabetKey("D", "F", "7", percentWidth = 0.2f),
                DualAlphabetKey("G", "H", "8", percentWidth = 0.2f),
                DualAlphabetKey("J", "K", "9", percentWidth = 0.2f),
                AlphabetKey("L", "0", percentWidth = 0.2f)
            ),
            listOf(
                CapsKey(percentWidth = 0.14f),
                DualAlphabetKey("Z", "X", "'", percentWidth = 0.18f),
                DualAlphabetKey("C", "V", "?", percentWidth = 0.18f),
                DualAlphabetKey("B", "N", "!", percentWidth = 0.18f),
                AlphabetKey("M", "/", percentWidth = 0.18f),
                BackspaceKey(percentWidth = 0.14f)
            ),
            listOf(
                LayoutSwitchKey(
                    "?123",
                    "",
                    popup = layoutModeSwitchMenuPopup()
                ),
                CommaKey(0.1f, KeyDef.Appearance.Variant.Alternative),
                LanguageKey(),
                SpaceKey(),
                SymbolKey(".", 0.1f, KeyDef.Appearance.Variant.Alternative),
                ReturnKey()
            )
        )

        fun layoutForMode(mode: KeyboardLayoutMode): List<List<KeyDef>> = when (mode) {
            KeyboardLayoutMode.Dual14 -> Layout14
            else -> Layout18
        }

        /**
         * Pure representative mapping lookup (also verified by unit tests against Wanxiang/Rime algebra).
         */
        fun representativeMap(mode: KeyboardLayoutMode): Map<Char, Char> {
            val map = linkedMapOf<Char, Char>()
            for (row in layoutForMode(mode)) {
                for (key in row) {
                    when (key) {
                        is AlphabetKey -> {
                            val ch = key.character[0].lowercaseChar()
                            map[ch] = ch
                        }
                        is DualAlphabetKey -> {
                            val rep = key.representative[0].lowercaseChar()
                            map[key.leftChar[0].lowercaseChar()] = rep
                            map[key.rightChar[0].lowercaseChar()] = rep
                        }
                    }
                }
            }
            return map
        }
    }

    val caps: ImageKeyView by lazy { findViewById(R.id.button_caps) }
    val backspace: ImageKeyView by lazy { findViewById(R.id.button_backspace) }
    val lang: ImageKeyView by lazy { findViewById(R.id.button_lang) }
    val space: TextKeyView by lazy { findViewById(R.id.button_space) }
    val `return`: ImageKeyView by lazy { findViewById(R.id.button_return) }

    private val showLangSwitchKey = AppPrefs.getInstance().keyboard.showLangSwitchKey

    @Keep
    private val showLangSwitchKeyListener = ManagedPreference.OnChangeListener<Boolean> { _, v ->
        updateLangSwitchKey(v)
    }

    private val keepLettersUppercase by AppPrefs.getInstance().keyboard.keepLettersUppercase

    private val textKeys: List<TextKeyView> by lazy {
        allViews.filterIsInstance(TextKeyView::class.java).toList()
    }

    private var capsState: CapsState = CapsState.None
    private var punctuationMapping: Map<String, String> = mapOf()

    init {
        updateLangSwitchKey(showLangSwitchKey.getValue())
        showLangSwitchKey.registerOnChangeListener(showLangSwitchKeyListener)
        textKeys.forEach { keyView ->
            if (keyView.def is KeyDef.Appearance.AltText && keyView.def.displayText.length > 1) {
                keyView.mainText.scaleMode = AutoScaleTextView.Mode.Proportional
            }
        }
    }

    private fun transformAlphabet(c: String): String {
        return when (capsState) {
            CapsState.None -> c.lowercase()
            else -> c.uppercase()
        }
    }

    private fun transformPunctuation(p: String) = punctuationMapping.getOrDefault(p, p)

    private fun isLetterDisplay(str: String): Boolean =
        str.isNotEmpty() && str.all { it.isLetter() || it == ' ' } && str.any { it.isLetter() }

    override fun onAction(action: KeyAction, source: KeyActionListener.Source) {
        var transformed = action
        when (action) {
            is KeyAction.FcitxKeyAction -> when (source) {
                KeyActionListener.Source.Keyboard -> {
                    when (capsState) {
                        CapsState.None -> {
                            transformed = action.copy(act = action.act.lowercase())
                        }
                        CapsState.Once -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.Shift)
                            )
                            switchCapsState()
                        }
                        CapsState.Lock -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.CapsLock)
                            )
                        }
                    }
                }
                KeyActionListener.Source.Popup -> {
                    if (capsState == CapsState.Once) {
                        switchCapsState()
                    }
                }
            }
            is KeyAction.CapsAction -> switchCapsState(action.lock)
            else -> {}
        }
        super.onAction(transformed, source)
    }

    override fun onAttach() {
        capsState = CapsState.None
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    override fun onReturnDrawableUpdate(returnDrawable: Int) {
        `return`.img.imageResource = returnDrawable
    }

    override fun onPunctuationUpdate(mapping: Map<String, String>) {
        punctuationMapping = mapping
        updatePunctuationKeys()
    }

    override fun onInputMethodUpdate(ime: InputMethodEntry) {
        val badge = when (layoutMode) {
            KeyboardLayoutMode.Dual14 -> context.getString(R.string.layout_short_14)
            else -> context.getString(R.string.layout_short_18)
        }
        space.mainText.text = buildString {
            append(ime.displayName)
            ime.subMode.run { label.ifEmpty { name.ifEmpty { null } } }?.let { append(" ($it)") }
            append(" · ")
            append(badge)
        }
        if (capsState != CapsState.None) {
            switchCapsState()
        }
    }

    private fun transformPopupPreview(c: String): String {
        if (isLetterDisplay(c)) return transformAlphabet(c)
        if (c.length == 1) return transformPunctuation(c)
        return c
    }

    override fun onPopupAction(action: PopupAction) {
        val newAction = when (action) {
            is PopupAction.PreviewAction -> action.copy(content = transformPopupPreview(action.content))
            is PopupAction.PreviewUpdateAction -> action.copy(content = transformPopupPreview(action.content))
            is PopupAction.ShowKeyboardAction -> {
                when (action.keyboard) {
                    is KeyDef.Popup.Keyboard.Preset -> {
                        val label = action.keyboard.label
                        if (label.length == 1 && label[0].isLetter())
                            action.copy(
                                keyboard = action.keyboard.copy(label = transformAlphabet(label))
                            )
                        else action
                    }
                    is KeyDef.Popup.Keyboard.Explicit -> {
                        val transformed = Array(action.keyboard.items.size) { i ->
                            val item = action.keyboard.items[i]
                            if (item.length == 1 && item[0].isLetter()) transformAlphabet(item)
                            else item
                        }
                        action.copy(keyboard = KeyDef.Popup.Keyboard.Explicit(transformed))
                    }
                }
            }
            else -> action
        }
        super.onPopupAction(newAction)
    }

    private fun switchCapsState(lock: Boolean = false) {
        capsState =
            if (lock) {
                when (capsState) {
                    CapsState.Lock -> CapsState.None
                    else -> CapsState.Lock
                }
            } else {
                when (capsState) {
                    CapsState.None -> CapsState.Once
                    else -> CapsState.None
                }
            }
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    private fun updateCapsButtonIcon() {
        caps.img.apply {
            imageResource = when (capsState) {
                CapsState.None -> R.drawable.ic_capslock_none
                CapsState.Once -> R.drawable.ic_capslock_once
                CapsState.Lock -> R.drawable.ic_capslock_lock
            }
        }
    }

    private fun updateLangSwitchKey(visible: Boolean) {
        lang.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun updateAlphabetKeys() {
        textKeys.forEach {
            if (it.def !is KeyDef.Appearance.AltText) return@forEach
            val str = it.def.displayText
            if (!isLetterDisplay(str)) return@forEach
            it.mainText.text = if (keepLettersUppercase) str.uppercase() else transformAlphabet(str)
        }
    }

    private fun updatePunctuationKeys() {
        textKeys.forEach {
            if (it is AltTextKeyView) {
                it.def as KeyDef.Appearance.AltText
                it.altText.text = transformPunctuation(it.def.altText)
            } else {
                it.def as KeyDef.Appearance.Text
                it.mainText.text = it.def.displayText.let { str ->
                    if (str.isEmpty() || str[0].run { isLetter() || isWhitespace() }) return@forEach
                    transformPunctuation(str)
                }
            }
        }
    }
}
