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

import android.annotation.UserIdInt
import android.content.pm.UserInfo
import android.os.UserManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Encapsulates business logic to interact with the selected user. */
interface SelectedUserInteractor {

    /** Flow providing the ID of the currently selected user. */
    val selectedUser: Flow<Int>

    /** Flow providing the [UserInfo] of the currently selected user. */
    val selectedUserInfo: Flow<UserInfo>

    /** StateFlow providing whether the current user is the headless system user. */
    val isCurrentUserHeadlessSystemUser: StateFlow<Boolean>

    /** Flow providing whether we're currently switching to another user. */
    val isUserSwitching: StateFlow<Boolean>

    /** Returns the ID of the currently-selected user. */
    @UserIdInt fun getSelectedUserId(): Int

    /** Returns true if the currently-selected user is a guest. */
    fun isGuestUser(): Boolean

    /**
     * Returns the user ID of the "main user" of the device. This user may have access to certain
     * features which are limited to at most one user. There will never be more than one main user
     * on a device.
     *
     * <p>Currently, on most form factors the first human user on the device will be the main user;
     * in the future, the concept may be transferable, so a different user (or even no user at all)
     * may be designated the main user instead. On other form factors there might not be a main
     * user.
     *
     * <p> When the device doesn't have a main user, this will return {@code null}.
     *
     * @see [UserManager.getMainUser]
     */
    @UserIdInt fun getMainUserId(): Int?
}
