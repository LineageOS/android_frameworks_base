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

package com.android.systemui.media.dialog.ui

import android.content.Context
import android.os.Bundle
import android.os.UserHandle
import android.view.Gravity
import android.view.WindowInsets
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.theme.PlatformTheme
import com.android.internal.logging.InstanceId
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.dialog.MediaOutputDialogDelegate
import com.android.systemui.media.dialog.MediaSwitchingType
import com.android.systemui.media.dialog.ui.composable.MediaOutputDialogContent
import com.android.systemui.media.dialog.ui.composable.MediaOutputTheme
import com.android.systemui.media.dialog.ui.viewmodel.MediaOutputViewModel
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * A [SystemUIDialog.Delegate] implementation for the Compose-based Media Output Switcher Dialog.
 */
class MediaOutputSwitcherDialogDelegate
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted private val onDialogEventListener: MediaOutputDialogDelegate.OnDialogEventListener?,
    @Assisted private val analyticsInstanceId: InstanceId,
    @Assisted(PACKAGE_NAME) private val packageName: String?,
    @Assisted private val token: android.media.session.MediaSession.Token?,
    @Assisted private val userHandle: android.os.UserHandle,
    @Assisted private val mediaSwitchingType: MediaSwitchingType?,
    @Assisted(USE_SYSTEM_COLORS) private val useSystemColors: Boolean,
    @Assisted(ABOVE_STATUS_BAR) private val aboveStatusBar: Boolean,
    private val systemUIDialogFactory: SystemUIDialogFactory,
    private val viewModelFactory: MediaOutputViewModel.Factory,
) : SystemUIDialog.Delegate {

    private var currentDialog: SystemUIDialog? = null

    override fun createDialog(): SystemUIDialog {
        val dialog =
            systemUIDialogFactory.create(
                context = context,
                theme = R.style.Theme_SystemUI_Dialog_Media,
                dialogDelegate = this,
            ) {
                val viewModel =
                    rememberViewModel("MediaOutputSwitcherDialog") {
                        viewModelFactory.create(
                            packageName,
                            token,
                            userHandle,
                            mediaSwitchingType,
                            useSystemColors,
                            analyticsInstanceId,
                        )
                    }

                val uiState by
                    viewModel.uiStateFlow.collectAsStateWithLifecycle(
                        initialValue = viewModel.getInitialState()
                    )

                PlatformTheme {
                    MediaOutputTheme(seedColors = uiState.seedColors) {
                        MediaOutputDialogContent(
                            uiState = uiState,
                            onQuickAccessButtonClick = viewModel::onQuickAccessButtonClick,
                            onGroupExpandClick = viewModel::toggleGroupList,
                            onOngoingSessionClick = viewModel::onOngoingSessionButtonClick,
                        )
                    }
                }
            }

        currentDialog = dialog

        return dialog
    }

    fun dismiss() {
        currentDialog?.dismiss()
    }

    @AssistedFactory
    interface Factory {
        fun create(
            context: Context,
            onDialogEventListener: MediaOutputDialogDelegate.OnDialogEventListener?,
            analyticsInstanceId: InstanceId,
            @Assisted(PACKAGE_NAME) packageName: String?,
            token: android.media.session.MediaSession.Token?,
            userHandle: UserHandle,
            mediaSwitchingType: MediaSwitchingType?,
            @Assisted(USE_SYSTEM_COLORS) useSystemColors: Boolean,
            @Assisted(ABOVE_STATUS_BAR) aboveStatusBar: Boolean,
        ): MediaOutputSwitcherDialogDelegate
    }

    override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
        super.onCreate(dialog, savedInstanceState)
        dialog.window?.let { window ->
            val lp =
                window.attributes.apply {
                    gravity = Gravity.CENTER
                    setFitInsetsTypes(
                        WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                    )
                    setFitInsetsSides(WindowInsets.Side.all())
                    setFitInsetsIgnoringVisibility(true)
                }
            window.attributes = lp
        }

        val title =
            when (mediaSwitchingType) {
                MediaSwitchingType.INPUT -> R.string.media_input_dialog_accessibility_title
                MediaSwitchingType.ALL -> R.string.media_output_and_input_dialog_accessibility_title
                else -> R.string.media_output_dialog_accessibility_title
            }
        dialog.setTitle(title)
        onDialogEventListener?.onCreate(dialog)
    }

    override fun onStop(dialog: SystemUIDialog) {
        onDialogEventListener?.onStop(dialog)
        currentDialog = null
        super.onStop(dialog)
    }

    companion object {
        private const val ABOVE_STATUS_BAR = "above_status_bar"
        private const val USE_SYSTEM_COLORS = "use_system_colors"
        private const val PACKAGE_NAME = "package_name"
    }
}
