/*
 * Copyright (C) 2026 The Android Open Source Project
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
import android.graphics.Rect
import android.util.IndentingPrintWriter
import android.util.Slog
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.view.WindowManagerPolicyConstants
import android.view.inputmethod.Flags
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodManager.IMPickerEntryPoint
import androidx.annotation.MainThread
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.dump.util.printSection
import com.android.systemui.inputmethod.ui.ImeSwitcherMenuUi
import com.android.systemui.inputmethod.ui.composable.ImeSwitcherMenuContent
import com.android.systemui.inputmethod.ui.composable.LargeScreenImeSwitcherMenuContent
import com.android.systemui.inputmethod.ui.viewmodel.ImeSwitcherMenuViewModel
import com.android.systemui.navigationbar.NavigationModeController
import com.android.systemui.res.R
import com.android.systemui.statusbar.core.StatusBarForDesktop
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.Assert
import com.android.systemui.util.dimens.dpToPx
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Large-screen implementation of the IME Switcher Menu UI. */
class LargeScreenImeSwitcherMenuDialogDelegate
constructor(
    private val context: Context,
    @param:IMPickerEntryPoint private val entryPoint: Int,
    private val buttonGravity: StateFlow<Int>,
    private val viewModelFactory: (context: Context) -> ImeSwitcherMenuViewModel,
    private val sysuiDialogFactory: SystemUIDialogFactory,
    private val navigationModeController: NavigationModeController,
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
            if (Flags.imeSwitcherMenuSystemuiStyleUpdateDesktop()) {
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

        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.let {
            it.attributes =
                it.attributes.apply {
                    // Use an alternate token for the dialog so that window manager can group the
                    // token with other IME windows based on type vs. grouping based on whichever
                    // token happens to get selected by the system later on.
                    token = dialog.context.windowContextToken
                    gravity = resolveGravity(entryPoint)
                    x = resolveOffsetX(entryPoint, this)
                    y = resolveOffsetY(entryPoint, this)
                    windowAnimations = resolveAnimation(entryPoint)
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
                    if (entryPoint == InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP) {
                        flags = flags and LayoutParams.FLAG_DIM_BEHIND.inv()
                    }
                }
        }

        currentDialog = dialog
        return dialog
    }

    override fun onTouchEvent(dialog: SystemUIDialog, motionEvent: MotionEvent): Boolean {
        if (motionEvent.action != MotionEvent.ACTION_DOWN) {
            return false
        }
        val contentView = dialog.window?.findViewById<View>(android.R.id.content) ?: return false
        val location = IntArray(2)
        contentView.getLocationInWindow(location)
        val rect =
            Rect(
                location[0],
                location[1],
                location[0] + contentView.width,
                location[1] + contentView.height,
            )
        if (!rect.contains(motionEvent.x.toInt(), motionEvent.y.toInt())) {
            dialog.cancel()
            return true
        }
        return false
    }

    override fun onStop(dialog: SystemUIDialog?) {
        currentDialog = null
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

    override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean {
        return false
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

    override fun dump(pw: IndentingPrintWriter, description: String) {
        pw.run { printSection("$TAG $description") { println("isShowing: $isShowing") } }
    }

    private fun isTopEndAligned(@IMPickerEntryPoint entryPoint: Int): Boolean =
        entryPoint == InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP ||
            entryPoint == InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS

    private fun resolveGravity(@IMPickerEntryPoint entryPoint: Int): Int {
        val gravity =
            if (Flags.imeSwitcherMenuPosition()) {
                when (entryPoint) {
                    InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP,
                    InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS -> {
                        Gravity.TOP or Gravity.END
                    }
                    InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR -> {
                        buttonGravity.value
                    }
                    InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR -> {
                        Gravity.BOTTOM or Gravity.END
                    }
                    else -> {
                        Gravity.CENTER
                    }
                }
            } else {
                if (isTopEndAligned(entryPoint)) {
                    Gravity.TOP or Gravity.END
                } else {
                    // TODO(532875500): delete NavigationModeController.getNavigationMode after flag
                    // imeSwitcherMenuPosition is rolled out.
                    val mode = navigationModeController.navigationMode
                    if (mode == WindowManagerPolicyConstants.NAV_BAR_MODE_3BUTTON) {
                        Gravity.BOTTOM or Gravity.START
                    } else {
                        Gravity.BOTTOM or Gravity.END
                    }
                }
            }
        return Gravity.getAbsoluteGravity(gravity, context.resources.configuration.layoutDirection)
    }

    private fun resolveOffsetX(@IMPickerEntryPoint entryPoint: Int, attributes: LayoutParams): Int {
        val offsetDp =
            (if (isTopEndAligned(entryPoint)) TOP_END_HORIZONTAL_OFFSET_DP else DEFAULT_OFFSET_DP)
                .dpToPx(context)
                .toInt()

        if (!Flags.imeSwitcherMenuPosition()) {
            return offsetDp
        }

        if ((attributes.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL) {
            return 0
        }

        return offsetDp
    }

    private fun resolveOffsetY(@IMPickerEntryPoint entryPoint: Int, attributes: LayoutParams): Int {
        val offsetDp =
            (if (isTopEndAligned(entryPoint)) TOP_END_VERTICAL_OFFSET_DP else DEFAULT_OFFSET_DP)
                .dpToPx(context)
                .toInt()

        if (!Flags.imeSwitcherMenuPosition()) {
            return offsetDp
        }

        if ((attributes.gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.CENTER_VERTICAL) {
            return 0
        }

        return offsetDp
    }

    private fun resolveAnimation(@IMPickerEntryPoint entryPoint: Int): Int {
        return if (isTopEndAligned(entryPoint)) com.android.internal.R.style.Animation_DropDownDown
        else 0 // Use default window animation
    }

    @SysUISingleton
    class Factory
    @Inject
    constructor(
        private val desktopInteractor: DesktopInteractor,
        private val sysuiDialogFactory: SystemUIDialogFactory,
        private val navigationModeController: NavigationModeController,
    ) : ImeSwitcherMenuUi.Factory {

        override fun create(
            context: Context,
            @IMPickerEntryPoint entryPoint: Int,
            buttonGravity: StateFlow<Int>,
            viewModelFactory: (context: Context) -> ImeSwitcherMenuViewModel,
        ): ImeSwitcherMenuUi {
            val useLargeScreenLayout =
                desktopInteractor.useDesktopStatusBar.value &&
                    StatusBarForDesktop.isEnabled &&
                    android.view.inputmethod.Flags.imeSwitcherMenuLargeScreen()

            return if (useLargeScreenLayout) {
                LargeScreenImeSwitcherMenuDialogDelegate(
                    context,
                    entryPoint,
                    buttonGravity,
                    viewModelFactory,
                    sysuiDialogFactory,
                    navigationModeController,
                )
            } else {
                ImeSwitcherMenuDialogDelegate(
                    context,
                    entryPoint,
                    buttonGravity,
                    viewModelFactory,
                    sysuiDialogFactory,
                )
            }
        }
    }

    companion object {

        private const val TAG: String = "LargeScreenImeSwitcherMenuDialog"

        private const val UI_TEST_TAG: String = "large_screen_ime_switcher_menu_delegate"

        /**
         * The horizontal offset from the menu to the edge of the screen corresponding to
         * [Gravity.END] for Quick Settings and Status bar chip.
         */
        private const val TOP_END_HORIZONTAL_OFFSET_DP = 24

        /**
         * The vertical offset from the menu to the edge of the screen corresponding to
         * [Gravity.TOP] for Quick Settings and Status bar chip.
         */
        private const val TOP_END_VERTICAL_OFFSET_DP = 0

        /** The uniform default offset from the menu to the edge of the screen. */
        private const val DEFAULT_OFFSET_DP = 16

        /** The desired width of the dialog, in dp units. */
        private const val DESIRED_WITH_DP = 320

        /** The title of the window, used for debugging. */
        private const val WINDOW_TITLE = "IME Switcher Menu"
    }
}
