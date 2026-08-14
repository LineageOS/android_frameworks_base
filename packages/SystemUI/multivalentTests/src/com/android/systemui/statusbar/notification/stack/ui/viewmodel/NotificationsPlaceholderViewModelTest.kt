/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.platform.test.annotations.EnableFlags
import androidx.compose.ui.geometry.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.Flags.FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.remedia.data.repository.mediaPipelineRepository
import com.android.systemui.media.remedia.domain.model.fakeMediaSessionModel
import com.android.systemui.notifications.ui.YSpace
import com.android.systemui.notifications.visualalerts.headsup.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.res.R
import com.android.systemui.scene.changeSceneTransition
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.fakeSceneDataSource
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.setActiveNotifs
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackAppearanceInteractor
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimBounds
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class NotificationsPlaceholderViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private lateinit var vmFactory: NotificationsPlaceholderViewModel.Factory
    private val goneViewModel by lazy { vmFactory.create(Scenes.Gone) }
    private val lockscreenViewModel by lazy { vmFactory.create(Scenes.Lockscreen) }
    private val quickSettingsViewModel by lazy { vmFactory.create(Scenes.QuickSettings) }
    private val shadeViewModel by lazy { vmFactory.create(Scenes.Shade) }
    private val underTest by lazy { kosmos.notificationsPlaceholderViewModel }

    @Before
    fun setUp() {
        vmFactory = kosmos.notificationsPlaceholderViewModelFactory
    }

    @Test
    fun onScrimBoundsChanged() =
        kosmos.testScope.runTest {
            val bounds = Rect(left = 5f, top = 15f, right = 25f, bottom = 35f)
            val expectedBounds = ShadeScrimBounds(left = 5f, top = 15f, right = 25f, bottom = 35f)
            underTest.onScrimBoundsChanged(bounds)
            val scrimBounds by
                collectLastValue(
                    kosmos.notificationStackAppearanceInteractor.notificationShadeScrimBounds
                )
            assertThat(scrimBounds).isEqualTo(expectedBounds)
        }

    @Test
    fun onStackScrollTopChanged_lockscreenAndShade() = kosmos.runTest {
        var scrollTop: Float? = Float.NaN
        val disposable =
            kosmos.notificationScrollViewModel.stackScrollTop.observe { value -> scrollTop = value }

        // Given: Initial value is zero.
        assertThat(scrollTop).isEqualTo(0f)

        // When: LS sends updates
        lockscreenViewModel.setStackScrollTop(100f, /* stackTopPadding= */ 10f)
        // Then: Observers are notified
        assertThat(scrollTop).isEqualTo(100f)

        // When: Shade sends an update
        shadeViewModel.setStackScrollTop(80f, /* stackTopPadding= */ 10f)
        // Then: Observers get the value from Shade
        assertThat(scrollTop).isEqualTo(80f)

        // When: Shade is removed
        shadeViewModel.resetStackScrollTop()
        // Then: Observers get the LS values again
        assertThat(scrollTop).isEqualTo(100f)

        // When: LS is removed
        lockscreenViewModel.resetStackScrollTop()
        // Then: Observers get the default value again
        assertThat(scrollTop).isEqualTo(0f)

        disposable.dispose()
    }

    @Test
    fun onStackBoundsChanged_quickSettingsAndShade() = kosmos.runTest {
        var stackBounds: YSpace? = YSpace(Float.NaN, Float.NaN)
        val disposable =
            kosmos.notificationScrollViewModel.stackBounds.observe { value -> stackBounds = value }

        // Given: Initial bounds are zero.
        assertThat(stackBounds).isEqualTo(YSpace.Zero)

        // When: Shade sends an update
        shadeViewModel.setStackBounds(YSpace(0f, 100f))
        // Then: Observers are notified
        assertThat(stackBounds).isEqualTo(YSpace(0f, 100f))

        // When: Shade sends more updates
        shadeViewModel.setStackBounds(YSpace(50f, 150f))
        // Then: Observers are notified
        assertThat(stackBounds).isEqualTo(YSpace(50f, 150f))

        // When: QS sends updates
        quickSettingsViewModel.setStackBounds(YSpace(100f, 200f))
        // Then: Observers still see the last value from Shade
        assertThat(stackBounds).isEqualTo(YSpace(50f, 150f))

        // When: Shade is removed
        shadeViewModel.resetStackBounds()
        // Then: Observers get the QS values
        assertThat(stackBounds).isEqualTo(YSpace(100f, 200f))

        disposable.dispose()
    }

    @Test
    fun onHunBoundsChanged_goneToShade() = kosmos.runTest {
        var hunBounds: YSpace? = YSpace(Float.NaN, Float.NaN)
        val disposable =
            kosmos.notificationScrollViewModel.headsUpBounds.observe { value -> hunBounds = value }

        // Given: Initial bounds are zero.
        assertThat(hunBounds).isEqualTo(YSpace.Zero)

        // When: HUN is idle over Gone
        goneViewModel.setHeadsUpBounds(YSpace(50f, 100f))
        // Then: Observers are notified
        assertThat(hunBounds).isEqualTo(YSpace(50f, 100f))

        // When: Shade sends an update
        shadeViewModel.setHeadsUpBounds(YSpace(100f, 150f))
        // Then: Observers still have the value from Gone
        assertThat(hunBounds).isEqualTo(YSpace(50f, 100f))

        // When: Gone sends more updates
        goneViewModel.setHeadsUpBounds(YSpace(75f, 125f))
        // Then: Observers get notified
        assertThat(hunBounds).isEqualTo(YSpace(75f, 125f))

        // When: The Gone scene is gone
        goneViewModel.resetHeadsUpBounds()
        // Then: Observers get the Shade values
        assertThat(hunBounds).isEqualTo(YSpace(100f, 150f))

        disposable.dispose()
    }

    @Test
    fun onStackAlphaChanged_shadeFadesOut() = kosmos.runTest {
        var stackAlpha: Float = Float.NaN
        val disposable =
            kosmos.notificationScrollViewModel.stackPlaceholderAlpha.observe { value ->
                stackAlpha = value
            }

        // Given: Initial alpha is 1f.
        assertThat(stackAlpha).isEqualTo(1f)

        // When: Shade sends an update
        shadeViewModel.setStackAlpha(1f)
        // Then: Observers are notified
        assertThat(stackAlpha).isEqualTo(1f)

        // When: Shade starts to fade out
        shadeViewModel.setStackAlpha(.8f)
        // Then: Observers are notified
        assertThat(stackAlpha).isEqualTo(.8f)

        // When: Shade continues to fade out
        shadeViewModel.setStackAlpha(.4f)
        // Then: Observers are notified
        assertThat(stackAlpha).isEqualTo(.4f)

        // When: Shade is removed
        shadeViewModel.resetStackAlpha()
        // Then: Observers get 1f again
        assertThat(stackAlpha).isEqualTo(1f)

        disposable.dispose()
    }

    @Test
    @EnableFlags(FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE)
    fun shouldShowEmptyShadeView_trueWhenNoNotifs() = kosmos.runTest {
        val shouldShowEmptyShadeView by collectLastValue(underTest.isEmptyShadeVisible)

        // WHEN has no notifs
        activeNotificationListRepository.setActiveNotifs(count = 0)
        runCurrent()

        // THEN empty shade is visible
        assertThat(shouldShowEmptyShadeView).isTrue()
    }

    @Test
    @EnableFlags(FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE)
    fun shouldShowEmptyShadeView_falseWhenNotifs() = kosmos.runTest {
        val shouldShowEmptyShadeView by collectLastValue(underTest.isEmptyShadeVisible)

        // WHEN has notifs
        activeNotificationListRepository.setActiveNotifs(count = 2)
        runCurrent()

        // THEN empty shade is not visible
        assertThat(shouldShowEmptyShadeView).isFalse()
    }

    @Test
    @EnableFlags(FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE, FLAG_DUAL_SHADE)
    fun shouldShowEmptyShadeView_dualShade_falseWhenNoNotifsWithMedia() = kosmos.runTest {
        enableDualShade()
        runCurrent()

        val hasActiveMedia by collectLastValue(mediaCarouselInteractor.hasActiveMedia)
        val shouldShowEmptyShadeView by collectLastValue(underTest.isEmptyShadeVisible)

        // WHEN has no notifs but has media
        activeNotificationListRepository.setActiveNotifs(count = 0)

        val userMedia = MediaData(active = true)
        mediaPipelineRepository.addCurrentUserMediaEntry(userMedia)
        runCurrent()

        // THEN empty shade is not visible
        assertThat(hasActiveMedia).isTrue()
        assertThat(shouldShowEmptyShadeView).isFalse()

        // WHEN media is dismissed
        mediaPipelineRepository.addCurrentUserMediaEntry(userMedia.copy(active = false))
        runCurrent()

        // THEN empty shade is visible
        assertThat(hasActiveMedia).isFalse()
        assertThat(shouldShowEmptyShadeView).isTrue()
    }

    @Test
    @EnableFlags(FLAG_NOTIFICATION_EMPTY_SHADE_IN_COMPOSE)
    fun shouldShowEmptyShadeView_singleShade_trueWhenNoNotifsWithMedia() = kosmos.runTest {
        enableSingleShade()
        runCurrent()

        val hasActiveMedia by collectLastValue(mediaCarouselInteractor.hasActiveMedia)
        val shouldShowEmptyShadeView by collectLastValue(underTest.isEmptyShadeVisible)

        // WHEN has no notifs but has media
        activeNotificationListRepository.setActiveNotifs(count = 0)

        val userMedia = MediaData(active = true)
        mediaPipelineRepository.addCurrentUserMediaEntry(userMedia)
        runCurrent()

        // THEN empty shade is visible
        assertThat(hasActiveMedia).isTrue()
        assertThat(shouldShowEmptyShadeView).isTrue()

        // WHEN media is dismissed
        mediaPipelineRepository.addCurrentUserMediaEntry(userMedia.copy(active = false))
        runCurrent()

        // THEN empty shade is still visible
        assertThat(hasActiveMedia).isFalse()
        assertThat(shouldShowEmptyShadeView).isTrue()
    }

    @Test
    fun setShadeMediaBounds_updatesState() = kosmos.runTest {
        var bounds: YSpace? = null
        val disposable = kosmos.notificationScrollViewModel.shadeMediaBounds.observe { bounds = it }

        assertThat(shadeViewModel.getShadeMediaBounds()).isEqualTo(YSpace.Zero)

        shadeViewModel.setShadeMediaBounds(YSpace(10f, 20f))
        assertThat(bounds).isEqualTo(YSpace(10f, 20f))
        assertThat(shadeViewModel.getShadeMediaBounds()).isEqualTo(YSpace(10f, 20f))

        shadeViewModel.resetShadeMediaBounds()
        assertThat(bounds).isEqualTo(YSpace.Zero)
        assertThat(shadeViewModel.getShadeMediaBounds()).isEqualTo(YSpace.Zero)

        disposable.dispose()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun setStackScrollTop_goingToShadeWithMediaHun_isClamped() = kosmos.runTest {
        enableSingleShade()
        shadeViewModel.activateIn(this.testScope)

        // Setup Media HUN
        val session = kosmos.fakeMediaSessionModel
        val mediaAlert = AlertingMediaEntryImpl(session.key)
        val mediaRow = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
        kosmos.headsUpNotificationRepository.setNotifications(mediaRow)

        // Setup Transition Gone -> Shade
        kosmos.fakeSceneDataSource.transitionState =
            changeSceneTransition(fromScene = Scenes.Gone, toScene = Scenes.Shade)

        // Setup Bounds
        shadeViewModel.setShadeMediaBounds(YSpace(top = 50f, bottom = 250f))
        runCurrent()

        // Verify condition
        assertThat(shadeViewModel.isMediaGoingToShade).isTrue()

        // Assert
        val stackTopPadding =
            mContext.resources
                .getDimensionPixelSize(R.dimen.notification_side_paddings_single)
                .toFloat()

        // Act
        shadeViewModel.setStackScrollTop(100f, /* stackTopPadding= */ stackTopPadding)
        runCurrent()
        val expectedClampedValue = 250f + stackTopPadding
        assertThat(kosmos.notificationScrollViewModel.stackScrollTop.value)
            .isEqualTo(expectedClampedValue)
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun setStackScrollTop_notGoingToShade_isNotClamped() = kosmos.runTest {
        enableSingleShade()
        shadeViewModel.activateIn(this.testScope)

        // Setup Media HUN
        val session = kosmos.fakeMediaSessionModel
        val mediaAlert = AlertingMediaEntryImpl(session.key)
        val mediaRow = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
        kosmos.headsUpNotificationRepository.setNotifications(mediaRow)

        // Setup Transition Lockscreen -> Shade (NOT Gone -> Shade)
        kosmos.fakeSceneDataSource.transitionState =
            changeSceneTransition(fromScene = Scenes.Lockscreen, toScene = Scenes.Shade)

        // Setup Bounds
        shadeViewModel.setShadeMediaBounds(YSpace(top = 50f, bottom = 250f))
        runCurrent()

        // Verify condition
        assertThat(shadeViewModel.isMediaGoingToShade).isFalse()

        // Act
        shadeViewModel.setStackScrollTop(100f, /* stackTopPadding= */ 10f)
        runCurrent()

        // Assert
        assertThat(kosmos.notificationScrollViewModel.stackScrollTop.value).isEqualTo(100f)
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME, StatusBarHeadline.FLAG_NAME)
    fun headsUpMediaAlertViewModel_retainedWhenInVisibleHuns() = kosmos.runTest {
        underTest.activateIn(this.testScope)

        // Setup Media HUN
        val session = kosmos.fakeMediaSessionModel
        val mediaAlert = AlertingMediaEntryImpl(session.key)
        val mediaRow = FakeHeadsUpRowRepository(key = mediaAlert.key, elementKey = mediaAlert)
        kosmos.headsUpNotificationRepository.setNotifications(mediaRow)
        runCurrent()

        assertThat(underTest.headsUpMediaAlertViewModel).isNotNull()

        // Mark HUN key as visible in interactor (simulating return transition)
        kosmos.headsUpNotificationInteractor.addVisibleHun(mediaAlert.key)
        runCurrent()

        // Remove active HUN row key from repository
        kosmos.headsUpNotificationRepository.setNotifications()
        runCurrent()

        // Verify ViewModel is still retained via visibleHuns state scan
        assertThat(underTest.headsUpMediaAlertViewModel).isNotNull()

        // Remove from visibleHuns -> ViewModel should now clear
        kosmos.headsUpNotificationInteractor.removeVisibleHun(mediaAlert.key)
        runCurrent()

        assertThat(underTest.headsUpMediaAlertViewModel).isNull()
    }
}
