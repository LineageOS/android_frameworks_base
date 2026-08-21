/*
 * Copyright (C) 2023 The Android Open Source Project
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

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope
import com.android.systemui.user.data.repository.userRepository
import kotlinx.coroutines.flow.MutableStateFlow
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

val Kosmos.selectedUserInteractor: SelectedUserInteractor by
    Kosmos.Fixture { SelectedUserInteractorImpl(userRepository, testScope.backgroundScope) }

val Kosmos.fakeSelectedUserInteractor: SelectedUserInteractor by Kosmos.Fixture {
    mock { on { isCurrentUserHeadlessSystemUser } doReturn MutableStateFlow(false) }
}
