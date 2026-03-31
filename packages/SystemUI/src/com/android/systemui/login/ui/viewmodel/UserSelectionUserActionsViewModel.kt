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

package com.android.systemui.login.ui.viewmodel

import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.scene.ui.viewmodel.UserActionsViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * Models the relevant actions (swipe and back navigations) the user can perform on the user
 * selection UI and the corresponding results (scene transitions). For the time being, none of those
 * actions should trigger a navigation to another scene. Therefore, the actions map returned by this
 * class stays empty.
 */
class UserSelectionUserActionsViewModel @AssistedInject constructor() : UserActionsViewModel() {

    override suspend fun hydrateActions(setActions: (Map<UserAction, UserActionResult>) -> Unit) {
        setActions(emptyMap())
    }

    @AssistedFactory
    interface Factory {
        fun create(): UserSelectionUserActionsViewModel
    }
}
