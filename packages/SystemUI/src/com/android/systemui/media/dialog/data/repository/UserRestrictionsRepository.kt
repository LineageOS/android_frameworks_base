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

package com.android.systemui.media.dialog.data.repository

import android.content.IntentFilter
import android.os.UserHandle
import android.os.UserManager
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Repository to fetch and observe user restrictions. This repository is specifically for
 * restrictions that apply to the selected user, such as volume adjustment restrictions.
 */
class UserRestrictionsRepository
@Inject
constructor(
    private val userManager: UserManager,
    private val userRepository: UserRepository,
    private val broadcastDispatcher: BroadcastDispatcher,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {

    /** Emits true if volume adjustment is restricted for the selected user, false otherwise. */
    fun isVolumeAdjustmentRestricted(): Flow<Boolean> =
        userRepository.selectedUser
            .map { it.userInfo.userHandle }
            .distinctUntilChanged()
            .flatMapLatest { userHandle ->
                broadcastDispatcher
                    .broadcastFlow(
                        IntentFilter(UserManager.ACTION_USER_RESTRICTIONS_CHANGED),
                        userHandle,
                    )
                    .map { isVolumeAdjustmentRestricted(userHandle) }
                    .onStart { emit(isVolumeAdjustmentRestricted(userHandle)) }
            }
            .flowOn(backgroundDispatcher)

    private fun isVolumeAdjustmentRestricted(userHandle: UserHandle): Boolean =
        userManager.hasUserRestrictionForUser(UserManager.DISALLOW_ADJUST_VOLUME, userHandle)
}
