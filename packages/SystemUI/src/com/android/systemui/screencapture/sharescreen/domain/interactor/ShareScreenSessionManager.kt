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

package com.android.systemui.screencapture.sharescreen.domain.interactor

import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Manages the active ShareScreen sessions to ensure only one is active at a time. */
@SysUISingleton
class ShareScreenSessionManager @Inject constructor() {

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId = _activeSessionId.asStateFlow()

    private val idGenerator = AtomicLong(0L)

    /** Creates a new unique session ID and updates the [activeSessionId] flow. */
    fun createSession(): Long {
        val newId = idGenerator.incrementAndGet()
        Log.d(TAG, "Creating new session: $newId")
        _activeSessionId.value = newId
        return newId
    }

    /** Clears the active session ID if it matches the [sessionId]. */
    fun endSession(sessionId: Long) {
        if (_activeSessionId.value == sessionId) {
            Log.d(TAG, "Ending session: $sessionId")
            _activeSessionId.value = null
        }
    }

    companion object {
        private const val TAG = "ShareScreenSessionManager"
    }
}
