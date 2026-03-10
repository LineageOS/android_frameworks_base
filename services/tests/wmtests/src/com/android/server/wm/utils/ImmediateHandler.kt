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
package com.android.server.wm.utils

import android.os.Handler
import android.os.Looper
import android.os.Message

/**
 * Test handler executing any message / runnable posted immediately on the
 * thread that it's posted on rather than enqueuing them on its looper.
 */
class ImmediateHandler
/**
 * Use [create] factory method instead.
 */
private constructor(looper: Looper) : Handler(looper) {
    override fun sendMessageAtTime(msg: Message, uptimeMillis: Long): Boolean {
        if (msg.getCallback() != null) {
            msg.getCallback().run()
        }
        return true
    }

    companion object {
        /**
         * Factory method ensuring the current thread has [Looper] available
         */
        fun create(): ImmediateHandler {
            if (Looper.myLooper() == null) {
                Looper.prepare()
            }
            return ImmediateHandler(Looper.myLooper()!!)
        }
    }
}
