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

package com.android.systemui.screencapture.ui

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Region
import android.view.ViewTreeObserver.InternalInsetsInfo
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip as CameraTooltipModel
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraTransformationViewModel
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraViewModel
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureOverlayUiDialogViewModel
import com.android.systemui.statusbar.phone.EdgeToEdgeDialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.view.listenToComputeInternalInsets
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@ScreenCaptureScope
class ScreenCaptureOverlayUiDialog
@Inject
constructor(
    @param:Application private val context: Context,
    private val dialogFactory: SystemUIDialogFactory,
    private val dialogViewModelFactory: ScreenCaptureOverlayUiDialogViewModel.Factory,
    private val cameraViewModelFactory: ScreenCaptureCameraViewModel.Factory,
    private val cameraTransformationViewModel: ScreenCaptureCameraTransformationViewModel.Factory,
) {

    private fun setupWindow(window: Window) {
        window.attributes =
            window.attributes.apply {
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                title = "ScreenCaptureOverlayUi"
                format = PixelFormat.TRANSLUCENT
            }
        with(window) {
            addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            )
            addPrivateFlags(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
            setWindowAnimations(-1)
        }
    }

    @Composable
    private fun DialogContent(window: Window) {
        val cameraTouchableRegion = remember { Region() }
        LaunchedEffect(window.decorView.viewTreeObserver) {
            window.decorView.viewTreeObserver.listenToComputeInternalInsets {
                setTouchableInsets(InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
                touchableRegion.op(cameraTouchableRegion, Region.Op.UNION)
            }
        }
        ScreenCaptureOverlayUi(
            cameraViewModelFactory = cameraViewModelFactory,
            cameraTransformationViewModelFactory = cameraTransformationViewModel,
            cameraTouchableRegion = cameraTouchableRegion,
            tooltip = CameraTooltipModel.Invisible,
            onDismissTooltip = {},
            modifier = Modifier.fillMaxSize(),
        )
    }

    /**
     * Shows the UI and suspends until it's dismissed. Cancelling the suspension dismisses the UI
     */
    suspend fun show(): Unit = suspendCancellableCoroutine { invocation ->
        val dialogViewModel = dialogViewModelFactory.create()
        val dialog =
            dialogFactory
                .create(
                    context = context,
                    theme = R.style.Theme_SystemUI_Dialog_ScreenCapture,
                    dialogDelegate =
                        EdgeToEdgeDialogDelegate(
                            shouldDismissOnShadeCollapse = false,
                            touchEvent = { _, event -> dialogViewModel.onTouchEvent(event) },
                        ),
                    dismissOnDeviceLock = false,
                    isTransient = true,
                ) {
                    LaunchedEffect(dialogViewModel) { dialogViewModel.activate() }
                    DialogContent(it.window!!)
                }
                .apply {
                    setupWindow(window!!)
                    setCancelable(false)
                    setCanceledOnTouchOutside(false)
                }
        dialog.setOnDismissListener {
            if (invocation.isActive) {
                invocation.resume(Unit)
            }
        }
        dialog.show()
        invocation.invokeOnCancellation { dialog.dismissWithoutAnimation() }
    }
}
