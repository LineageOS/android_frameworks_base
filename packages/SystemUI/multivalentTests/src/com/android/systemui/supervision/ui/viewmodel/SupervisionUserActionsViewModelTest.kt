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
package com.android.systemui.supervision.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.supervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.ui.composable.supervisionUserActionsViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SupervisionUserActionsViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.supervisionUserActionsViewModelFactory.create()

    @Before
    fun setUp() {
        with(kosmos) { underTest.activateIn(testScope) }
    }

    @Test
    fun actions_whenSoftLocked_containsSwipeUpToGone() = kosmos.runTest {
        val actions by collectLastValue(underTest.actions)

        kosmos.supervisionInteractor.lockMode = LockMode.SOFT_LOCK
        runCurrent()

        assertThat(actions).containsKey(Swipe.Up)
        assertThat(actions?.get(Swipe.Up)).isEqualTo(UserActionResult(Scenes.Gone))
    }

    @Test
    fun actions_whenHardLocked_isEmpty() = kosmos.runTest {
        val actions by collectLastValue(underTest.actions)

        kosmos.supervisionInteractor.lockMode = LockMode.HARD_LOCK
        runCurrent()

        assertThat(actions).isEmpty()
    }
}
