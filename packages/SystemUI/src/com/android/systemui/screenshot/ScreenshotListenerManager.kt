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

package com.android.systemui.screenshot
import android.net.Uri
import android.os.UserHandle
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import java.util.Optional
import javax.inject.Inject

/**
 * Manages the optional [ScreenshotListener] and dispatches events to it if present.
 */
@SysUISingleton
class ScreenshotListenerManager @Inject constructor(
    @JvmSuppressWildcards private val listener: Optional<ScreenshotListener>
) {
    /**
     * Dispatches the screenshot saved event to the listener if it is provided by the build.
     */
    fun onScreenshotSaved(uri: Uri, user: UserHandle, packageName: String) {
        listener.ifPresent { it.onScreenshotSaved(uri, user, packageName) }
    }
}
