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

import android.content.Context
import android.content.Intent
import android.service.dreams.DreamOverlayService
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ServiceLifecycleDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.util.concurrency.DelayableExecutor
import javax.inject.Inject

/**
 * Refactored Unidirectional Data Flow (UDF) implementation of [DreamOverlayService]. This class is
 * a placeholder for the eventual migration of [DreamOverlayService] to UDF. For now, it will
 * contain the skeleton for the refactored service.
 */
@SysUISingleton
class DreamOverlayServiceRefactor
@Inject
constructor(context: Context, @Main executor: DelayableExecutor) :
    DreamOverlayService(executor), LifecycleOwner {

    private val dispatcher = ServiceLifecycleDispatcher(this)

    override val lifecycle: Lifecycle = dispatcher.lifecycle

    override fun onCreate() {
        dispatcher.onServicePreSuperOnCreate()
        super.onCreate()
    }

    override fun onStart(intent: Intent?, startId: Int) {
        dispatcher.onServicePreSuperOnStart()
        super.onStart(intent, startId)
    }

    override fun onStartDream(layoutParams: WindowManager.LayoutParams) {
        // Called when Android OS starts the dream overlay
    }

    override fun onEndDream() {
        // Called when Android OS ends the dream overlay
    }

    override fun onWakeRequested() {
        // Called when user gestures/wakes up from dream
    }

    override fun onWakeUp() {
        // Called when dream wakes up
    }

    override fun onComeToFront() {
        // Called when dream requests to come to front
    }

    override fun triggerDreamSwitcherDialog() {
        // Called when dream switcher dialog is triggered
    }

    override fun onDestroy() {
        dispatcher.onServicePreSuperOnDestroy()
        super.onDestroy()
    }
}
