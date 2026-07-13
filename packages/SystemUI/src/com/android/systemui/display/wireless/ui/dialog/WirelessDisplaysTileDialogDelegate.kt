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

package com.android.systemui.display.wireless.ui.dialog

import android.app.Dialog
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import com.android.compose.theme.PlatformTheme
import com.android.internal.jank.Cuj
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.display.wireless.ui.composable.WirelessConnectedDisplaysTileDialogContent
import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysTileDetailsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.Assert
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

class WirelessDisplaysTileDialogDelegate
@Inject
constructor(
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    @param:Main private val mainCoroutineContext: CoroutineContext,
    private val shadeDisplayContextInteractor: ShadeDialogContextInteractor,
    private val sysUIDialogFactory: SystemUIDialogFactory,
    private val viewModelFactory: WirelessDisplaysTileDetailsViewModel.Factory,
) : SystemUIDialog.Delegate {

    private var currentDialog: SystemUIDialog? = null

    suspend fun showDialog(expandable: Expandable? = null) {
        withContext(mainCoroutineContext) {
            val dialog = createDialog()
            val controller =
                expandable?.dialogTransitionController(
                    cuj = DialogCuj(cujType = Cuj.CUJ_SHADE_DIALOG_OPEN, tag = INTERACTION_JANK_TAG)
                )
            if (expandable == null || controller == null) {
                dialog.show()
            } else if (TransitionAnimator.dynamicTargetResolutionEnabled()) {
                dialogTransitionAnimator.show(
                    dialog = dialog,
                    resolveController = expandable::dialogTransitionController,
                    cuj = controller.cuj,
                )
            } else {
                dialogTransitionAnimator.show(dialog, controller)
            }
        }
    }

    override fun createDialog(): SystemUIDialog {
        Assert.isMainThread()
        currentDialog?.dismiss()
        return sysUIDialogFactory
            .create(context = shadeDisplayContextInteractor.context) { TileDialogContent(it) }
            .also { currentDialog = it }
    }

    @Composable
    private fun TileDialogContent(dialog: Dialog) {
        PlatformTheme {
            val viewModel =
                rememberViewModel(traceName = "WirelessConnectedDisplaysTileDialogContent") {
                    viewModelFactory.create()
                }
            WirelessConnectedDisplaysTileDialogContent(
                viewModel,
                onDoneClick = {
                    dialog.dismiss()
                    currentDialog = null
                },
                onSettingsClick = {
                    // TODO: b/533317736 - implement settings navigation
                },
            )
        }
    }

    companion object {
        @VisibleForTesting
        const val INTERACTION_JANK_TAG = "wireless_connected_displays"
    }
}
