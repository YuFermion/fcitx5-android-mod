/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import androidx.transition.Slide
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.CapabilityFlag
import org.fcitx.fcitx5.android.core.CapabilityFlags
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.core.FormattedText
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.input.bar.KawaiiBarComponent
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcastReceiver
import org.fcitx.fcitx5.android.input.broadcast.ReturnKeyDrawableComponent
import org.fcitx.fcitx5.android.input.dependency.fcitx
import org.fcitx.fcitx5.android.input.dependency.inputMethodService
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.picker.PickerWindow
import org.fcitx.fcitx5.android.input.popup.PopupActionListener
import org.fcitx.fcitx5.android.input.popup.PopupComponent
import org.fcitx.fcitx5.android.input.wm.EssentialWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.mechdancer.dependency.manager.must
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

class KeyboardWindow : InputWindow.SimpleInputWindow<KeyboardWindow>(), EssentialWindow,
    InputBroadcastReceiver {

    private val service by manager.inputMethodService()
    private val fcitx by manager.fcitx()
    private val theme by manager.theme()
    private val commonKeyActionListener: CommonKeyActionListener by manager.must()
    private val windowManager: InputWindowManager by manager.must()
    private val popup: PopupComponent by manager.must()
    private val bar: KawaiiBarComponent by manager.must()
    private val returnKeyDrawable: ReturnKeyDrawableComponent by manager.must()

    companion object : EssentialWindow.Key {
        private fun isTextKeyboardName(name: String): Boolean =
            name == TextKeyboard.Name ||
                name == DualKeyKeyboard.Name18 ||
                name == DualKeyKeyboard.Name14

        internal fun isRestrictedTextField(info: EditorInfo, capFlags: CapabilityFlags): Boolean {
            if (capFlags.has(CapabilityFlag.Password)) return true
            val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
            if (inputClass != InputType.TYPE_CLASS_TEXT) return false
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_URI
        }
    }

    override val key: EssentialWindow.Key
        get() = KeyboardWindow

    override fun enterAnimation(lastWindow: InputWindow) = Slide().apply {
        slideEdge = Gravity.BOTTOM
    }.takeIf {
        // disable animation switching between picker
        lastWindow !is PickerWindow
    }

    override fun exitAnimation(nextWindow: InputWindow) =
        super.exitAnimation(nextWindow).takeIf {
            // disable animation switching between picker
            nextWindow !is PickerWindow
        }

    private lateinit var keyboardView: FrameLayout

    private val keyboards: HashMap<String, BaseKeyboard> by lazy {
        hashMapOf(
            TextKeyboard.Name to TextKeyboard(context, theme),
            DualKeyKeyboard.Name18 to DualKeyKeyboard(context, theme, KeyboardLayoutMode.Dual18),
            DualKeyKeyboard.Name14 to DualKeyKeyboard(context, theme, KeyboardLayoutMode.Dual14),
            NumberKeyboard.Name to NumberKeyboard(context, theme)
        )
    }
    private var currentKeyboardName = ""
    private var lastSymbolType: String by AppPrefs.getInstance().internal.lastSymbolLayout

    private val layoutModePref = AppPrefs.getInstance().keyboard.keyboardLayoutMode
    private val autoSwitch26Pref = AppPrefs.getInstance().keyboard.autoSwitch26OnEnglish

    private var isChinesePinyinIme = true
    private var isRestrictedField = false
    private var lastInputPanelPreedit = ""
    private var lastClientPreedit = ""

    @Keep
    private val layoutModeChangeListener = ManagedPreference.OnChangeListener<KeyboardLayoutMode> { _, _ ->
        if (::keyboardView.isInitialized && isTextKeyboardName(currentKeyboardName)) {
            switchLayout(resolvePrimaryKeyboardName(), remember = false)
        }
    }

    @Keep
    private val autoSwitch26ChangeListener = ManagedPreference.OnChangeListener<Boolean> { _, _ ->
        if (::keyboardView.isInitialized && isTextKeyboardName(currentKeyboardName)) {
            switchLayout(resolvePrimaryKeyboardName(), remember = false)
        }
    }

    private val currentKeyboard: BaseKeyboard? get() = keyboards[currentKeyboardName]

    private fun resolvePrimaryKeyboardName(): String {
        val preferred = layoutModePref.getValue()
        if (preferred == KeyboardLayoutMode.Qwerty26) {
            return TextKeyboard.Name
        }
        if (autoSwitch26Pref.getValue() && (isRestrictedField || !isChinesePinyinIme)) {
            return TextKeyboard.Name
        }
        return preferred.keyboardName
    }

    private val keyActionListener = KeyActionListener { it, source ->
        when (it) {
            is KeyAction.LayoutSwitchAction -> {
                val target = if (it.act == TextKeyboard.Name) resolvePrimaryKeyboardName() else it.act
                switchLayout(target)
            }
            is KeyAction.SetLayoutModeAction -> {
                layoutModePref.setValue(it.mode)
                switchLayout(resolvePrimaryKeyboardName(), remember = false)
            }
            else -> {
                commonKeyActionListener.listener.onKeyAction(it, source)
            }
        }
    }

    private val popupActionListener: PopupActionListener by lazy {
        popup.listener
    }

    // This will be called EXACTLY ONCE
    override fun onCreateView(): View {
        keyboardView = context.frameLayout(R.id.keyboard_view)
        layoutModePref.registerOnChangeListener(layoutModeChangeListener)
        autoSwitch26Pref.registerOnChangeListener(autoSwitch26ChangeListener)
        isChinesePinyinIme = TextKeyboard.isFullPinyinInputMethod(
            fcitx.runImmediately { inputMethodEntryCached }
        )
        attachLayout(resolvePrimaryKeyboardName())
        return keyboardView
    }

    private fun detachCurrentLayout() {
        currentKeyboard?.also {
            it.onDetach()
            keyboardView.removeView(it)
            it.keyActionListener = null
            it.popupActionListener = null
        }
    }

    private fun attachLayout(target: String) {
        currentKeyboardName = target
        currentKeyboard?.let {
            it.keyActionListener = keyActionListener
            it.popupActionListener = popupActionListener
            keyboardView.apply { add(it, lParams(matchParent, matchParent)) }
            it.onAttach()
            it.onInputContextUpdate(isRestrictedField)
            it.onReturnDrawableUpdate(returnKeyDrawable.resourceId)
            it.onInputMethodUpdate(fcitx.runImmediately { inputMethodEntryCached })
        }
    }

    fun switchLayout(to: String, remember: Boolean = true) {
        val target = to.ifEmpty { lastSymbolType }
        ContextCompat.getMainExecutor(service).execute {
            if (keyboards.containsKey(target)) {
                if (remember && !isTextKeyboardName(target)) {
                    lastSymbolType = target
                }
                if (target == currentKeyboardName) return@execute
                detachCurrentLayout()
                attachLayout(target)
                if (windowManager.isAttached(this)) {
                    notifyBarLayoutChanged()
                }
            } else {
                if (remember) {
                    lastSymbolType = PickerWindow.Key.Symbol.name
                }
                windowManager.attachWindow(PickerWindow.Key.Symbol)
            }
        }
    }

    override fun onStartInput(info: EditorInfo, capFlags: CapabilityFlags) {
        isRestrictedField = isRestrictedTextField(info, capFlags)
        lastInputPanelPreedit = ""
        lastClientPreedit = ""
        val targetLayout = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> NumberKeyboard.Name
            InputType.TYPE_CLASS_PHONE -> NumberKeyboard.Name
            else -> resolvePrimaryKeyboardName()
        }
        currentKeyboard?.onInputContextUpdate(isRestrictedField)
        switchLayout(targetLayout, remember = false)
    }

    override fun onImeUpdate(ime: InputMethodEntry) {
        isChinesePinyinIme = TextKeyboard.isFullPinyinInputMethod(ime)
        if (::keyboardView.isInitialized && isTextKeyboardName(currentKeyboardName)) {
            val desired = resolvePrimaryKeyboardName()
            if (desired != currentKeyboardName) {
                switchLayout(desired, remember = false)
            }
        }
        currentKeyboard?.onInputMethodUpdate(ime)
    }

    override fun onInputPanelUpdate(data: FcitxEvent.InputPanelEvent.Data) {
        val panelPreedit = data.preedit.toString()
        lastInputPanelPreedit = panelPreedit
        if (panelPreedit.isNotEmpty()) {
            currentKeyboard?.onPreeditUpdate(panelPreedit, data.preedit.cursor)
        } else if (lastClientPreedit.isEmpty()) {
            currentKeyboard?.onPreeditUpdate("", 0)
        }
    }

    override fun onClientPreeditUpdate(data: FormattedText) {
        val clientText = data.toString()
        lastClientPreedit = clientText
        if (lastInputPanelPreedit.isEmpty()) {
            if (clientText.isEmpty() || clientText.any { it in 'a'..'z' || it in 'A'..'Z' }) {
                currentKeyboard?.onPreeditUpdate(clientText, data.cursor)
            }
        }
    }

    override fun onPreeditEmptyStateUpdate(empty: Boolean) {
        if (empty) {
            lastInputPanelPreedit = ""
            lastClientPreedit = ""
        }
        currentKeyboard?.onPreeditEmptyUpdate(empty)
    }

    override fun onPunctuationUpdate(mapping: Map<String, String>) {
        currentKeyboard?.onPunctuationUpdate(mapping)
    }

    override fun onReturnKeyDrawableUpdate(resourceId: Int) {
        currentKeyboard?.onReturnDrawableUpdate(resourceId)
    }

    override fun onAttached() {
        currentKeyboard?.let {
            it.keyActionListener = keyActionListener
            it.popupActionListener = popupActionListener
            it.onAttach()
            it.onInputContextUpdate(isRestrictedField)
        }
        notifyBarLayoutChanged()
    }

    override fun onDetached() {
        currentKeyboard?.let {
            it.onDetach()
            it.keyActionListener = null
            it.popupActionListener = null
        }
        popup.dismissAll()
    }

    // Call this when
    // 1) the keyboard window was newly attached
    // 2) currently keyboard window is attached and switchLayout was used
    private fun notifyBarLayoutChanged() {
        bar.onKeyboardLayoutSwitched(currentKeyboardName == NumberKeyboard.Name)
    }
}