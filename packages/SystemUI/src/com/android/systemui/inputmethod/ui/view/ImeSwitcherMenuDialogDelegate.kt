/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.inputmethod.ui.view

import android.content.Context
import android.content.res.Configuration
import android.util.IndentingPrintWriter
import android.util.Slog
import android.view.Gravity
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.Flags
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodManager.IMPickerEntryPoint
import androidx.annotation.MainThread
import com.android.systemui.dump.util.printSection
import com.android.systemui.inputmethod.ui.ImeSwitcherMenuUi
import com.android.systemui.inputmethod.ui.composable.ImeSwitcherMenuContent
import com.android.systemui.inputmethod.ui.composable.LargeScreenImeSwitcherMenuContent
import com.android.systemui.inputmethod.ui.viewmodel.ImeSwitcherMenuViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.Assert
import com.android.systemui.util.dimens.dpToPx
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.StateFlow

/** Default implementation of the IME Switcher Menu UI. */
class ImeSwitcherMenuDialogDelegate
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted("entryPoint") @param:IMPickerEntryPoint private val entryPoint: Int,
    @Assisted("buttonGravity") private val buttonGravity: StateFlow<Int>,
    @Assisted private val viewModelFactory: (context: Context) -> ImeSwitcherMenuViewModel,
    private val sysuiDialogFactory: SystemUIDialogFactory,
) : SystemUIDialog.Delegate, ImeSwitcherMenuUi {

    /** The currently showing IME Switcher Menu dialog, or `null` if no menu is showing. */
    private var currentDialog: SystemUIDialog? = null

    override fun createDialog(): SystemUIDialog {
        Assert.isMainThread()
        currentDialog?.let {
            Slog.w(TAG, "Dialog is already open, dismissing it and creating a new one")
            it.dismiss()
        }
        val dialog =
            if (Flags.imeSwitcherMenuSystemuiStyleUpdate()) {
                sysuiDialogFactory.create(
                    context = context,
                    theme = R.style.Theme_SystemUI_Dialog_ImeSwitcher,
                    dialogDelegate = this,
                ) {
                    LargeScreenImeSwitcherMenuContent(
                        viewModelFactory = viewModelFactory,
                        testTag = UI_TEST_TAG,
                    ) {
                        it.dismiss()
                    }
                }
            } else {
                sysuiDialogFactory.create(context = context, dialogDelegate = this) {
                    ImeSwitcherMenuContent(
                        viewModelFactory = viewModelFactory,
                        testTag = UI_TEST_TAG,
                    ) {
                        it.dismiss()
                    }
                }
            }

        val defaultOffset = DEFAULT_OFFSET_DP.dpToPx(context).toInt()
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.let { window ->
            window.attributes =
                window.attributes.apply {
                    // Use an alternate token for the dialog so that window manager can group the
                    // token with other IME windows based on type vs. grouping based on whichever
                    // token happens to get selected by the system later on.
                    token = dialog.context.windowContextToken
                    gravity = resolveGravity(entryPoint)
                    x = calculatePositionX(this, defaultOffset)
                    y = calculatePositionY(this, defaultOffset, window)
                    privateFlags =
                        privateFlags or
                            LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS or
                            LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS
                    type = LayoutParams.TYPE_INPUT_METHOD_DIALOG
                    // Used for debugging only, not user visible.
                    title = WINDOW_TITLE
                    fitInsetsTypes =
                        fitInsetsTypes or
                            WindowInsets.Type.statusBars() or
                            WindowInsets.Type.navigationBars() or
                            WindowInsets.Type.displayCutout()
                }
        }

        currentDialog = dialog
        return dialog
    }

    override fun onStart(dialog: SystemUIDialog) {
        if (!Flags.imeSwitcherMenuPosition()) return

        val window = dialog.window ?: return
        window.decorView.repeatWhenAttached {
            buttonGravity.collect { updateWindowPosition(window, resolveGravity(entryPoint)) }
        }
    }

    override fun onStop(dialog: SystemUIDialog?) {
        currentDialog = null
    }

    override fun onConfigurationChanged(dialog: SystemUIDialog, configuration: Configuration) {
        if (!Flags.imeSwitcherMenuPosition()) return

        dialog.window?.let { updateWindowPosition(it) }
    }

    private fun updateWindowPosition(window: Window, gravity: Int? = null) {
        val attributes = window.attributes
        var changed = false

        if (gravity != null && attributes.gravity != gravity) {
            attributes.gravity = gravity
            changed = true
        }

        val defaultOffset = DEFAULT_OFFSET_DP.dpToPx(context).toInt()
        val newX = calculatePositionX(attributes, defaultOffset)
        if (attributes.x != newX) {
            attributes.x = newX
            changed = true
        }

        val newY = calculatePositionY(attributes, defaultOffset, window)
        if (attributes.y != newY) {
            attributes.y = newY
            changed = true
        }

        if (changed) {
            window.attributes = attributes
        }
    }

    private fun calculatePositionX(attributes: LayoutParams, defaultOffset: Int): Int {
        if (!Flags.imeSwitcherMenuPosition()) {
            return defaultOffset
        }

        if ((attributes.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL) {
            return 0
        }

        return defaultOffset
    }

    private fun calculatePositionY(
        attributes: LayoutParams,
        defaultOffset: Int,
        window: Window,
    ): Int {
        if (!Flags.imeSwitcherMenuPosition()) {
            return defaultOffset
        }

        if ((attributes.gravity and Gravity.BOTTOM) == Gravity.BOTTOM) {
            val bottomInsets =
                window.windowManager.currentWindowMetrics.windowInsets
                    .getInsets(attributes.fitInsetsTypes)
                    .bottom
            val customOffset = BOTTOM_CUSTOM_OFFSET_DP.dpToPx(context).toInt()
            return maxOf(defaultOffset, customOffset - bottomInsets)
        }

        if ((attributes.gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.CENTER_VERTICAL) {
            return 0
        }

        return defaultOffset
    }

    override fun getWidth(dialog: SystemUIDialog): Int {
        // The base width of the window is set from config_prefDialogWidth. This would be overridden
        // by the first view that has some fixed layout_width set. For Compose the width modifier
        // would not be enforced, and thus limit it to the base width, and the requiredWidthIn
        // modifier would not propagate up the hierarchy, and would lead to clipping the content.
        // TODO(b/469720572): Use WRAP_CONTENT and set width on the outermost Column above once
        //  view-compose measurement is fixed.
        val desiredWidth = SystemUIDialog.calculateDialogWidthWithInsets(dialog, DESIRED_WITH_DP)
        val screenWidth = dialog.context.resources.displayMetrics.widthPixels
        return desiredWidth.coerceAtMost(screenWidth)
    }

    @MainThread
    override fun show() {
        Assert.isMainThread()

        if (isShowing) {
            return
        }

        val dialog = createDialog()
        dialog.show()
    }

    @MainThread
    override fun dismiss() {
        Assert.isMainThread()

        currentDialog?.dismiss()
    }

    /** Whether the IME Switcher Menu is showing. */
    val isShowing: Boolean
        get() = currentDialog?.isShowing == true

    /** Resolves the gravity for the IME Switcher Menu. */
    private fun resolveGravity(@IMPickerEntryPoint entryPoint: Int): Int {
        val gravity =
            if (Flags.imeSwitcherMenuPosition()) {
                when (entryPoint) {
                    InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR -> {
                        buttonGravity.value
                    }
                    InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR -> {
                        Gravity.BOTTOM or Gravity.END
                    }
                    else -> Gravity.CENTER
                }
            } else {
                Gravity.BOTTOM or Gravity.END
            }
        return Gravity.getAbsoluteGravity(gravity, context.resources.configuration.layoutDirection)
    }

    override fun dump(pw: IndentingPrintWriter, description: String) {
        pw.run { printSection("$TAG $description") { println("isShowing: $isShowing") } }
    }

    @AssistedFactory
    interface Factory : ImeSwitcherMenuUi.Factory {

        override fun create(
            context: Context,
            @Assisted("entryPoint") @IMPickerEntryPoint entryPoint: Int,
            @Assisted("buttonGravity") buttonGravity: StateFlow<Int>,
            viewModelFactory: (Context) -> ImeSwitcherMenuViewModel,
        ): ImeSwitcherMenuDialogDelegate
    }

    companion object {

        private const val TAG: String = "ImeSwitcherMenuDialog"

        private const val UI_TEST_TAG: String = "ime_switcher_menu_delegate"

        /** The uniform default offset from the menu to the edge of the screen. */
        private const val DEFAULT_OFFSET_DP = 16

        /**
         * The vertical offset from the menu to the edge of the screen corresponding to
         * [Gravity.BOTTOM].
         */
        private const val BOTTOM_CUSTOM_OFFSET_DP = 80

        /** The desired width of the dialog, in dp units. */
        private const val DESIRED_WITH_DP = 320

        /** The title of the window, used for debugging. */
        private const val WINDOW_TITLE = "IME Switcher Menu"
    }
}
