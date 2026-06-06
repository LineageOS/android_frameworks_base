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

package com.android.systemui.user.domain.interactor

import android.os.UserHandle
import kotlinx.coroutines.flow.Flow

/** Encapsulates business logic for user-locked state. */
interface UserLockedInteractor {
    /**
     * Returns a flow indicating whether the given user is unlocked.
     *
     * If [UserHandle.CURRENT] is used, then the returned flow will automatically track the
     * currently-selected user and that user's unlock state.
     */
    fun isUserUnlocked(userHandle: UserHandle?): Flow<Boolean>

    /** Returns whether the current user's storage is locked. */
    suspend fun isCurrentUserStorageLocked(): Boolean
}
