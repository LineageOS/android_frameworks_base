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
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class SelectedUserInteractorImpl
@Inject
constructor(private val repository: UserRepository, @Application val scope: CoroutineScope) :
    SelectedUserInteractor {

    override val selectedUser: Flow<Int> =
        repository.selectedUserInfo.map { it.id }.distinctUntilChanged()

    override val selectedUserInfo: Flow<UserInfo> = repository.selectedUserInfo

    override val isCurrentUserHeadlessSystemUser: StateFlow<Boolean> =
        repository.isCurrentUserHeadlessSystemUser

    override val isUserSwitching: StateFlow<Boolean> =
        repository.selectedUser
            .map { it.selectionStatus == SelectionStatus.SELECTION_IN_PROGRESS }
            .stateIn(scope = scope, started = SharingStarted.Eagerly, initialValue = false)

    @UserIdInt
    override fun getSelectedUserId(): Int {
        return repository.getSelectedUserInfo().id
    }

    override fun isGuestUser(): Boolean {
        return repository.getSelectedUserInfo().isGuest
    }

    @UserIdInt
    override fun getMainUserId(): Int? {
        return repository.mainUserId
    }
}
