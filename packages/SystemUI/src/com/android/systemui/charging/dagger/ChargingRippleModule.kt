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

package com.android.systemui.charging.dagger

import android.os.Handler
import android.os.HandlerThread
import com.android.systemui.charging.ChargingRippleDedicatedWindowThread
import com.android.systemui.charging.RippleViewProvider
import com.android.systemui.charging.RippleViewProviderImpl
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import dagger.Binds
import dagger.Module
import dagger.Provides

/** Module providing charging ripple dependencies. */
@Module
abstract class ChargingRippleModule {

    @Binds abstract fun bindRippleViewProvider(impl: RippleViewProviderImpl): RippleViewProvider

    companion object {
        @Provides
        @SysUISingleton
        @ChargingRippleUiThread
        fun providesChargingRippleUiThreadHandler(@Main mainHandler: Handler): Handler {
            return if (ChargingRippleDedicatedWindowThread.isEnabled) {
                val thread = HandlerThread("chargingripple.uithread")
                thread.start()
                Handler(thread.looper)
            } else {
                mainHandler
            }
        }
    }
}
