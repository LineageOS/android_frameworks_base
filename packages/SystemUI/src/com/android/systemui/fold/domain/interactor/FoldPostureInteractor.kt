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

package com.android.systemui.fold.domain.interactor

import android.content.Context
import android.view.WindowManager
import androidx.window.layout.WindowLayoutInfo
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.fold.data.repository.FoldPostureRepository
import com.android.systemui.window.layout.WindowInfoTrackerFactory
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Encapsulates state and business logic related to the folding posture of the device, bound to a
 * specific display.
 */
@PerDisplaySingleton
class FoldPostureInteractor
@Inject
constructor(
    @param:DisplayAware private val context: Context,
    @param:DisplayAware private val displayAwareScope: CoroutineScope,
    @param:Background private val backgroundContext: CoroutineContext,
    private val repository: FoldPostureRepository,
    private val windowInfoTrackerFactory: WindowInfoTrackerFactory,
) : SystemUIDisplaySubcomponent.LifecycleListener {

    /** The [WindowLayoutInfo] of the display the instance of this class is bound to. */
    val layoutInfo: WindowLayoutInfo?
        get() = repository.layoutInfo

    override fun start() {
        val windowContext =
            context.createWindowContext(WindowManager.LayoutParams.TYPE_NOTIFICATION_SHADE, null)
        displayAwareScope.launch(backgroundContext) {
            windowInfoTrackerFactory
                .getOrCreate(windowContext)
                .windowLayoutInfo(windowContext)
                .collect { layoutInfo -> repository.layoutInfo = layoutInfo }
        }
    }
}
