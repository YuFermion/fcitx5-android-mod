/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import androidx.annotation.Keep
import androidx.core.view.allViews
import androidx.core.view.children
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.core.KeyState
import org.fcitx.fcitx5.android.core.KeyStates
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.keyboard.hit.DynamicHitTargetResolver
import org.fcitx.fcitx5.android.input.keyboard.hit.PinyinTouchSession
import org.fcitx.fcitx5.android.input.popup.PopupAction
import splitties.views.imageResource

@SuppressLint("ViewConstructor")
class TextKeyboard(
    context: Context,
    theme: Theme
) : BaseKeyboard(context, theme, Layout) {

    enum class CapsState { None, Once, Lock }

    companion object {
        const val Name = "Text"

        internal fun isFullPinyinInputMethod(ime: InputMethodEntry): Boolean {
            val icon = ime.icon
            val subIcon = ime.subMode.icon
            val subLabel = ime.subMode.label
            // Explicitly exclude Latin/English direct modes and non-full-pinyin Chinese schemas
            if (
                icon == "fcitx_rime_latin" ||
                icon == "fcitx_rime_disable" ||
                subIcon == "fcitx_rime_latin" ||
                subIcon == "fcitx_mozc_direct" ||
                subLabel == "A" ||
                subLabel == "Ａ" ||
                subLabel.equals("En", ignoreCase = true)
            ) {
                return false
            }
            if (
                icon == "fcitx-shuangpin" ||
                icon == "fcitx-wubi" ||
                icon == "fcitx-wbpy" ||
                icon == "fcitx-cangjie" ||
                icon == "fcitx-chewing" ||
                icon == "fcitx-ziranma" ||
                icon == "fcitx-zhengma" ||
                icon == "fcitx-dianbaoma"
            ) {
                return false
            }
            return ime.uniqueName == "rime" ||
                ime.uniqueName == "pinyin" ||
                icon == "fcitx-rime" ||
                icon == "fcitx-pinyin" ||
                ime.languageCode.startsWith("zh")
        }

        val Layout: List<List<KeyDef>> = listOf(
            listOf(
                AlphabetKey("Q", "1"),
                AlphabetKey("W", "2"),
                AlphabetKey("E", "3"),
                AlphabetKey("R", "4"),
                AlphabetKey("T", "5"),
                AlphabetKey("Y", "6"),
                AlphabetKey("U", "7"),
                AlphabetKey("I", "8"),
                AlphabetKey("O", "9"),
                AlphabetKey("P", "0")
            ),
            listOf(
                AlphabetKey("A", "@"),
                AlphabetKey("S", "*"),
                AlphabetKey("D", "+"),
                AlphabetKey("F", "-"),
                AlphabetKey("G", "="),
                AlphabetKey("H", "/"),
                AlphabetKey("J", "#"),
                AlphabetKey("K", "("),
                AlphabetKey("L", ")")
            ),
            listOf(
                CapsKey(),
                AlphabetKey("Z", "'"),
                AlphabetKey("X", ":"),
                AlphabetKey("C", "\""),
                AlphabetKey("V", "?"),
                AlphabetKey("B", "!"),
                AlphabetKey("N", "~"),
                AlphabetKey("M", "\\"),
                BackspaceKey()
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
    }

    val caps: ImageKeyView by lazy { findViewById(R.id.button_caps) }
    val backspace: ImageKeyView by lazy { findViewById(R.id.button_backspace) }
    val quickphrase: ImageKeyView by lazy { findViewById(R.id.button_quickphrase) }
    val lang: ImageKeyView by lazy { findViewById(R.id.button_lang) }
    val space: TextKeyView by lazy { findViewById(R.id.button_space) }
    val `return`: ImageKeyView by lazy { findViewById(R.id.button_return) }

    private val showLangSwitchKey = AppPrefs.getInstance().keyboard.showLangSwitchKey

    @Keep
    private val showLangSwitchKeyListener = ManagedPreference.OnChangeListener<Boolean> { _, v ->
        updateLangSwitchKey(v)
    }

    private val keepLettersUppercase by AppPrefs.getInstance().keyboard.keepLettersUppercase
    private val dynamicHitEnabled by AppPrefs.getInstance().keyboard.pinyinDynamicHitTarget
    private val dynamicHitStrength by AppPrefs.getInstance().keyboard.pinyinDynamicHitStrength

    private val touchSession = PinyinTouchSession()
    private val pendingRedirectedChars = mutableSetOf<Char>()
    private var isChinesePinyinContext = true
    private var isRestrictedField = false

    private var keyGeometryDirty = true
    private val cachedKeyViews = mutableListOf<KeyView>()
    private val cachedKeyRects = mutableListOf<Rect>()
    private val cachedGeometries = mutableListOf<DynamicHitTargetResolver.KeyGeometry>()

    private val shouldUseDynamicHit: Boolean
        get() = dynamicHitEnabled &&
            dynamicHitStrength > 0 &&
            isChinesePinyinContext &&
            !isRestrictedField &&
            capsState == CapsState.None

    init {
        updateLangSwitchKey(showLangSwitchKey.getValue())
        showLangSwitchKey.registerOnChangeListener(showLangSwitchKeyListener)
    }

    private val textKeys: List<TextKeyView> by lazy {
        allViews.filterIsInstance(TextKeyView::class.java).toList()
    }

    private var capsState: CapsState = CapsState.None

    private fun transformAlphabet(c: String): String {
        return when (capsState) {
            CapsState.None -> c.lowercase()
            else -> c.uppercase()
        }
    }

    private var punctuationMapping: Map<String, String> = mapOf()
    private fun transformPunctuation(p: String) = punctuationMapping.getOrDefault(p, p)

    override fun shouldInterceptTouches(): Boolean = dynamicHitEnabled && dynamicHitStrength > 0

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        keyGeometryDirty = true
    }

    private fun ensureKeyGeometries() {
        if (!keyGeometryDirty) return
        cachedKeyViews.clear()
        cachedKeyRects.clear()
        cachedGeometries.clear()
        val rowHitRect = Rect()
        var idx = 0
        for (row in keyRows) {
            row.getHitRect(rowHitRect)
            for (child in row.children) {
                val kv = child as? KeyView ?: continue
                if (kv.visibility != View.VISIBLE) continue
                val keyRect = Rect()
                kv.getHitRect(keyRect)
                keyRect.offset(rowHitRect.left, rowHitRect.top)
                val letter = (kv.def as? KeyDef.Appearance.AltText)?.displayText
                    ?.takeIf { it.length == 1 && it[0].isLetter() }
                    ?.get(0)?.lowercaseChar()
                cachedKeyViews.add(kv)
                cachedKeyRects.add(keyRect)
                cachedGeometries.add(
                    DynamicHitTargetResolver.KeyGeometry(
                        index = idx,
                        char = letter,
                        left = keyRect.left.toFloat(),
                        top = keyRect.top.toFloat(),
                        right = keyRect.right.toFloat(),
                        bottom = keyRect.bottom.toFloat()
                    )
                )
                idx++
            }
        }
        keyGeometryDirty = false
    }

    override fun findTouchTarget(event: MotionEvent, pointerIndex: Int): TouchTarget? {
        if (!shouldUseDynamicHit) {
            return super.findTouchTarget(event, pointerIndex)
        }
        val prediction = touchSession.predict()
            ?: return super.findTouchTarget(event, pointerIndex)
        ensureKeyGeometries()
        if (cachedGeometries.isEmpty()) {
            return super.findTouchTarget(event, pointerIndex)
        }
        val x0 = event.getX(pointerIndex)
        val y0 = event.getY(pointerIndex)
        val resolution = DynamicHitTargetResolver.resolve(
            x = x0,
            y = y0,
            keys = cachedGeometries,
            prediction = prediction,
            strength = dynamicHitStrength,
            suppressedTargetChar = touchSession.currentSuppressedTarget()
        ) ?: return super.findTouchTarget(event, pointerIndex)

        val selectedView = cachedKeyViews[resolution.selectedIndex]
        val selectedRect = cachedKeyRects[resolution.selectedIndex]
        if (resolution.redirected) {
            cachedGeometries[resolution.selectedIndex].char?.let { pendingRedirectedChars.add(it) }
        }
        return createTouchTarget(x0, y0, selectedView, selectedRect, resolution.redirected)
    }

    override fun onAction(action: KeyAction, source: KeyActionListener.Source) {
        var transformed = action
        when (action) {
            is KeyAction.FcitxKeyAction -> when (source) {
                KeyActionListener.Source.Keyboard -> {
                    when (capsState) {
                        CapsState.None -> {
                            transformed = action.copy(act = action.act.lowercase())
                            val actStr = transformed.act
                            if (actStr.length == 1 && actStr[0] in 'a'..'z') {
                                val ch = actStr[0]
                                val wasRedirected = pendingRedirectedChars.remove(ch)
                                touchSession.onLetterCommitted(ch, wasRedirected)
                            } else if (actStr.length == 1 && actStr[0] == '\'') {
                                touchSession.onBoundaryChar('\'')
                            } else {
                                touchSession.reset()
                            }
                        }
                        CapsState.Once -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.Shift)
                            )
                            touchSession.reset()
                            switchCapsState()
                        }
                        CapsState.Lock -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.CapsLock)
                            )
                            touchSession.reset()
                        }
                    }
                }
                KeyActionListener.Source.Popup -> {
                    touchSession.reset()
                    if (capsState == CapsState.Once) {
                        switchCapsState()
                    }
                }
            }
            is KeyAction.SymAction -> {
                if (action.sym.sym == FcitxKeyMapping.FcitxKey_BackSpace) {
                    touchSession.onBackspace()
                } else {
                    touchSession.reset()
                }
            }
            is KeyAction.CapsAction -> switchCapsState(action.lock)
            is KeyAction.CommitAction,
            is KeyAction.DeleteSelectionAction,
            is KeyAction.QuickPhraseAction,
            is KeyAction.UnicodeAction -> {
                touchSession.reset()
            }
            else -> {}
        }
        super.onAction(transformed, source)
    }

    override fun onAttach() {
        capsState = CapsState.None
        pendingRedirectedChars.clear()
        touchSession.reset()
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    override fun onDetach() {
        pendingRedirectedChars.clear()
        touchSession.reset()
        super.onDetach()
    }

    override fun onReturnDrawableUpdate(returnDrawable: Int) {
        `return`.img.imageResource = returnDrawable
    }

    override fun onPunctuationUpdate(mapping: Map<String, String>) {
        punctuationMapping = mapping
        updatePunctuationKeys()
    }

    override fun onInputMethodUpdate(ime: InputMethodEntry) {
        isChinesePinyinContext = isFullPinyinInputMethod(ime)
        pendingRedirectedChars.clear()
        touchSession.reset()
        space.mainText.text = buildString {
            append(ime.displayName)
            ime.subMode.run { label.ifEmpty { name.ifEmpty { null } } }?.let { append(" ($it)") }
        }
        if (capsState != CapsState.None) {
            switchCapsState()
        }
    }

    override fun onPreeditUpdate(preedit: String, cursor: Int) {
        touchSession.onEnginePreeditUpdate(preedit, cursor)
    }

    override fun onPreeditEmptyUpdate(empty: Boolean) {
        touchSession.onEnginePreeditEmpty(empty)
    }

    override fun onInputContextUpdate(isRestrictedField: Boolean) {
        this.isRestrictedField = isRestrictedField
        if (isRestrictedField) {
            pendingRedirectedChars.clear()
            touchSession.reset()
        }
    }

    private fun transformPopupPreview(c: String): String {
        if (c.length != 1) return c
        if (c[0].isLetter()) return transformAlphabet(c)
        return transformPunctuation(c)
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
                    is KeyDef.Popup.Keyboard.Explicit -> action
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
        keyGeometryDirty = true
    }

    private fun updateAlphabetKeys() {
        textKeys.forEach {
            if (it.def !is KeyDef.Appearance.AltText) return
            it.mainText.text = it.def.displayText.let { str ->
                if (str.length != 1 || !str[0].isLetter()) return@forEach
                if (keepLettersUppercase) str.uppercase() else transformAlphabet(str)
            }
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
                    if (str[0].run { isLetter() || isWhitespace() }) return@forEach
                    transformPunctuation(str)
                }
            }
        }
    }

}