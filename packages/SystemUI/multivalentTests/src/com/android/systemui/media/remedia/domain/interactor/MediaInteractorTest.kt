/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.media.remedia.domain.interactor

import android.media.session.MediaSession
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.KeyguardState.AOD
import com.android.systemui.keyguard.shared.model.KeyguardState.DOZING
import com.android.systemui.keyguard.shared.model.KeyguardState.LOCKSCREEN
import com.android.systemui.keyguard.shared.model.TransitionState.FINISHED
import com.android.systemui.keyguard.shared.model.TransitionState.STARTED
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.controls.shared.model.MediaDeviceData
import com.android.systemui.media.mediaOutputDialogManager
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.res.R
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.Transition
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@UiThreadTest
@EnableSceneContainer
class MediaInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val repository by lazy { kosmos.mediaRepository }

    private lateinit var underTest: MediaInteractor

    @Before
    fun setUp() {
        underTest = kosmos.mediaInteractor
    }

    @Test
    fun onUpdateIsGutsVisible_valueIsUpdatedVisible() = kosmos.runTest {
        assertThat(underTest.isGutsVisible).isFalse()
        underTest.setIsGutsVisible(true)

        assertThat(underTest.isGutsVisible).isTrue()

        underTest.setIsGutsVisible(false)

        assertThat(underTest.isGutsVisible).isFalse()
    }

    @Test
    fun onUpdateSelectedIndex_valueIsUpdated() = kosmos.runTest {
        assertThat(underTest.currentCarouselIndex).isEqualTo(0)

        underTest.storeCurrentCarouselIndex(1)

        assertThat(underTest.currentCarouselIndex).isEqualTo(1)
    }

    @Test
    fun reorderMedia_resetsIndex_resetsIsGutsVisible() = kosmos.runTest {
        underTest.reorderMedia()

        assertThat(underTest.isGutsVisible).isFalse()
        assertThat(underTest.currentCarouselIndex).isEqualTo(0)
    }

    @Test
    @EnableFlags(FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun onOutputDeviceClick_showsOutputDialog() = kosmos.runTest {
        val packageName = "com.test.app"
        val appUid = 12345
        val token = MediaSession(context, "TEST").sessionToken
        val mediaData =
            kosmos.fakeActiveMediaData.copy(
                packageName = packageName,
                appUid = appUid,
                token = token,
                device = MediaDeviceData(name = "Test Device", icon = null, enabled = true),
            )
        kosmos.setFakeCurrentMediaData(listOf(mediaData))

        val session = underTest.sessions[0]
        session.outputDevice.onClick?.invoke(context, null)

        verify(kosmos.mediaOutputDialogManager)
            .createAndShowWithController(
                userHandle = UserHandle.getUserHandleForUid(appUid),
                packageName = packageName,
                controller = null,
                dialogContext = context,
                token = token,
            )
    }

    @Test
    @DisableFlags(FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun onOutputDeviceClick_flagDisabled_showsOutputDialogWithoutContext() = kosmos.runTest {
        val packageName = "com.test.app"
        val appUid = 12345
        val token = MediaSession(context, "TEST").sessionToken
        val mediaData =
            kosmos.fakeActiveMediaData.copy(
                packageName = packageName,
                appUid = appUid,
                token = token,
                device = MediaDeviceData(name = "Test Device", icon = null, enabled = true),
            )
        kosmos.setFakeCurrentMediaData(listOf(mediaData))

        val session = underTest.sessions[0]
        session.outputDevice.onClick?.invoke(context, null)

        verify(kosmos.mediaOutputDialogManager)
            .createAndShowWithController(
                userHandle = UserHandle.getUserHandleForUid(appUid),
                packageName = packageName,
                controller = null,
                dialogContext = null,
                token = token,
            )
    }

    @Test
    fun disabledDevice_noOutputSwitcherClick() = kosmos.runTest {
        val mediaData =
            kosmos.fakeActiveMediaData.copy(
                device = MediaDeviceData(name = "Test Device", icon = null, enabled = false)
            )
        kosmos.setFakeCurrentMediaData(listOf(mediaData))

        val session = underTest.sessions[0]
        session.outputDevice.onClick?.invoke(context, null)

        verify(kosmos.mediaOutputDialogManager, never())
            .createAndShowWithController(
                userHandle = any(),
                packageName = any(),
                controller = anyOrNull(),
                dialogContext = anyOrNull(),
                token = anyOrNull(),
                onDialogEventListener = anyOrNull(),
                mediaSwitchingType = anyOrNull(),
                useSystemColors = any(),
            )
    }

    @Test
    fun outputDevice_withDefaultIcon_hasContentDescription() = kosmos.runTest {
        val mediaData =
            kosmos.fakeActiveMediaData.copy(
                device = MediaDeviceData(name = "Test Device", icon = null, enabled = true)
            )
        kosmos.setFakeCurrentMediaData(listOf(mediaData))

        val session = underTest.sessions[0]
        assertThat(session.outputDevice.icon.contentDescription)
            .isEqualTo(ContentDescription.Resource(R.string.controls_media_output_chip))
    }

    @Test
    fun outputDevice_withLoadedIcon_hasContentDescription() = kosmos.runTest {
        val iconDrawable = context.getDrawable(android.R.drawable.ic_media_play)!!
        val mediaData =
            kosmos.fakeActiveMediaData.copy(
                device = MediaDeviceData(name = "Test Device", icon = iconDrawable, enabled = true)
            )
        kosmos.setFakeCurrentMediaData(listOf(mediaData))

        val session = underTest.sessions[0]
        assertThat(session.outputDevice.icon.contentDescription)
            .isEqualTo(ContentDescription.Resource(R.string.controls_media_output_chip))
    }

    @Test
    fun onShadeScene_reorderingNotAllowed() = kosmos.runTest {
        enableSingleShade()
        kosmos.setSceneTransition(Idle(Scenes.Shade))

        assertThat(repository.isReorderingAllowed).isFalse()
    }

    @Test
    fun fromLockscreenToAod_reorderingAllowed() = kosmos.runTest {
        kosmos.setSceneTransition(Idle(Scenes.Lockscreen))

        assertThat(repository.isReorderingAllowed).isFalse()

        transitionKeyguard(from = LOCKSCREEN, to = AOD)

        assertThat(repository.isReorderingAllowed).isTrue()
    }

    @Test
    fun fromGoneToShade_reorderingNotAllowed() = kosmos.runTest {
        enableSingleShade()
        kosmos.setSceneTransition(Idle(Scenes.Gone))

        assertThat(repository.isReorderingAllowed).isTrue()

        kosmos.setSceneTransition(Idle(Scenes.Shade))

        assertThat(repository.isReorderingAllowed).isFalse()
    }

    @Test
    fun fromShadeToGone_reorderingIsAllowed() = kosmos.runTest {
        enableSingleShade()
        kosmos.setSceneTransition(Idle(Scenes.Shade))

        assertThat(repository.isReorderingAllowed).isFalse()

        kosmos.setSceneTransition(Idle(Scenes.Gone))

        assertThat(repository.isReorderingAllowed).isTrue()
    }

    @Test
    fun fromShadeToQS_reorderingIsNotAllowed() = kosmos.runTest {
        enableSingleShade()
        kosmos.setSceneTransition(Idle(Scenes.Shade))

        assertThat(repository.isReorderingAllowed).isFalse()

        kosmos.setSceneTransition(Transition(Scenes.Shade, Scenes.QuickSettings))

        assertThat(repository.isReorderingAllowed).isFalse()
    }

    @Test
    fun isAnimationAllowed() = kosmos.runTest {
        val isAnimationAllowed by collectLastValue(underTest.isAnimationAllowed)

        transitionKeyguard(from = LOCKSCREEN, to = AOD)
        assertThat(isAnimationAllowed).isFalse()

        transitionKeyguard(from = AOD, to = LOCKSCREEN)
        assertThat(isAnimationAllowed).isTrue()

        transitionKeyguard(from = LOCKSCREEN, to = DOZING)
        assertThat(isAnimationAllowed).isFalse()

        transitionKeyguard(from = DOZING, to = LOCKSCREEN)
        assertThat(isAnimationAllowed).isTrue()
    }

    @Test
    fun isTouchExplorationEnabled_updatesWithRepository() = kosmos.runTest {
        val isTouchExplorationEnabled by collectLastValue(underTest.isTouchExplorationEnabled)

        assertThat(isTouchExplorationEnabled).isFalse()

        fakeAccessibilityRepository.isTouchExplorationEnabled.value = true
        runCurrent()

        assertThat(isTouchExplorationEnabled).isTrue()
    }

    private suspend fun Kosmos.transitionKeyguard(from: KeyguardState, to: KeyguardState) {
        if (from == AOD || to == AOD) {
            keyguardRepository.setAodAvailable(true)
        }

        fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = from, to = to, value = 0f, transitionState = STARTED)
        )
        runCurrent()

        fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = from, to = to, value = 1f, transitionState = FINISHED)
        )
        runCurrent()
    }
}
