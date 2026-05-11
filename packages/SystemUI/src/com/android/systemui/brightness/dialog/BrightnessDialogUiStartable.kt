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

package com.android.systemui.brightness.dialog

import com.android.systemui.CoreStartable
import com.android.systemui.brightness.dialog.shared.flag.BrightnessSystemUiDialogFlag
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.brightness.dialog.ui.BrightnessSystemUiDialog
import com.android.systemui.brightness.dialog.ui.viewmodel.BrightnessDialogVisibilityViewModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * A [CoreStartable] responsible for setting up the UI layer of the [BrightnessSystemUiDialog]
 *
 * This listens for changes to [BrightnessDialogVisibilityViewModel.state], and launches the dialog
 * when the state changes to [BrightnessDialogVisibilityModel.Visible]
 */
@SysUISingleton
class BrightnessDialogUiStartable
@Inject
constructor(
    @param:Background private val backgroundScope: CoroutineScope,
    private val viewModel: BrightnessDialogVisibilityViewModel,
    private val brightnessSystemUiDialogFactory: BrightnessSystemUiDialog.Factory,
    @param:Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : CoreStartable {

    override fun start() {
        if (!BrightnessSystemUiDialogFlag.isEnabled) return
        backgroundScope.launch {
            snapshotFlowBuilder
                .snapshotFlow { viewModel.state }
                .distinctUntilChanged()
                // collectLatest ensures that when the state changes, the previous
                // showBrightnessDialog coroutine is cancelled, which in turn dismisses the dialog
                // via invokeOnCancellation.
                .collectLatest { state ->
                    if (state is BrightnessDialogVisibilityModel.Visible) {
                        showBrightnessDialog(
                            state.triggeredByBrightnessKey,
                            state.triggerWindowToken,
                        )
                    }
                }
        }
    }

    private suspend fun showBrightnessDialog(
        triggeredByBrightnessKey: Boolean,
        triggerWindowToken: android.os.IBinder?,
    ): Unit =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                val dialog =
                    brightnessSystemUiDialogFactory
                        .create(
                            triggeredByBrightnessKey,
                            triggerWindowToken,
                            viewModel.isExpandedAudioTileDetailsEnabled,
                        )
                        .createDialog()

                dialog.setOnDismissListener {
                    if (continuation.isActive) {
                        viewModel.hide()
                        continuation.resume(Unit)
                    }
                }
                dialog.show()
                continuation.invokeOnCancellation { dialog.dismiss() }
            }
        }
}
