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

package com.android.systemui.activity.data.repository

import android.app.PendingIntent
import android.content.Intent
import android.content.mockPackageManager
import android.content.pm.ResolveInfo
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import java.util.concurrent.Executor

val Kosmos.realActivityIntentRepository: ActivityIntentRepository by
    Kosmos.Fixture {
        ActivityIntentRepositoryImpl(backgroundScope, testDispatcher, mockPackageManager)
    }

val Kosmos.activityIntentRepository: ActivityIntentRepository by
    Kosmos.Fixture { FakeActivityIntentRepository() }

val ActivityIntentRepository.fake
    get() = this as FakeActivityIntentRepository

class FakeActivityIntentRepository : ActivityIntentRepository {
    private var wouldPendingShowOverLockscreenResult: Boolean = false
    private var resolveActivityResult: ResolveInfo? = null

    fun setResolveActivityResult(resolveInfo: ResolveInfo?) {
        resolveActivityResult = resolveInfo
    }

    override fun <T> wouldPendingIntentShowOverLockscreen(
        intent: PendingIntent,
        currentUserId: Int,
        executor: Executor,
        callbackParameters: T,
        callback: WouldPendingIntentShowOverLockscreenCallback<T>,
    ) {
        executor.execute {
            callback.onWouldPendingShowOverLockscreenFetched(
                wouldPendingShowOverLockscreenResult,
                callbackParameters,
            )
        }
    }

    override suspend fun resolveActivity(intent: Intent, flags: Int, userId: Int): ResolveInfo? {
        return resolveActivityResult
    }
}
