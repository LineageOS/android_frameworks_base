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

package com.android.systemui.biometrics.dagger

import android.os.Handler
import android.os.HandlerThread
import com.android.systemui.biometrics.UdfpsDedicatedWindowThread
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import dagger.Module
import dagger.Provides
import java.util.concurrent.Executor

/** Module providing the [UdfpsUiThread] handler and executor. */
@Module
object UdfpsThreadModule {

    @Provides
    @SysUISingleton
    @UdfpsUiThread
    fun providesUdfpsUiThreadHandler(@Main mainHandler: Handler): Handler {
        return if (UdfpsDedicatedWindowThread.isEnabled) {
            val thread = HandlerThread("udfps.uithread")
            thread.start()
            Handler(thread.looper)
        } else {
            mainHandler
        }
    }

    @Provides
    @SysUISingleton
    @UdfpsUiThread
    fun providesUdfpsUiThreadExecutor(@UdfpsUiThread handler: Handler): Executor {
        return Executor { command -> handler.post(command) }
    }
}
