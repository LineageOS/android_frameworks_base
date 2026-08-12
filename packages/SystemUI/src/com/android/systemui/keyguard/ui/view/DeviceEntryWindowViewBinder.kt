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

package com.android.systemui.keyguard.ui.view

import android.content.Context
import android.os.Handler
import android.os.SystemProperties
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.compose.ComposeInitializer
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.dagger.AlternateBouncerUiHandler
import com.android.systemui.keyguard.ui.composable.DeviceEntryOverlay
import com.android.systemui.keyguard.ui.composable.Overlay
import com.android.systemui.keyguard.ui.composable.OverlayWindowState
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryWindowViewModel
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.dagger.DeviceEntryLog
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import javax.inject.Inject
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.launch

/**
 * Drives the showing, hiding, and touch consuming ability of the device entry window. This window
 * is used to show [DeviceEntryOverlay]s over all lock screen views, the notification shade, and
 * dialogs.
 */
@SysUISingleton
class DeviceEntryWindowViewBinder
@Inject
constructor(
    @param:Application private val applicationScope: CoroutineScope,
    @param:Application private val context: Context,
    private val windowViewModel: DeviceEntryWindowViewModel,
    private val windowManager: WindowManager,
    @param:AlternateBouncerUiHandler private val uiHandler: Handler,
    @param:DeviceEntryLog private val logBuffer: LogBuffer,
) : CoreStartable {

    override fun start() {
        if (!SceneContainerFlag.isEnabled || windowViewModel.overlays.isEmpty()) {
            return
        }

        applicationScope.launch {
            windowViewModel.windowState.collect { (shouldAddWindow, shouldConsumeTouches) ->
                uiHandler.post {
                    updateOrAddWindow(
                        shouldAddWindow = shouldAddWindow,
                        shouldConsumeTouches = shouldConsumeTouches,
                    )
                }
            }
        }
    }

    private fun updateOrAddWindow(shouldAddWindow: Boolean, shouldConsumeTouches: Boolean) {
        if (!shouldAddWindow) return

        if (!isWindowAdded()) {
            logBuffer.log(
                TAG,
                LogLevel.DEBUG,
                { bool1 = shouldConsumeTouches },
                { "Adding DeviceEntryView window to WindowManager, consumeTouches=$bool1" },
            )
            val newView = createView()
            view = newView
            val lp = DeviceEntryWindowViewLayoutParams.getLayoutParams(shouldConsumeTouches)
            windowManager.addView(newView, lp)
        } else {
            updateViewLayout(shouldConsumeTouches)
        }
    }

    private fun updateViewLayout(shouldConsumeTouches: Boolean) {
        view?.let { root ->
            if (root.isAttachedToWindow) {
                val targetLp =
                    DeviceEntryWindowViewLayoutParams.getLayoutParams(shouldConsumeTouches)
                val currentLp = root.layoutParams as WindowManager.LayoutParams
                if (currentLp.flags != targetLp.flags) {
                    logBuffer.log(
                        TAG,
                        LogLevel.DEBUG,
                        { bool1 = shouldConsumeTouches },
                        { "Updating DeviceEntryView flags in WindowManager, consumeTouches=$bool1" },
                    )
                    windowManager.updateViewLayout(root, targetLp)
                }
            }
        }
    }

    private fun createView(): View {
        val root = FrameLayout(context)
        val sortedOverlays = windowViewModel.overlays
        var pendingRemoval = false

        val composeView =
            ComposeView(context).apply {
                setContent {
                    val windowState by
                        windowViewModel.windowState.collectAsStateWithLifecycle(
                            initialValue =
                                DeviceEntryWindowViewModel.WindowState(
                                    shouldAddWindow = false,
                                    shouldConsumeTouches = false,
                                )
                        )

                    // Track active showing state for each overlay in a Compose state map.
                    // Key = DeviceEntryOverlay, Value = true if visible/animating, false
                    // if fully (and not animating) hidden.
                    val isOverlayShowingMap = remember {
                        mutableStateMapOf<DeviceEntryOverlay, Boolean>().apply {
                            for (overlay in sortedOverlays) {
                                put(overlay, false)
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        for (overlay in sortedOverlays) {
                            val overlayWindowState by
                                overlay.windowState.collectAsStateWithLifecycle(
                                    initialValue =
                                        OverlayWindowState(
                                            shouldAddWindow = false,
                                            shouldConsumeTouches = false, /* unused */
                                        )
                                )

                            if (overlayWindowState.shouldAddWindow) {
                                isOverlayShowingMap[overlay] = true
                            }

                            val isVisibleOrAnimating =
                                overlayWindowState.shouldAddWindow ||
                                    isOverlayShowingMap[overlay] == true

                            if (isVisibleOrAnimating) {
                                overlay.Overlay(
                                    onHideOverlayFinished = {
                                        if (isActiveIlluminationEnabled()) {
                                            // TODO: fix race condition b/543145665

                                            // Mark this overlay as completely hidden after its exit
                                            // animation completes.
                                            isOverlayShowingMap[overlay] = false

                                            // Check if none of the overlays are showing (ie: all
                                            // hidden)
                                            val areAllOverlaysHidden =
                                                isOverlayShowingMap.values.none { isShowing ->
                                                    isShowing
                                                }

                                            logBuffer.log(
                                                TAG,
                                                LogLevel.DEBUG,
                                                {
                                                    str1 = overlay.toString()
                                                    bool1 = areAllOverlaysHidden
                                                    bool2 = windowState.shouldAddWindow
                                                },
                                                {
                                                    "onHideOverlayFinished: overlay=$str1 allHidden=$bool1 shouldAdd=$bool2"
                                                },
                                            )

                                            uiHandler.post {
                                                // Detach window ONLY if no overlay requires the
                                                // window AND all overlay exit animations have
                                                // completed.
                                                if (
                                                    !windowState.shouldAddWindow &&
                                                        areAllOverlaysHidden
                                                ) {
                                                    logBuffer.log(
                                                        TAG,
                                                        LogLevel.DEBUG,
                                                        "Removing DeviceEntryView window from WindowManager",
                                                    )
                                                    view = null
                                                    if (root.isAttachedToWindow) {
                                                        windowManager.removeView(root)
                                                    } else {
                                                        pendingRemoval = true
                                                    }
                                                }
                                            }
                                        } else {
                                            // When activeIllumination isn't enabled, there's only
                                            // one overlay, so we can always remove the window when
                                            // the single overlay is hidden.
                                            uiHandler.post {
                                                logBuffer.log(
                                                    TAG,
                                                    LogLevel.DEBUG,
                                                    "Removing DeviceEntryView window from WindowManager",
                                                )
                                                view = null
                                                if (root.isAttachedToWindow) {
                                                    windowManager.removeView(root)
                                                } else {
                                                    pendingRemoval = true
                                                }
                                            }
                                        }
                                    },
                                    coroutineContext =
                                        if (Flags.alternateBouncerHandlerThread()) {
                                            uiHandler.asCoroutineDispatcher()
                                        } else {
                                            EmptyCoroutineContext
                                        },
                                )
                            }
                        }
                    }
                }
            }

        root.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    ComposeInitializer.onAttachedToWindow(
                        root = root,
                        useSeparateThreadUnsafe = true,
                    )
                    root.addView(composeView)

                    if (pendingRemoval) {
                        windowManager.removeView(root)
                    } else {
                        updateViewLayout(windowViewModel.windowState.value.shouldConsumeTouches)
                    }
                }

                override fun onViewDetachedFromWindow(v: View) {
                    root.removeView(composeView)
                    ComposeInitializer.onDetachedFromWindow(root)
                    root.removeOnAttachStateChangeListener(this)
                }
            }
        )

        return root
    }

    private fun isWindowAdded(): Boolean {
        return view != null
    }

    private var view: View? = null

    private fun isActiveIlluminationEnabled(): Boolean {
        return SystemProperties.getBoolean(
            "persist.com.google.hardware.biometrics.face.exp1.enabled",
            false,
        )
    }

    private companion object {
        private const val TAG = "DeviceEntryWindowViewBinder"
    }
}
