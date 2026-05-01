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

package com.android.systemui.fold.domain.interactor

import android.content.testableContext
import com.android.systemui.fold.data.repository.foldPostureRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.window.layout.fakeWindowInfoTrackerFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.plus
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.spy
import org.mockito.kotlin.whenever

fun Kosmos.createFoldPostureInteractor(job: Job? = null): FoldPostureInteractor {
    val spiedContext = spy(testableContext)
    whenever(spiedContext.createWindowContext(anyInt(), any())).thenReturn(testableContext)
    return FoldPostureInteractor(
        context = spiedContext,
        displayAwareScope =
            if (job != null) applicationCoroutineScope + job else applicationCoroutineScope,
        backgroundContext = backgroundCoroutineContext,
        repository = foldPostureRepository,
        windowInfoTrackerFactory = fakeWindowInfoTrackerFactory,
    )
}

val Kosmos.foldPostureInteractor by Fixture { createFoldPostureInteractor() }
