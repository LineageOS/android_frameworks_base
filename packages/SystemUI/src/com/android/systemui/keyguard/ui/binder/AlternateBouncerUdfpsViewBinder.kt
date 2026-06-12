/*
 * Copyright (C) 2023 The Android Open Source Project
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
 *
 */

package com.android.systemui.keyguard.ui.binder

import android.content.res.ColorStateList
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.Flags
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerUdfpsIconViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope

object AlternateBouncerUdfpsViewBinder {

    /** Updates UI for the UDFPS icon on the alternate bouncer. */
    @JvmStatic
    fun bind(
        view: DeviceEntryIconView,
        viewModel: AlternateBouncerUdfpsIconViewModel,
        coroutineContext: CoroutineContext = EmptyCoroutineContext,
    ) {
        if (!Flags.alternateBouncerHandlerThread()) {
            check(coroutineContext == EmptyCoroutineContext) {
                "coroutineContext must be empty but was $coroutineContext"
            }
        }
        val fgIconView = view.iconView
        val bgView = view.bgView

        view.repeatWhenAttached(
            coroutineContext = coroutineContext,
            assertOnUiThread = coroutineContext == EmptyCoroutineContext,
        ) {
            repeatOnLifecycleOrRunInCoroutineScope(
                canRepeatOnLifecycle = !Flags.alternateBouncerHandlerThread()
            ) {
                view.alpha = 0f

                launch("$TAG#viewModel.accessibilityDelegateHint") {
                    viewModel.accessibilityDelegateHint.collect { hint ->
                        view.accessibilityHintType = hint
                        if (hint != DeviceEntryIconView.AccessibilityHintType.NONE) {
                            view.setOnClickListener { viewModel.onTapped() }
                        } else {
                            view.setOnClickListener(null)
                        }
                    }
                }

                if (SceneContainerFlag.isEnabled) {
                    view.alpha = 1f
                } else {
                    launch("$TAG#viewModel.alpha") { viewModel.alpha.collect { view.alpha = it } }
                }
            }
        }

        fgIconView.repeatWhenAttached(
            coroutineContext = coroutineContext,
            assertOnUiThread = coroutineContext == EmptyCoroutineContext,
        ) {
            repeatOnLifecycleOrRunInCoroutineScope(
                canRepeatOnLifecycle = !Flags.alternateBouncerHandlerThread()
            ) {
                viewModel.fgViewModel.collect { fgViewModel ->
                    fgIconView.setImageState(
                        view.getIconState(fgViewModel.type, fgViewModel.useAodVariant),
                        /* merge */ false,
                    )
                    fgIconView.imageTintList = ColorStateList.valueOf(fgViewModel.tint)
                    fgIconView.setPadding(
                        fgViewModel.padding,
                        fgViewModel.padding,
                        fgViewModel.padding,
                        fgViewModel.padding,
                    )
                }
            }
        }

        bgView.visibility = View.VISIBLE
        bgView.repeatWhenAttached(
            coroutineContext = coroutineContext,
            assertOnUiThread = coroutineContext == EmptyCoroutineContext,
        ) {
            repeatOnLifecycleOrRunInCoroutineScope(
                canRepeatOnLifecycle = !Flags.alternateBouncerHandlerThread()
            ) {
                launch("$TAG#viewModel.bgColor") {
                    viewModel.bgColor.collect { color ->
                        bgView.imageTintList = ColorStateList.valueOf(color)
                    }
                }
                launch("$TAG#viewModel.bgAlpha") {
                    viewModel.bgAlpha.collect { alpha -> bgView.alpha = alpha }
                }
            }
        }
    }

    private suspend inline fun LifecycleOwner.repeatOnLifecycleOrRunInCoroutineScope(
        canRepeatOnLifecycle: Boolean,
        crossinline block: suspend CoroutineScope.() -> Unit,
    ) {
        // Never call repeatOnLifecycle from a non-main thread. It is not thread-safe.
        if (canRepeatOnLifecycle) {
            repeatOnLifecycle(Lifecycle.State.STARTED) { block() }
        } else {
            coroutineScope { block() }
        }
    }

    private const val TAG = "AlternateBouncerUdfpsViewBinder"
}
