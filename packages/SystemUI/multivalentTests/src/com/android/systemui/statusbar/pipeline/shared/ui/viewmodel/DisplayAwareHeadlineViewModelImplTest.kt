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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.app.Notification
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.animation.Expandable
import com.android.systemui.display.data.repository.displayStateRepository
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.EnableHeadline
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.keyguard.data.repository.FakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.notifications.visualalerts.headsup.data.repository.UnconfinedFakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.addNotif
import com.android.systemui.statusbar.notification.promoted.shared.model.PromotedNotificationContentBuilder
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DisplayAwareHeadlineViewModelImplTest : SysuiTestCase() {

    private val kosmos =
        testKosmos().useUnconfinedTestDispatcher().apply {
            // Heads up state will only update if the keyguard is not locked.
            fakeKeyguardTransitionRepository =
                FakeKeyguardTransitionRepository(initInLockscreen = false, testScope = testScope)
        }
    private val Kosmos.underTest by Kosmos.Fixture {
        displayAwareHeadlineViewModelImpl.also { it.activateIn(testScope) }
    }

    @Before
    fun setUp() = kosmos.run {
        headlineItemsAdapter = fakeHeadlineItemsAdapter
        agentIconInteractor = fakeAgentIconInteractor
    }

    @Test
    fun items_correctlyProvidesItems() = kosmos.runTest {
        // TODO(b/486143387): Assert that deleted items stay until transition is done
        fakeHeadlineItemsAdapter.chips.value = emptyList()
        assertThat(underTest.chips).hasSize(0)

        fakeHeadlineItemsAdapter.chips.value = listOf(Item1)
        assertThat(underTest.chips).hasSize(1)
        assertThat(underTest.chips[0].key).isEqualTo(Item1.key)

        fakeHeadlineItemsAdapter.chips.value = listOf(Item1, Item2, Item3)
        assertThat(underTest.chips).hasSize(3)
        assertThat(underTest.chips[0].key).isEqualTo(Item1.key)
        assertThat(underTest.chips[1].key).isEqualTo(Item2.key)
        assertThat(underTest.chips[2].key).isEqualTo(Item3.key)
    }

    @Test
    fun format_whenLargeScreen_returnsExpanded() = kosmos.runTest {
        val repository = displayStateRepository
        repository.setIsWideScreen(true)
        assertThat(underTest.format).isEqualTo(HeadlineFormat.EXPANDED)
    }

    @Test
    fun format_whenNotLargeScreen_returnsCarousel() = kosmos.runTest {
        val repository = displayStateRepository
        repository.setIsWideScreen(false)
        assertThat(underTest.format).isEqualTo(HeadlineFormat.CAROUSEL)
    }

    @Test
    @EnableHeadline
    fun hasVisibleHun_updatesCorrectly() = kosmos.runTest {
        fakeHeadlineItemsAdapter.hasVisibleHun.value = false
        assertThat(underTest.hasVisibleHun).isFalse()

        fakeHeadlineItemsAdapter.hasVisibleHun.value = true
        assertThat(underTest.hasVisibleHun).isTrue()

        fakeHeadlineItemsAdapter.hasVisibleHun.value = false
        assertThat(underTest.hasVisibleHun).isFalse()
    }

    @Test
    @EnableSceneContainer
    fun onOverflowDotClicked_expandsNotificationsShade() = kosmos.runTest {
        enableSingleShade()
        underTest.onOverflowDotClicked()

        assertThat(sceneInteractor.currentSceneAsState).isEqualTo(Scenes.Shade)
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_DUAL_SHADE)
    fun onOverflowDotClicked_dualShade_opensNotificationOverlay() = kosmos.runTest {
        enableDualShade()
        underTest.onOverflowDotClicked()

        assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.NotificationsShade)
    }

    @Test
    fun chips_whenAgentWhisperingOnDefaultDisplay_chipsAreSuppressed() = kosmos.runTest {
        fakeHeadlineItemsAdapter.chips.value = listOf(Item1, Item2)
        assertThat(underTest.chips).hasSize(2)

        fakeAgentIconInteractor.isAgentWhispering = true
        assertThat(underTest.chips).isEmpty()

        fakeAgentIconInteractor.isAgentWhispering = false
        assertThat(underTest.chips).hasSize(2)
    }

    @Test
    @EnableSceneContainer
    fun items_showingHeadsUp_largeScreen_omitsChip() = kosmos.runTest {
        setDeviceEntered(true)
        headlineItemsAdapter = headlineItemsAdapterImpl
        statusBarNotificationChipsInteractor.start()
        displayStateRepository.setIsWideScreen(true)

        activeNotificationListRepository.addNotif(
            createNotifModel(key = "notif1", packageName = "pkg1")
        )
        activeNotificationListRepository.addNotif(
            createNotifModel(key = "notif2", packageName = "pkg2")
        )

        headsUpNotificationRepository.setNotifications(
            UnconfinedFakeHeadsUpRowRepository(
                key = "notif2",
                pinnedStatus = MutableStateFlow(PinnedStatus.PinnedByUser),
            )
        )

        assertThat(underTest.chips).hasSize(1)
        assertThat(underTest.chips[0].key.key).isEqualTo("notif1")
    }

    @Test
    @EnableSceneContainer
    fun items_showingHeadsUp_notLargeScreen_includesChip() = kosmos.runTest {
        setDeviceEntered(true)
        headlineItemsAdapter = headlineItemsAdapterImpl
        statusBarNotificationChipsInteractor.start()
        displayStateRepository.setIsWideScreen(false)

        activeNotificationListRepository.addNotif(
            createNotifModel(key = "notif1", packageName = "pkg1")
        )
        activeNotificationListRepository.addNotif(
            createNotifModel(key = "notif2", packageName = "pkg2")
        )

        headsUpNotificationRepository.setNotifications(
            UnconfinedFakeHeadsUpRowRepository(
                key = "notif2",
                pinnedStatus = MutableStateFlow(PinnedStatus.PinnedByUser),
            )
        )

        assertThat(underTest.chips).hasSize(2)
        assertThat(underTest.chips[0].key.key).isEqualTo("notif1")
        assertThat(underTest.chips[1].key.key).isEqualTo("notif2")
    }

    private companion object {
        fun createNotifModel(key: String, packageName: String) =
            activeNotificationModel(
                key = key,
                packageName = packageName,
                promotedContent =
                    PromotedNotificationContentBuilder(key = key)
                        .applyToShared {
                            compactContent =
                                Notification.ResolvedBasicCompactContent(
                                    Notification.ResolvedCompactIcon(
                                        Notification.ResolvedCompactIcon.SOURCE_SMALL_ICON,
                                        null,
                                    ),
                                    null,
                                    Notification.SEMANTIC_STYLE_UNSPECIFIED,
                                )
                        }
                        .build(),
            )

        fun createEmptyHeadlineItem(key: Int): HeadlineChipItemViewModel {
            return HeadlineChipItemViewModel(
                key = HeadlineItemKey.HeadlineChipItemKey(key),
                startContents = emptyList(),
                endContents = emptyList(),
                expandable = Expandable.empty(),
            )
        }

        val Item1 = createEmptyHeadlineItem(1)
        val Item2 = createEmptyHeadlineItem(2)
        val Item3 = createEmptyHeadlineItem(3)
    }
}
