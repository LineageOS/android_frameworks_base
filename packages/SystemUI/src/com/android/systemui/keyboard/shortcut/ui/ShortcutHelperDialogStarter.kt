/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyboard.shortcut.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.res.Configuration
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.LifecycleListener
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.keyboard.shortcut.ui.composable.ShortcutHelper
import com.android.systemui.keyboard.shortcut.ui.composable.ShortcutHelperBottomSheet
import com.android.systemui.keyboard.shortcut.ui.composable.getWidth
import com.android.systemui.keyboard.shortcut.ui.composable.hasExpandedWindowHeight
import com.android.systemui.keyboard.shortcut.ui.viewmodel.ShortcutHelperViewModel
import com.android.systemui.lifecycle.rememberActivated
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.phone.DialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.statusbar.phone.createBottomSheet
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@PerDisplaySingleton
class ShortcutHelperDialogStarter
@Inject
constructor(
    @DisplayAware private val displayScope: CoroutineScope,
    @DisplayAware private val displayContext: Context,
    @DisplayAware private val shortcutHelperViewModel: ShortcutHelperViewModel,
    private val shortcutCustomizationDialogStarterFactory:
        ShortcutCustomizationDialogStarter.Factory,
    private val dialogFactory: SystemUIDialogFactory,
    private val userTracker: UserTracker,
    private val activityStarter: ActivityStarter,
    @Main private val mainDispatcher: CoroutineDispatcher,
) : LifecycleListener {

    @VisibleForTesting var dialog: Dialog? = null
    @VisibleForTesting var isBottomSheet: Boolean? = null

    override fun start() {
        shortcutHelperViewModel.shouldShow
            .map { shouldShow ->
                if (shouldShow) {
                    withContext(mainDispatcher) {
                        dialog = createShortcutHelper().also { it.show() }
                    }
                } else {
                    dialog?.dismiss()
                }
            }
            .launchIn(displayScope)
    }

    private fun createShortcutHelper(): Dialog {
        val shouldUseDialog = Flags.shortcutHelperDialog() && !isCompact(displayContext)
        return if (shouldUseDialog) {
            isBottomSheet = false
            createShortcutHelperDialog()
        } else {
            isBottomSheet = true
            createShortcutHelperBottomSheet()
        }
    }

    private fun createShortcutHelperDialog(): Dialog {
        val dialogDelegate =
            object : DialogDelegate<SystemUIDialog> {
                override fun getWidth(dialog: SystemUIDialog): Int {
                    return SystemUIDialog.calculateDialogWidthWithInsets(
                        dialog,
                        getWidthDp(dialog.context),
                    )
                }

                override fun getHeight(dialog: SystemUIDialog): Int {
                    return WindowManager.LayoutParams.WRAP_CONTENT
                }

                override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean {
                    return false
                }

                override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
                    super.onCreate(dialog, savedInstanceState)
                    dialog.window?.apply { setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL) }
                }
            }
        return dialogFactory
            .create(
                context = displayContext,
                dialogDelegate = dialogDelegate,
                content = { dialog ->
                    val shortcutsUiState by
                        shortcutHelperViewModel.shortcutsUiState.collectAsStateWithLifecycle()
                    val shortcutCustomizationDialogStarter =
                        rememberActivated(traceName = "shortcutCustomizationDialogStarter") {
                            shortcutCustomizationDialogStarterFactory.create(displayContext)
                        }
                    ShortcutHelper(
                        modifier =
                            Modifier.fillMaxWidth().thenIf(hasExpandedWindowHeight()) {
                                Modifier.fillMaxHeight(DIALOG_MAX_HEIGHT_RATIO)
                            },
                        shortcutsUiState = shortcutsUiState,
                        onKeyboardSettingsClicked = { onKeyboardSettingsClicked(dialog) },
                        onSearchQueryChanged = { shortcutHelperViewModel.onSearchQueryChanged(it) },
                        onShortcutCustomizationRequested = {
                            shortcutCustomizationDialogStarter.onShortcutCustomizationRequested(it)
                        },
                        onCustomizationModeToggled = { isCustomizing ->
                            shortcutHelperViewModel.toggleCustomizationMode(isCustomizing)
                        },
                        isDialog = true,
                        onClose = { dialog.dismiss() },
                    )
                    dialog.setOnDismissListener { shortcutHelperViewModel.onViewClosed() }
                    dialog.setTitle(stringResource(R.string.shortcut_helper_title))
                },
            )
            .apply {
                val window = window ?: return@apply
                window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                window.addPrivateFlags(PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS)
            }
    }

    private fun createShortcutHelperBottomSheet(): Dialog {
        return dialogFactory
            .createBottomSheet(
                content = { dialog ->
                    val shortcutsUiState by
                        shortcutHelperViewModel.shortcutsUiState.collectAsStateWithLifecycle()
                    val shortcutCustomizationDialogStarter =
                        rememberActivated(traceName = "shortcutCustomizationDialogStarter") {
                            shortcutCustomizationDialogStarterFactory.create(displayContext)
                        }
                    ShortcutHelper(
                        modifier =
                            Modifier.width(getWidth()).thenIf(hasExpandedWindowHeight()) {
                                Modifier.fillMaxHeight(0.72f)
                            },
                        shortcutsUiState = shortcutsUiState,
                        onKeyboardSettingsClicked = { onKeyboardSettingsClicked(dialog) },
                        onSearchQueryChanged = { shortcutHelperViewModel.onSearchQueryChanged(it) },
                        onShortcutCustomizationRequested = {
                            shortcutCustomizationDialogStarter.onShortcutCustomizationRequested(it)
                        },
                        onCustomizationModeToggled = { isCustomizing ->
                            shortcutHelperViewModel.toggleCustomizationMode(isCustomizing)
                        },
                    )
                    dialog.setOnDismissListener { shortcutHelperViewModel.onViewClosed() }
                    dialog.setTitle(stringResource(R.string.shortcut_helper_title))
                },
                maxWidth = ShortcutHelperBottomSheet.LargeScreenWidthLandscape,
                shouldStashTaskbar = false,
                context = displayContext,
                theme = R.style.Theme_SystemUI_KeyboardShortcutHelper,
            )
            .apply {
                val window = window ?: return@apply
                window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                window.addPrivateFlags(PRIVATE_FLAG_ALLOW_ACTION_KEY_EVENTS)
            }
    }

    private fun onKeyboardSettingsClicked(dialog: Dialog) {
        try {
            activityStarter.startActivity(
                Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS).addFlags(FLAG_ACTIVITY_NEW_TASK),
                /* dismissShade= */ true,
                /* animationController = */ null,
                /* showOverLockscreenWhenLocked = */ false,
                UserHandle.CURRENT,
            )
        } catch (e: ActivityNotFoundException) {
            // From the Settings docs: In some cases, a matching Activity may not exist, so ensure
            // you safeguard against this.
            e.printStackTrace()
            return
        }
        dialog.dismiss()
    }

    private fun isCompact(context: Context): Boolean {
        val configuration = context.resources.configuration
        return configuration.screenWidthDp < COMPACT_WIDTH_BREAKPOINT ||
            configuration.screenHeightDp < COMPACT_HEIGHT_BREAKPOINT
    }

    private fun getWidthDp(context: Context): Int {
        val configuration = context.resources.configuration
        return if (isCompact(context)) {
            DEFAULT_WIDTH_DP
        } else {
            if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                LARGE_SCREEN_WIDTH_LANDSCAPE_DP
            } else {
                LARGE_SCREEN_WIDTH_PORTRAIT_DP
            }
        }
    }

    companion object {
        private const val DIALOG_MAX_HEIGHT_RATIO = 0.83f
        @VisibleForTesting const val COMPACT_WIDTH_BREAKPOINT = 600
        @VisibleForTesting const val COMPACT_HEIGHT_BREAKPOINT = 480
        @VisibleForTesting const val DEFAULT_WIDTH_DP = 412
        @VisibleForTesting const val LARGE_SCREEN_WIDTH_PORTRAIT_DP = 704
        @VisibleForTesting const val LARGE_SCREEN_WIDTH_LANDSCAPE_DP = 960
    }
}
