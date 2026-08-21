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

package com.android.systemui.dreams

import android.service.dreams.DreamOverlayService
import android.view.WindowManager
import androidx.lifecycle.LifecycleOwner
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.util.concurrency.DelayableExecutor
import javax.inject.Inject

/**
 * Refactored Unidirectional Data Flow (UDF) implementation of [DreamOverlayServiceLegacy]. This
 * service acts as the thin Android framework entry point and forwards all lifecycle and overlay
 * events to [SysUiDreamOverlayDelegate].
 */
class SysUiDreamOverlayService
@Inject
constructor(@Main executor: DelayableExecutor, private val delegate: SysUiDreamOverlayDelegate) :
    DreamOverlayService(executor), LifecycleOwner by delegate {

    override fun onCreate() {
        super.onCreate()
        delegate.onCreate()
    }

    override fun onStartDream(layoutParams: WindowManager.LayoutParams) {
        delegate.onStartDream(
            layoutParams = layoutParams,
            isPreviewMode = isDreamInPreviewMode,
            shouldShowComplications = shouldShowComplications(),
        )
    }

    override fun onEndDream() {
        delegate.onEndDream()
    }

    override fun onWakeRequested() {
        delegate.onWakeRequested()
    }

    override fun onWakeUp() {
        delegate.onWakeUp()
    }

    override fun onComeToFront() {
        delegate.onComeToFront()
    }

    override fun triggerDreamSwitcherDialog() {
        delegate.triggerDreamSwitcherDialog()
    }

    override fun onDestroy() {
        delegate.onDestroy()
        super.onDestroy()
    }
}
