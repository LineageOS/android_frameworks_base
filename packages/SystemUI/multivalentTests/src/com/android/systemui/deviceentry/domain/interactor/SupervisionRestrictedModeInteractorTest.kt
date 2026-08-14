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

package com.android.systemui.deviceentry.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_SUPERVISION_LOCKSCREEN_SCENE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.supervisionInteractor
import com.android.systemui.supervision.shared.model.RestrictionMode
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SupervisionRestrictedModeInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.supervisionRestrictedModeInteractor

    @Test
    @DisableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun isRestricted_whenFlagDisabled_returnsFalse() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.SCHOOL_TIME

        assertThat(underTest.isRestricted).isFalse()
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun isRestricted_whenModeNone_returnsFalse() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.NONE

        assertThat(underTest.isRestricted).isFalse()
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun isRestricted_whenModeActive_returnsTrue() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.SCHOOL_TIME

        assertThat(underTest.isRestricted).isTrue()
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun redirectScene_whenNotRestricted_returnsTargetScene() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.NONE

        val redirected = underTest.redirectScene(toScene = Scenes.Gone)

        assertThat(redirected).isEqualTo(Scenes.Gone)
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun redirectScene_whenRestricted_andToIsGone_redirectsToSupervision() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.SCHOOL_TIME

        val redirected = underTest.redirectScene(toScene = Scenes.Gone)

        assertThat(redirected).isEqualTo(Scenes.Supervision)
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun redirectScene_whenRestricted_andToIsNotGone_returnsTargetScene() = kosmos.runTest {
        supervisionInteractor.restrictionMode = RestrictionMode.DAILY_LIMIT

        val redirected = underTest.redirectScene(toScene = Scenes.Lockscreen)

        assertThat(redirected).isEqualTo(Scenes.Lockscreen)
    }
}
