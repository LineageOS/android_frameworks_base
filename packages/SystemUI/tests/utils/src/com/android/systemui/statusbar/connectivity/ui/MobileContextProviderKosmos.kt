/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.connectivity.ui

import android.content.Context
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture

val Kosmos.mobileContextProvider: MobileContextProvider by Fixture { FakeMobileContextProvider() }

/**
 * TODO(b/542602037): MobileContextProviderImpl should move off of NetworkController callbacks and
 *   then we can replace this fake with a real instance
 */
class FakeMobileContextProvider : MobileContextProvider {
    /** Set this map to simulate individual subscription's mcc-mnc tuples. */
    var subToMccMncTupleMap: Map<Int, Pair<Int, Int>> = mapOf()

    /**
     * Some tests expected to be able to set the returned context directly. This supports those. If
     * set, this takes precedence over the above map
     */
    var subToContextMap: Map<Int, Context>? = null

    override fun getMobileContextForSub(subId: Int, context: Context): Context {
        subToContextMap?.let {
            return it[subId]!!
        }

        if (subToMccMncTupleMap[subId] == null) {
            return context
        }

        val mccMncTuple = subToMccMncTupleMap[subId]!!
        return MobileContextProviderImpl.createCarrierConfigContext(
            context,
            mccMncTuple.first,
            mccMncTuple.second,
        )
    }
}

val MobileContextProvider.fake
    get() = this as FakeMobileContextProvider
