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

package com.android.systemui.deviceentry.ui.binder

import android.annotation.SuppressLint
import androidx.core.view.isInvisible
import androidx.lifecycle.Lifecycle
import com.android.systemui.Flags
import com.android.systemui.deviceentry.ui.view.UdfpsAccessibilityOverlay
import com.android.systemui.deviceentry.ui.viewmodel.UdfpsAccessibilityOverlayViewModel
import com.android.systemui.lifecycle.repeatOnLifecycleIfOnMainThread
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.launch

object UdfpsAccessibilityOverlayBinder {

    /** Forwards hover events to the view model to make guided announcements for accessibility. */
    @SuppressLint("ClickableViewAccessibility")
    @JvmStatic
    fun bind(
        view: UdfpsAccessibilityOverlay,
        viewModel: UdfpsAccessibilityOverlayViewModel,
        coroutineContext: CoroutineContext = EmptyCoroutineContext,
    ) {
        if (!Flags.alternateBouncerHandlerThread()) {
            check(coroutineContext == EmptyCoroutineContext) {
                "coroutineContext must be empty but was $coroutineContext"
            }
        }
        view.repeatWhenAttached(
            coroutineContext = coroutineContext,
            assertOnUiThread = coroutineContext == EmptyCoroutineContext,
        ) {
            // Repeat on CREATED because we update the visibility of the view
            repeatOnLifecycleIfOnMainThread(Lifecycle.State.CREATED) {
                view.udfpsAccessibilityOverlayViewModel = viewModel
                launch { viewModel.visible.collect { visible -> view.isInvisible = !visible } }
            }
        }
    }
}
