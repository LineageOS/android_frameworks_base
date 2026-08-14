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

package com.android.systemui.statusbar.notification.icon.ui.viewmodel

import android.app.Notification
import android.content.applicationContext
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.activity.data.repository.activityManagerRepository
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.shared.model.DozeTransitionModel
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.testScope
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.scene.data.repository.sceneContainerRepository
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.MultipleOngoingActivityChipsModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsRefiner
import com.android.systemui.statusbar.chips.ui.viewmodel.chipsRefinerSet
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.addNotif
import com.android.systemui.statusbar.notification.promoted.shared.model.PromotedNotificationContentBuilder
import com.android.systemui.statusbar.phone.SysuiDarkIconDispatcher
import com.android.systemui.statusbar.phone.data.repository.fakeDarkIconRepository
import com.android.systemui.statusbar.phone.dozeParameters
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.whenever
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class NotificationIconContainerStatusBarViewModelTest(flags: FlagsParameterization) :
    SysuiTestCase() {

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf().andSceneContainer()
        }
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private val keyguardRepository = kosmos.fakeKeyguardRepository
    private val powerRepository = kosmos.fakePowerRepository
    private val keyguardTransitionRepository = kosmos.fakeKeyguardTransitionRepository
    private val darkIconRepository = kosmos.fakeDarkIconRepository
    private val activeNotificationsRepository = kosmos.activeNotificationListRepository

    private val shadeTestUtil by lazy { kosmos.shadeTestUtil }

    private val dozeParams = kosmos.dozeParameters

    lateinit var underTest: NotificationIconContainerStatusBarViewModel

    @Before
    fun setup() {
        underTest = kosmos.notificationIconContainerStatusBarViewModel
        kosmos.statusBarNotificationChipsInteractor.start()
        keyguardRepository.setKeyguardShowing(false)
        powerRepository.updateWakefulness(
            rawState = WakefulnessState.AWAKE,
            lastWakeReason = WakeSleepReason.OTHER,
            lastSleepReason = WakeSleepReason.OTHER,
        )
    }

    @Test
    fun animationsEnabled_isFalse_whenDeviceAsleepAndNotPulsing() = testScope.runTest {
        powerRepository.updateWakefulness(
            rawState = WakefulnessState.ASLEEP,
            lastWakeReason = WakeSleepReason.POWER_BUTTON,
            lastSleepReason = WakeSleepReason.OTHER,
        )
        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(transitionState = TransitionState.STARTED)
        )
        keyguardRepository.setDozeTransitionModel(DozeTransitionModel(to = DozeStateModel.DOZE_AOD))
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)
        runCurrent()
        assertThat(animationsEnabled).isFalse()
    }

    @Test
    fun animationsEnabled_isTrue_whenDeviceAsleepAndPulsing() = testScope.runTest {
        powerRepository.updateWakefulness(
            rawState = WakefulnessState.ASLEEP,
            lastWakeReason = WakeSleepReason.POWER_BUTTON,
            lastSleepReason = WakeSleepReason.OTHER,
        )
        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(transitionState = TransitionState.STARTED)
        )
        keyguardRepository.setDozeTransitionModel(
            DozeTransitionModel(to = DozeStateModel.DOZE_PULSING)
        )
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)
        runCurrent()
        assertThat(animationsEnabled).isTrue()
    }

    @Test
    fun animationsEnabled_isFalse_whenStartingToSleepAndNotControlScreenOff() = testScope.runTest {
        powerRepository.updateWakefulness(
            rawState = WakefulnessState.STARTING_TO_SLEEP,
            lastWakeReason = WakeSleepReason.POWER_BUTTON,
            lastSleepReason = WakeSleepReason.OTHER,
        )
        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(
                from = KeyguardState.GONE,
                to = KeyguardState.AOD,
                transitionState = TransitionState.STARTED,
            )
        )
        whenever(dozeParams.shouldControlScreenOff()).thenReturn(false)
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)
        runCurrent()
        assertThat(animationsEnabled).isFalse()
    }

    @Test
    fun animationsEnabled_isTrue_whenStartingToSleepAndControlScreenOff() = testScope.runTest {
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)
        assertThat(animationsEnabled).isTrue()

        powerRepository.updateWakefulness(
            rawState = WakefulnessState.STARTING_TO_SLEEP,
            lastWakeReason = WakeSleepReason.POWER_BUTTON,
            lastSleepReason = WakeSleepReason.OTHER,
        )
        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(
                from = KeyguardState.GONE,
                to = KeyguardState.AOD,
                transitionState = TransitionState.STARTED,
            )
        )
        whenever(dozeParams.shouldControlScreenOff()).thenReturn(true)

        runCurrent()
        assertThat(animationsEnabled).isTrue()
    }

    @Test
    fun animationsEnabled_isTrue_whenNotAsleep() = testScope.runTest {
        powerRepository.updateWakefulness(
            rawState = WakefulnessState.AWAKE,
            lastWakeReason = WakeSleepReason.POWER_BUTTON,
            lastSleepReason = WakeSleepReason.OTHER,
        )
        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(transitionState = TransitionState.STARTED)
        )
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)
        runCurrent()
        assertThat(animationsEnabled).isTrue()
    }

    @Test
    fun animationsEnabled_isTrue_whenKeyguardIsNotShowing() = testScope.runTest {
        val animationsEnabled by collectLastValue(underTest.animationsEnabled)

        keyguardTransitionRepository.sendTransitionStep(
            TransitionStep(transitionState = TransitionState.STARTED)
        )
        keyguardRepository.setKeyguardShowing(true)
        runCurrent()

        assertThat(animationsEnabled).isFalse()

        keyguardRepository.setKeyguardShowing(false)
        runCurrent()

        assertThat(animationsEnabled).isTrue()
    }

    @Test
    fun iconColors_testsDarkBounds() = testScope.runTest {
        val displayId = 123
        darkIconRepository.darkState(displayId).value =
            SysuiDarkIconDispatcher.DarkChange(emptyList(), 0f, 0xAABBCC)
        val iconColors by collectLastValue(underTest.iconColors(displayId)!!)
        assertThat(iconColors).isNotNull()

        assertThat(iconColors!!.tint).isEqualTo(0xAABBCC)

        val staticDrawableColor = iconColors!!.staticDrawableColor(Rect())

        assertThat(staticDrawableColor).isEqualTo(0xAABBCC)
    }

    @Test
    fun iconColors_staticDrawableColor_notInDarkTintArea() = testScope.runTest {
        val displayId = 321
        darkIconRepository.darkState(displayId).value =
            SysuiDarkIconDispatcher.DarkChange(listOf(Rect(0, 0, 5, 5)), 0f, 0xAABBCC)
        val iconColors by collectLastValue(underTest.iconColors(displayId)!!)
        val staticDrawableColor = iconColors?.staticDrawableColor(Rect(6, 6, 7, 7))
        assertThat(staticDrawableColor).isEqualTo(DarkIconDispatcher.DEFAULT_ICON_TINT)
    }

    @Test
    fun iconColors_notInDarkTintArea() = testScope.runTest {
        val displayId = 987
        darkIconRepository.darkState(displayId).value =
            SysuiDarkIconDispatcher.DarkChange(listOf(Rect(0, 0, 5, 5)), 0f, 0xAABBCC)
        val iconColors by collectLastValue(underTest.iconColors(displayId)!!)
        assertThat(iconColors!!.staticDrawableColor(Rect(6, 6, 7, 7)))
            .isEqualTo(DarkIconDispatcher.DEFAULT_ICON_TINT)
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun icons_withHeadline_tracksAppVisibilityChanges() = testScope.runTest {
        // Headline doesn't show on lockscreen
        if (SceneContainerFlag.isEnabled) {
            kosmos.sceneContainerRepository.instantlyTransitionTo(Scenes.Gone)
        } else {
            kosmos.fakeKeyguardTransitionRepository.transitionTo(
                KeyguardState.LOCKSCREEN,
                KeyguardState.GONE,
            )
        }

        val notifKey = "notif1"
        val notifUid = 12345
        addPromotedNotification(notifKey, notifUid)

        val latest by collectLastValue(underTest.icons)
        runCurrent()

        // The app isn't visible, so headline will have the chip. It will be filtered out of the
        // notification container.
        assertThat(latest!!.visibleIcons.map { it.notifKey }).doesNotContain(notifKey)

        // Now make the app visible
        val fakeActivityManagerRepository = kosmos.activityManagerRepository
        fakeActivityManagerRepository.setIsAppVisible(notifUid, true)
        runCurrent()

        // The chip is removed from headline and will appear in the notification container.
        assertThat(latest!!.visibleIcons.map { it.notifKey }).contains(notifKey)
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun icons_withHeadline_filtersByNotificationKey_notChipKey() = testScope.runTest {
        transitionToGone()

        val notifKey = "notif1"
        addNotification(notifKey)

        val chip =
            OngoingActivityChipModel.Active(
                key = "chip_key_different",
                notificationKey = notifKey,
                icon = null,
                content = OngoingActivityChipModel.Content.Text("Test"),
                colors = ColorsModel.SystemThemed,
                clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                isHidden = false,
            )
        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = listOf(chip))
                }
            }
        )

        val latest by collectLastValue(underTest.icons)
        runCurrent()

        assertThat(latest!!.visibleIcons.map { it.notifKey }).doesNotContain(notifKey)
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun icons_withHeadline_doesNotFilterNonNotificationChips() = testScope.runTest {
        transitionToGone()

        val notifKey = "screen_record"
        addNotification(notifKey)

        val chip =
            OngoingActivityChipModel.Active(
                key = notifKey,
                notificationKey = null,
                icon = null,
                content = OngoingActivityChipModel.Content.Text("Screen Record"),
                colors = ColorsModel.SystemThemed,
                clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                isHidden = false,
            )
        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = listOf(chip))
                }
            }
        )

        val latest by collectLastValue(underTest.icons)
        runCurrent()

        assertThat(latest!!.visibleIcons.map { it.notifKey }).contains(notifKey)
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun icons_withHeadline_hasMaxIcons() = testScope.runTest {
        transitionToGone()

        val notifKey = "notif1"
        addNotification(notifKey)

        val chip =
            OngoingActivityChipModel.Active(
                key = "chip_key",
                notificationKey = notifKey,
                icon = null,
                content = OngoingActivityChipModel.Content.Text("Test"),
                colors = ColorsModel.SystemThemed,
                clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                isHidden = false,
            )
        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = listOf(chip))
                }
            }
        )

        val latest by collectLastValue(underTest.icons)
        runCurrent()

        val maxIcons =
            kosmos.applicationContext.resources.getInteger(
                com.android.systemui.res.R.integer.max_notif_static_icons
            )
        assertThat(latest!!.iconLimit).isEqualTo(maxIcons)
        assertThat(latest!!.enableOverflowDot).isFalse()
    }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun icons_withoutHeadline_hasMaxIcons() = testScope.runTest {
        transitionToGone()

        val notifKey = "notif1"
        addNotification(notifKey)

        val latest by collectLastValue(underTest.icons)
        runCurrent()

        val maxIcons =
            kosmos.applicationContext.resources.getInteger(
                com.android.systemui.res.R.integer.max_notif_static_icons
            )
        assertThat(latest!!.iconLimit).isEqualTo(maxIcons)
        assertThat(latest!!.enableOverflowDot).isTrue()
    }

    private suspend fun transitionToGone() {
        if (SceneContainerFlag.isEnabled) {
            kosmos.sceneContainerRepository.instantlyTransitionTo(Scenes.Gone)
        } else {
            keyguardTransitionRepository.transitionTo(KeyguardState.LOCKSCREEN, KeyguardState.GONE)
        }
    }

    private fun addNotification(notifKey: String) {
        activeNotificationsRepository.addNotif(
            activeNotificationModel(
                key = notifKey,
                uid = 12345,
                groupKey = "group.$notifKey",
                packageName = "fake.package.$notifKey",
                statusBarIcon =
                    Icon.createWithResource(
                        kosmos.applicationContext,
                        com.android.systemui.res.R.drawable.ic_android,
                    ),
            )
        )
    }

    private fun addPromotedNotification(notifKey: String, notifUid: Int) {
        val promotedContentBuilder = PromotedNotificationContentBuilder(notifKey)
        promotedContentBuilder.applyToShared {
            this.compactContent =
                Notification.ResolvedBasicCompactContent(
                    Notification.ResolvedCompactIcon(
                        Notification.ResolvedCompactIcon.SOURCE_SMALL_ICON,
                        null,
                    ),
                    null,
                    0,
                )
        }
        activeNotificationsRepository.addNotif(
            activeNotificationModel(
                key = notifKey,
                uid = notifUid,
                groupKey = "group.$notifKey",
                packageName = "fake.package.$notifKey",
                statusBarIcon =
                    Icon.createWithResource(
                        kosmos.applicationContext,
                        com.android.systemui.res.R.drawable.ic_android,
                    ),
                promotedContent = promotedContentBuilder.build(),
            )
        )
    }
}
