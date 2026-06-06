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
package com.android.systemui.statusbar.events

import android.location.flags.Flags.FLAG_LOCATION_INDICATORS_ANIMATION
import android.location.flags.Flags.FLAG_LOCATION_INDICATORS_ENABLED
import android.location.flags.Flags.locationIndicatorsEnabled
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.UsesFlags
import android.platform.test.flag.junit.FlagsParameterization
import android.testing.TestableLooper
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.BroadcastDispatcherCustomExecutor
import com.android.systemui.display.domain.interactor.ConnectedDisplayInteractor
import com.android.systemui.display.domain.interactor.ConnectedDisplayInteractor.PendingDisplay
import com.android.systemui.kosmos.mainCoroutineContext
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.logcatLogBuffer
import com.android.systemui.privacy.PrivacyApplication
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.privacy.PrivacyItemController
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.FakeBatteryControllerImpl
import com.android.systemui.testKosmosNew
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.argThat
import com.android.systemui.util.time.fakeSystemClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@RunWith(ParameterizedAndroidJunit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@SmallTest
@UsesFlags(Flags::class, android.location.flags.Flags::class)
class SystemEventCoordinatorTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val fakeSystemClock = kosmos.fakeSystemClock
    private val testScope = kosmos.testScope
    private val connectedDisplayInteractor = FakeConnectedDisplayInteractor()
    private val batteryController = FakeBatteryControllerImpl()

    @Mock lateinit var privacyController: PrivacyItemController
    @Mock lateinit var scheduler: SystemStatusAnimationScheduler

    private val systemEventCoordinator: SystemEventCoordinator by lazy {
        SystemEventCoordinator(
                fakeSystemClock,
                batteryController,
                privacyController,
                context,
                testScope.backgroundScope,
                connectedDisplayInteractor,
                logcatLogBuffer("SystemEventCoordinatorTest"),
                kosmos.mainCoroutineContext,
            )
            .apply { attachScheduler(scheduler) }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(
                FLAG_LOCATION_INDICATORS_ENABLED,
                BroadcastDispatcherCustomExecutor.FLAG_NAME,
            )
        }

        private const val ADVANCE_TIME_WITHIN_DEBOUNCE_MS = DEBOUNCE_TIME_LOCATION - 100_000L
        private const val ADVANCE_TIME_OUTSIDE_DEBOUNCE_MS = DEBOUNCE_TIME_LOCATION + 100_000L
        private const val ADVANCE_TIME_SHORT_MS = 50_000L
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        whenever(privacyController.locationAvailable).thenReturn(locationIndicatorsEnabled())
        overrideResource(R.string.config_cameraGesturePackage, DEFAULT_CAMERA_PACKAGE_NAME)
    }

    @Test
    fun startObserving_batteryPluggedIn_doesNotPropagateOnStart() =
        testScope.runTest {
            batteryController._isPluggedIn = true

            systemEventCoordinator.startObserving()

            verify(scheduler, never()).onStatusEvent(any())
        }

    @Test
    fun startObserving_batteryPluggedInAfterStart_propagatesEvent() =
        testScope.runTest {
            systemEventCoordinator.startObserving()

            batteryController._isPluggedIn = true

            verify(scheduler).onStatusEvent(any<BatteryEvent>())
        }

    @Test
    @EnableFlags("com.android.systemui.status_bar_is_battery_chip_controlled_by_config")
    fun startObserving_batteryChipDisabled_doesNotPropagateEvent() =
        testScope.runTest {
            overrideResource(R.bool.config_isStatusBarBatteryChipEnabled, false)

            systemEventCoordinator.startObserving()

            batteryController._isPluggedIn = true

            verify(scheduler, never()).onStatusEvent(any())
        }

    @Test
    fun startObserving_propagatesConnectedDisplayStatusEvents() =
        testScope.runTest {
            systemEventCoordinator.startObserving()

            connectedDisplayInteractor.emit()
            connectedDisplayInteractor.emit()

            verify(scheduler, times(2)).onStatusEvent(any<ConnectedDisplayEvent>())
        }

    @Test
    fun stopObserving_doesNotPropagateConnectedDisplayStatusEvents() =
        testScope.runTest {
            systemEventCoordinator.startObserving()

            connectedDisplayInteractor.emit()

            verify(scheduler).onStatusEvent(any<ConnectedDisplayEvent>())

            systemEventCoordinator.stopObserving()

            connectedDisplayInteractor.emit()

            verifyNoMoreInteractions(scheduler)
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_locationFlagOn_showsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_locationFlagOn_locationAnimationOff_doesNotShowAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @DisableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_locationFlagOff_doesNotShowAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @DisableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationAndMic_locationFlagOff_showsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    ),
                    PrivacyItem(
                        application = PrivacyApplication("recorder", 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    ),
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationAndMic_locationFlagOn_showsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    ),
                    PrivacyItem(
                        application = PrivacyApplication("recorder", 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    ),
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationAndMic_locationFlagOn_locationAnimationOff_showsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    ),
                    PrivacyItem(
                        application = PrivacyApplication("recorder", 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    ),
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_respectsDebounceWindow() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, show animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })

            // Second event, within debounce window, should not show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            // The listener no-ops if the list of privacy items is identical to the last one.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Third event, after debounce window, should show animation again (More than 600_000L
            // since last animation)
            fakeSystemClock.advanceTime(ADVANCE_TIME_OUTSIDE_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler, times(2)).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_differentApps_respectsDebounceWindow() =
        testScope.runTest {
            val privacyList1 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val privacyList2 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("photos", 2),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, show animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList1)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })

            // Second event from a different app, within debounce window, should show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList2)
            verify(scheduler, times(2)).onStatusEvent(argThat { it.showAnimation })

            // Third event, from the first app again, within its debounce window, should NOT show
            // animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_SHORT_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList1)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_differentApps_locationAnimationOff_doesNotShowAnimationAfterDebounce() =
        testScope.runTest {
            val privacyList1 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val privacyList2 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("photos", 2),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, don't show animation because flag is off
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList1)

            // Second event from a different app, within debounce window, should show animation, but
            // flag is off so no animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList2)

            // Third event, from the first app again, within its debounce window, should NOT show
            // animation, flag is off anyway
            fakeSystemClock.advanceTime(ADVANCE_TIME_SHORT_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList1)

            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @DisableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_flagOff_neverShowsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, should not show animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Second event, within debounce window, should not show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            // The listener no-ops if the list of privacy items is identical to the last one.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })

            // Third event, after debounce window, should not show animation (More than 600_000L
            // since last animation)
            fakeSystemClock.advanceTime(ADVANCE_TIME_OUTSIDE_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationOnly_locationAnimationOff_neverShowsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, should not show animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Second event, within debounce window, should not show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            // The listener no-ops if the list of privacy items is identical to the last one.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })

            // Third event, after debounce window, should not show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_OUTSIDE_DEBOUNCE_MS)
            // We must clear the privacy items first to trigger the listener.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)
            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    fun onPrivacyItemsChanged_notDefaultCamera_showsAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("package1", 1),
                        privacyType = PrivacyType.TYPE_CAMERA,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    fun onPrivacyItemsChanged_defaultCameraApp_cameraAccess_doesNotShowAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_CAMERA,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    fun onPrivacyItemsChanged_defaultCameraApp_microphoneAccess_doesNotShowAnimation() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    fun onPrivacyItemsChanged_defaultCamera_thenAnotherApp_showsAnimation() =
        testScope.runTest {
            val privacyList1 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_CAMERA,
                    )
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList1)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            val privacyList2 =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_CAMERA,
                    ),
                    PrivacyItem(
                        application = PrivacyApplication("package1", 1),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    ),
                )
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList2)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationThenMicForDefaultCamera_noAnimation() =
        testScope.runTest {
            val locationList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val micAndLocationList =
                locationList +
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )

            // First, location access shows animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })

            // Second, location access within debounce window, no animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Third, add mic access for default camera, no animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationThenMicForDefaultCamera_locationAnimationOff_noAnimation() =
        testScope.runTest {
            val locationList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val micAndLocationList =
                locationList +
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )

            // First, location access shows animation, but flag is off.
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)

            // Second, location access within debounce window, no animation, flag is off
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)

            // Third, add mic access for default camera, no animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_micForDefaultCameraThenLocation_showsAnimationOnce() =
        testScope.runTest {
            val micList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )
                )
            val micAndLocationList =
                micList +
                    PrivacyItem(
                        application = PrivacyApplication("maps", 2),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )

            // First, mic access for default camera, no animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(micList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Second, add location access, shows animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })

            // Third, second location access within debounce window, no animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_micForDefaultCameraThenLocation_locationAnimationOff_doesNotShowAnimation() =
        testScope.runTest {
            val micList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication(DEFAULT_CAMERA_PACKAGE_NAME, 1),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )
                )
            val micAndLocationList =
                micList +
                    PrivacyItem(
                        application = PrivacyApplication("maps", 2),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )

            // First, mic access for default camera, no animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(micList)

            // Second, add location access, flag is off so no animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)

            // Third, second location access within debounce window, no animation, flag is off
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationDebounced_thenMic_showsAnimation() =
        testScope.runTest {
            val locationList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val micAndLocationList =
                locationList +
                    PrivacyItem(
                        application = PrivacyApplication("recorder", 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )

            // First, location access shows animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })

            // Second, location access within debounce window, no animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)
            verify(scheduler).onStatusEvent(argThat { !it.showAnimation })

            // Third, add mic access, which should show an animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler, times(2)).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_locationDebounced_thenMic_locationAnimationOff_showsAnimation() =
        testScope.runTest {
            val locationList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )
            val micAndLocationList =
                locationList +
                    PrivacyItem(
                        application = PrivacyApplication("recorder", 2),
                        privacyType = PrivacyType.TYPE_MICROPHONE,
                    )

            // First, location access doesn't show animation because the flag is off
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)

            // Second, location access within debounce window, no animation, flag is off
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(locationList)
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })

            // Third, add mic access, which should show an animation
            systemEventCoordinator
                .getPrivacyStateListener()
                .onPrivacyItemsChanged(micAndLocationList)
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED, FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_location_continuousUsage_onlyAnimatesFirstTime() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, show animation
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Second event, within debounce window, should not show animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Third event, also within the debounce window of the *last usage*, should not show
            // animation
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Verify that the animation was only shown once, and no-animation was shown twice.
            verify(scheduler).onStatusEvent(argThat { it.showAnimation })
            verify(scheduler, times(2)).onStatusEvent(argThat { !it.showAnimation })
        }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_ANIMATION)
    fun onPrivacyItemsChanged_location_continuousUsage_locationAnimationOff_doesNotAnimate() =
        testScope.runTest {
            val privacyList =
                listOf(
                    PrivacyItem(
                        application = PrivacyApplication("maps", 1),
                        privacyType = PrivacyType.TYPE_LOCATION,
                    )
                )

            // First event, don't show animation because the flag is off
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Second event, within debounce window, should not show animation, flag is off
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Third event, also within the debounce window of the *last usage*, should not show
            // animation. flag is off
            fakeSystemClock.advanceTime(ADVANCE_TIME_WITHIN_DEBOUNCE_MS)
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(emptyList())
            systemEventCoordinator.getPrivacyStateListener().onPrivacyItemsChanged(privacyList)

            // Verify that no-animation was shown three times.
            verify(scheduler, times(3)).onStatusEvent(argThat { !it.showAnimation })
        }

    class FakeConnectedDisplayInteractor : ConnectedDisplayInteractor {
        private val flow = MutableSharedFlow<Unit>()

        suspend fun emit() = flow.emit(Unit)

        override val connectedDisplayState: StateFlow<ConnectedDisplayInteractor.State>
            get() = TODO("Not yet implemented")

        override val connectedDisplayAddition: Flow<Unit>
            get() = flow

        override val connectedDisplayRemoval: Flow<Int>
            get() = MutableSharedFlow()

        override val pendingDisplay: Flow<PendingDisplay?>
            get() = MutableSharedFlow<PendingDisplay>()

        override val concurrentDisplaysInProgress: Flow<Boolean>
            get() = TODO("Not yet implemented")
    }
}

private const val DEFAULT_CAMERA_PACKAGE_NAME = "my.camera.package"
