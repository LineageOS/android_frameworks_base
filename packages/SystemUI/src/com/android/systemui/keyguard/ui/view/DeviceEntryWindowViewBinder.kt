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
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.compose.ComposeInitializer
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.dagger.AlternateBouncerUiHandler
import com.android.systemui.keyguard.ui.composable.AlternateBouncer
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerDependencies
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import javax.inject.Inject
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Drives the showing and hiding of the device entry window. This includes the alternate bouncer and
 * other device entry animations that require the UI show over all lock screen views, the
 * notification shade, and dialogs.
 */
@SysUISingleton
class DeviceEntryWindowViewBinder
@Inject
constructor(
    @param:Application private val applicationScope: CoroutineScope,
    @param:Application private val context: Context,
    private val alternateBouncerDependencies: AlternateBouncerDependencies,
    private val windowManager: WindowManager,
    @param:AlternateBouncerUiHandler private val uiHandler: Handler,
) : CoreStartable {

    override fun start() {
        if (!SceneContainerFlag.isEnabled) {
            return
        }

        applicationScope.launch {
            alternateBouncerDependencies.viewModel.isVisible.distinctUntilChanged().collect {
                isVisible ->
                if (isVisible) {
                    uiHandler.post {
                        windowManager.addView(
                            createView(),
                            DeviceEntryWindowViewLayoutParams.layoutParams,
                        )
                    }
                }
            }
        }
    }

    private fun createView(): View {
        val root = FrameLayout(context)
        val composeView =
            ComposeView(context).apply {
                setContent {
                    AlternateBouncer(
                        alternateBouncerDependencies = alternateBouncerDependencies,
                        onHideAnimationFinished = {
                            uiHandler.post {
                                if (root.isAttachedToWindow) {
                                    windowManager.removeView(root)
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

        root.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    ComposeInitializer.onAttachedToWindow(
                        root = root,
                        useSeparateThreadUnsafe = true,
                    )
                    root.addView(composeView)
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
}
