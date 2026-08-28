/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.scene.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_BACK_BUTTON_ON_BOUNCER_FIX
import com.android.systemui.Flags.FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2
import com.android.systemui.Flags.FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON
import com.android.systemui.Flags.FLAG_SUPERVISION_LOCKSCREEN_SCENE
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.supervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class NavigationBarVisibilityInteractorTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos()

    private val underTest = kosmos.navigationBarVisibilityInteractor

    @Test
    fun shouldBeVisible_goneScene_returnsTrue() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Gone,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    fun shouldBeVisible_lockscreenNoAod_returnsTrue() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    fun shouldBeVisible_lockscreenAod_returnsFalse() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = true,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isFalse()
        }

    @Test
    fun shouldBeVisible_lockscreen_nonGestureNavigation_returnsFalse() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = false,
                    )
                )
                .isFalse()
        }

    @Test
    fun shouldBeVisible_communal_returnsTrue() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Communal,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    fun shouldBeVisible_otherSceneWithNoBackAction_returnsFalse() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.QuickSettings,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isFalse()
        }

    @Test
    fun shouldBeVisible_otherSceneWithBackAction_returnsTrue() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = true,
                        sceneKey = Scenes.QuickSettings,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    fun shouldBeVisible_otherSceneWithBackHandler_returnsTrue() =
        kosmos.runTest {
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.QuickSettings,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = true,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    @EnableFlags(
        FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON,
        FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2,
    )
    fun shouldBeVisible_lockscreen_bouncerHasBackButton_suppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = true,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = true,
                        isGestureNavigation = true,
                    )
                )
                .isFalse()
        }

    @Test
    @EnableFlags(FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON)
    @DisableFlags(FLAG_BACK_BUTTON_ON_BOUNCER_FIX)
    @DisableFlags(FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2)
    fun shouldBeVisible_lockscreen_bouncerHasNoBackButton_notSuppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = true,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = true,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    @DisableFlags(FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON)
    @EnableFlags(FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2)
    fun shouldBeVisible_lockscreen_bouncerHasBackButton_flagOff_notSuppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = true,
                        sceneKey = Scenes.Lockscreen,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = true,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    @EnableFlags(
        FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON,
        FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2,
    )
    fun shouldBeVisible_goneScene_headlessUserAndBouncerHasBackButton_suppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            kosmos.fakeUserRepository.setIsCurrentUserHeadlessSystemUser(true)

            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Gone,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isFalse()
        }

    @Test
    @EnableFlags(
        FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON,
        FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2,
    )
    fun shouldBeVisible_bouncerHasBackButton_goneScene_notHeadlessUser_notSuppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            kosmos.fakeUserRepository.setIsCurrentUserHeadlessSystemUser(false)

            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = false,
                        sceneKey = Scenes.Gone,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = false,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    @EnableFlags(
        FLAG_HIDE_NAVIGATION_BARS_ON_LOCKSCREEN_IF_BOUNCER_HAS_BACK_BUTTON,
        FLAG_BACK_BUTTON_ON_BOUNCER_FIX_2,
    )
    fun shouldBeVisible_bouncerHasBackButton_otherScene_notSuppressed() =
        kosmos.runTest {
            mContext
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_improveLargeScreenInteractionOnLockscreen, true)
            assertThat(
                    underTest.shouldBeVisible(
                        hasBackAction = true,
                        sceneKey = Scenes.Communal,
                        aodOrDozing = false,
                        hasAnyEnabledBackHandler = true,
                        isGestureNavigation = true,
                    )
                )
                .isTrue()
        }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun shouldBeVisible_supervisionScene_hardLock_returnsFalse() = kosmos.runTest {
        kosmos.supervisionInteractor.lockMode = LockMode.HARD_LOCK
        assertThat(
                underTest.shouldBeVisible(
                    hasBackAction = false,
                    sceneKey = Scenes.Supervision,
                    aodOrDozing = false,
                    hasAnyEnabledBackHandler = false,
                    isGestureNavigation = true,
                )
            )
            .isFalse()
    }

    @Test
    @EnableFlags(FLAG_SUPERVISION_LOCKSCREEN_SCENE)
    fun shouldBeVisible_supervisionScene_softLock_gestureNav_returnsTrue() = kosmos.runTest {
        kosmos.supervisionInteractor.lockMode = LockMode.SOFT_LOCK
        assertThat(
                underTest.shouldBeVisible(
                    hasBackAction = false,
                    sceneKey = Scenes.Supervision,
                    aodOrDozing = false,
                    hasAnyEnabledBackHandler = false,
                    isGestureNavigation = true,
                )
            )
            .isTrue()
    }
}
