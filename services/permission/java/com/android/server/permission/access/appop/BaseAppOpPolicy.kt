/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.permission.access.appop

import com.android.modules.utils.BinaryXmlPullParser
import com.android.modules.utils.BinaryXmlSerializer
import com.android.server.permission.access.AccessState
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.Policy

abstract class BaseAppOpPolicy(private val persistence: BaseAppOpPersistence) : Policy() {
    override fun BinaryXmlPullParser.parsePermissionUserState(
        state: MutableAccessState,
        userId: Int,
    ) {
        // call the persistence's member extension function
        with(persistence) { this@parsePermissionUserState.parseUserState(state, userId) }
    }

    override fun BinaryXmlSerializer.serializePermissionUserState(state: AccessState, userId: Int) {
        with(persistence) { this@serializePermissionUserState.serializeUserState(state, userId) }
    }
}
