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

package com.android.systemui.notetask.repository

import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.os.UserHandle
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Repository that exposes a generic flow of Notes Role changes. */
@SysUISingleton
class NotesRoleChangedRepository
@Inject
constructor(
    private val roleManager: RoleManager,
    @Background private val backgroundExecutor: Executor,
) {
    /** Flow that emits the [UserHandle] when the notes role holder changes. */
    val notesRoleHolderChangedForUserFlow: Flow<UserHandle> = callbackFlow {
        val callback = OnRoleHoldersChangedListener { roleName, user ->
            if (roleName == RoleManager.ROLE_NOTES) {
                trySendBlocking(user)
            }
        }
        roleManager.addOnRoleHoldersChangedListenerAsUser(
            backgroundExecutor,
            callback,
            UserHandle.ALL,
        )
        awaitClose {
            roleManager.removeOnRoleHoldersChangedListenerAsUser(callback, UserHandle.ALL)
        }
    }
}
