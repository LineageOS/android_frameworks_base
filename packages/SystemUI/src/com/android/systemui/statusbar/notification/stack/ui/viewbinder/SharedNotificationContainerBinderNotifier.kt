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

package com.android.systemui.statusbar.notification.stack.ui.viewbinder

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.SharedNotificationContainerViewModel.ConfigurationBasedDimensions
import com.android.systemui.util.state.SynchronouslyObservableState
import javax.inject.Inject

/**
 * This notifier exists to bind compose-based cached dimensions to the legacy `View`-based
 * `SharedNotificationContainer` layout.
 */
@SysUISingleton
class SharedNotificationContainerBinderNotifier @Inject constructor() {
    /**
     * The observable state for the `SharedNotificationContainer` dimensions. Should only be
     * observed by `SharedNotificationContainerBinder`, and must be accessed from the main thread.
     *
     * Returns `null` when no dimensions have been cached yet.
     */
    val cachedNotificationContainerDimensions =
        SynchronouslyObservableState<ConfigurationBasedDimensions?>(null)
}
