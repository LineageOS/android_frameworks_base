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

package com.android.systemui.selectiontoolbar.data.repository

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.selectiontoolbar.shared.model.ToolbarModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

@SysUISingleton
class SelectionToolbarRepository @Inject constructor() {
    val toolbarByUid = MutableStateFlow<Map<Int, ToolbarModel>>(emptyMap())

    fun setToolbarState(uid: Int, model: ToolbarModel) {
        toolbarByUid.update { it + (uid to model) }
    }

    fun removeToolbarState(uid: Int) {
        toolbarByUid.update { it - uid }
    }
}
