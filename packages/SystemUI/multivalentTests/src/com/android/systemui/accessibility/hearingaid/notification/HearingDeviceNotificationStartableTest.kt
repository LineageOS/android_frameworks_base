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

package com.android.systemui.accessibility.hearingaid.notification

import android.app.Notification
import android.app.PendingIntent
import android.app.notificationManager
import android.bluetooth.AudioInputControl
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHapPresetInfo
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.bluetooth.BatteryLevelsInfo
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.HapClientProfile
import com.android.settingslib.bluetooth.HearingAidInfo
import com.android.settingslib.bluetooth.hearingdevices.AmbientVolumeController
import com.android.settingslib.bluetooth.hearingdevices.PresetController
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.bluetooth.cachedBluetoothDeviceManager
import com.android.systemui.bluetooth.localBluetoothManager
import com.android.systemui.bluetooth.localBluetoothProfileManager
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.bluetooth.data.repository.bluetoothRepository
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.spy
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@SmallTest
class HearingDeviceNotificationStartableTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val notificationManager by lazy { kosmos.notificationManager }
    private val dismissController by lazy { kosmos.hearingDeviceNotificationDismissController }
    private val bluetoothRepository by lazy { kosmos.bluetoothRepository }
    private val underTest by lazy { spy(kosmos.hearingDeviceNotificationStartable) }
    private val localBluetoothManager by lazy { kosmos.localBluetoothManager!! }
    private val profileManager by lazy { kosmos.localBluetoothProfileManager }
    private val cachedBluetoothDeviceManager by lazy { kosmos.cachedBluetoothDeviceManager }

    private val leftDevice =
        mock<BluetoothDevice> {
            on { address } doReturn TEST_DEVICE_ADDRESS
            on { isConnected } doReturn true
        }
    private val rightDevice =
        mock<BluetoothDevice> {
            on { address } doReturn TEST_MEMBER_DEVICE_ADDRESS
            on { isConnected } doReturn true
        }
    private val rightCachedDevice =
        mock<CachedBluetoothDevice> {
            on { device } doReturn rightDevice
            on { address } doReturn TEST_MEMBER_DEVICE_ADDRESS
            on { name } doReturn TEST_MEMBER_DEVICE_NAME
            on { getDeviceSide() } doReturn HearingAidInfo.DeviceSide.SIDE_RIGHT
            on { isConnected } doReturn true
            on { isHearingDevice } doReturn true
            on { batteryLevel } doReturn 60
        }
    private val leftCachedDevice =
        mock<CachedBluetoothDevice> {
            on { device } doReturn leftDevice
            on { address } doReturn TEST_DEVICE_ADDRESS
            on { name } doReturn TEST_DEVICE_NAME
            on { getDeviceSide() } doReturn HearingAidInfo.DeviceSide.SIDE_LEFT
            on { isConnected } doReturn true
            on { isHearingDevice } doReturn true
            on { batteryLevel } doReturn 50
        }
    private val hapProfile =
        mock<HapClientProfile> {
            on { isProfileReady } doReturn true
            on { getConnectionStatus(any()) } doReturn BluetoothProfile.STATE_CONNECTED
        }
    private val presetController = mock<PresetController>()
    private val ambientVolumeController = mock<AmbientVolumeController>()
    private val mockPendingIntent = mock<PendingIntent>()

    @Before
    fun setUp() {
        leftCachedDevice.stub {
            on { associatedDevices } doReturn setOf(leftCachedDevice, rightCachedDevice)
        }
        bluetoothRepository.setConnectedDevices(listOf(leftCachedDevice))
        dismissController.stub {
            on { updateAndCheckNotification(anyString(), anyInt()) } doReturn true
        }
        profileManager.stub { on { hapClientProfile } doReturn hapProfile }
        cachedBluetoothDeviceManager.stub {
            on { cachedDevicesCopy } doReturn listOf(leftCachedDevice)
        }
        localBluetoothManager.stub {
            on { profileManager } doReturn
                this@HearingDeviceNotificationStartableTest.profileManager
            on { cachedDeviceManager } doReturn
                this@HearingDeviceNotificationStartableTest.cachedBluetoothDeviceManager
        }

        doReturn(mockPendingIntent).whenever(underTest).getDeviceDetailsPendingIntent(any())
        underTest.presetController = presetController
        underTest.ambientVolumeController = ambientVolumeController
    }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_neitherPresetNorAmbientSupported_cancelNotification() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(false)

            underTest.start()
            runAllReady()

            verify(notificationManager).cancel(anyString(), anyInt())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsPresetOnly_showNotification() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(false)

            underTest.start()
            runAllReady()

            verify(notificationManager).notify(anyString(), anyInt(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsAmbientOnly_showNotification() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(true)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(2)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_down))
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_up))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_batteryUnknown_showStatusOnly() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            leftCachedDevice.stub {
                on { batteryLevel } doReturn BluetoothDevice.BATTERY_LEVEL_UNKNOWN
                on { batteryLevelsInfo } doReturn null
            }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_batteryInfoAvailable_showLeftRightBattery() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            val batteryInfo = BatteryLevelsInfo(50, 60, -1, -1)
            leftCachedDevice.stub { on { batteryLevelsInfo } doReturn batteryInfo }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(
                    R.string.accessibility_hearing_device_left_right_battery_level,
                    "50%",
                    "60%",
                ) + " • " + context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_leftBatteryInfoAvailable_showLeftBattery() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            val batteryInfo = BatteryLevelsInfo(50, BluetoothDevice.BATTERY_LEVEL_UNKNOWN, -1, -1)
            leftCachedDevice.stub { on { batteryLevelsInfo } doReturn batteryInfo }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(R.string.accessibility_hearing_device_left_battery_level, "50%") +
                    " • " +
                    context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_rightBatteryInfoAvailable_showRightBattery() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            val batteryInfo = BatteryLevelsInfo(BluetoothDevice.BATTERY_LEVEL_UNKNOWN, 60, -1, -1)
            leftCachedDevice.stub { on { batteryLevelsInfo } doReturn batteryInfo }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(
                    R.string.accessibility_hearing_device_right_battery_level,
                    "60%",
                ) + " • " + context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_hasBilateralBatteries_setsLowestBatteryOnChipText() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            val batteryInfo = BatteryLevelsInfo(50, 60, -1, -1)
            leftCachedDevice.stub { on { batteryLevelsInfo } doReturn batteryInfo }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.extras.getString(Notification.EXTRA_SHORT_CRITICAL_TEXT))
                .isEqualTo("50%")
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_hasTrackedDevicesWithMultipleBatteries_setsLowestBatteryOnChipText() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            leftCachedDevice.stub {
                on { batteryLevelsInfo } doReturn null
                on { batteryLevel } doReturn 70
            }
            rightCachedDevice.stub { on { batteryLevel } doReturn 45 }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.extras.getString(Notification.EXTRA_SHORT_CRITICAL_TEXT))
                .isEqualTo("45%")
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_shouldNotShowNotification_noNotification() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            dismissController.stub {
                on { updateAndCheckNotification(anyString(), anyInt()) } doReturn false
            }

            underTest.start()
            runAllReady()

            verify(notificationManager, never()).notify(anyString(), anyInt(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_deviceActive_showActiveSubtext() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            leftCachedDevice.stub {
                on { isActiveDevice(BluetoothProfile.HEARING_AID) } doReturn true
                on { isActiveDevice(BluetoothProfile.LE_AUDIO) } doReturn false
            }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(R.string.accessibility_hearing_device_battery_level, "50%") +
                    " • " +
                    context.getString(R.string.quick_settings_hearing_devices_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_deviceConnectedNotActive_showConnectedSubtext() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            leftCachedDevice.stub {
                on { isActiveDevice(BluetoothProfile.HEARING_AID) } doReturn false
                on { isActiveDevice(BluetoothProfile.LE_AUDIO) } doReturn false
            }

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            val expectedMessage =
                context.getString(R.string.accessibility_hearing_device_battery_level, "50%") +
                    " • " +
                    context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun checkConnectedDevices_noHearingDevices_cancelNotification() =
        kosmos.runTest {
            bluetoothRepository.setConnectedDevices(emptyList())

            underTest.start()
            runAllReady()

            verify(notificationManager).cancel(anyString(), anyInt())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun checkConnectedDevices_registerCallbackForAssociatedDevice() =
        kosmos.runTest {
            leftCachedDevice.stub {
                on { associatedDevices } doReturn setOf(leftCachedDevice, rightCachedDevice)
            }

            underTest.start()
            runAllReady()

            verify(leftCachedDevice).registerCallback(any(), any())
            verify(rightCachedDevice).registerCallback(any(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onDeviceAttributesChanged_updateNotification() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            underTest.start()
            runAllReady()

            // Change battery level to ensure content changes
            leftCachedDevice.stub { on { batteryLevel } doReturn 70 }

            underTest.onDeviceAttributesChanged()
            runAllReady()

            // notify called twice: once in start(), once in onDeviceAttributesChanged()
            verifyAndCaptureNotification(2)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_contentIdentical_skipNotify() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            underTest.start()
            runAllReady()

            verifyAndCaptureNotification(1)

            // Trigger again with identical state
            underTest.onDeviceAttributesChanged()
            runAllReady()

            // Still only called once (i.e. not called again)
            verifyAndCaptureNotification(1)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_verifyVisibilityAndLabel() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
            assertThat(notification.extras.getString(Notification.EXTRA_SUBSTITUTE_APP_NAME))
                .isEqualTo(context.getString(com.android.internal.R.string.android_system_label))
            assertThat(notification.contentIntent).isEqualTo(mockPendingIntent)
            assertThat(notification.extras.getInt(Notification.EXTRA_TEXT_LIVE_REGION))
                .isEqualTo(1) // View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun start_verifyChannelVisibility() =
        kosmos.runTest {
            underTest.start()
            runAllReady()

            val channelCaptor = argumentCaptor<android.app.NotificationChannel>()
            verify(notificationManager).createNotificationChannel(channelCaptor.capture())
            val channel = channelCaptor.firstValue
            assertThat(channel.lockscreenVisibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun dismissalBroadcast_callDismissOnController() =
        kosmos.runTest {
            underTest.start()
            runAllReady()
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getDismissIntent())
            runAllReady()

            verify(dismissController).dismissNotification(TEST_DEVICE_ADDRESS)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun connectedDevicesFlow_removeOneDevice_callRemoveDeviceOnController() =
        kosmos.runTest {
            val otherDevice = mock<CachedBluetoothDevice>()
            otherDevice.stub {
                on { isHearingDevice } doReturn true
                on { associatedDevices } doReturn setOf(otherDevice)
            }
            bluetoothRepository.setConnectedDevices(listOf(leftCachedDevice, otherDevice))

            underTest.start()
            runAllReady()
            bluetoothRepository.setConnectedDevices(listOf(otherDevice))
            runAllReady()

            verify(dismissController).removeDevice(TEST_DEVICE_ADDRESS)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun connectedDevicesFlow_disconnectAll_callResetOnController() =
        kosmos.runTest {
            underTest.start()
            runAllReady()
            bluetoothRepository.setConnectedDevices(emptyList())
            runAllReady()

            verify(dismissController).reset()
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binauralDifferentPresets_showLeftRightPresetButtons() =
        kosmos.runTest {
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1))
            stubPreset(rightDevice, listOf(presetInfo1, presetInfo2))

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(2)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_left))
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_right))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binauralIdenticalPresets_showSinglePresetButton() =
        kosmos.runTest {
            val presetInfo = createPresetInfo(1, "Preset 1")
            stubPreset(leftDevice, listOf(presetInfo))
            stubPreset(rightDevice, listOf(presetInfo))

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(1)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_change))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binaural_oneHapDisconnected_showSinglePresetButton() =
        kosmos.runTest {
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1))
            stubPreset(
                rightDevice,
                listOf(presetInfo1, presetInfo2),
                connectionStatus = BluetoothProfile.STATE_DISCONNECTED,
            )

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(1)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_change))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binaural_bothHapDisconnected_cancelNotification() =
        kosmos.runTest {
            stubPreset(
                leftDevice,
                emptyList(),
                connectionStatus = BluetoothProfile.STATE_DISCONNECTED,
            )
            stubPreset(
                rightDevice,
                emptyList(),
                connectionStatus = BluetoothProfile.STATE_DISCONNECTED,
            )

            underTest.start()
            runAllReady()

            verify(notificationManager).cancel(anyString(), anyInt())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binaural_oneBleDisconnected_showSinglePresetButton() =
        kosmos.runTest {
            leftCachedDevice.stub { on { isConnected } doReturn true }
            rightCachedDevice.stub { on { isConnected } doReturn false }
            bluetoothRepository.setConnectedDevices(listOf(leftCachedDevice))
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1))
            stubPreset(rightDevice, listOf(presetInfo1, presetInfo2))

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(1)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_change))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun presetNextBroadcast_notSynchronizedPreset_selectsPresetForEachDevices() =
        kosmos.runTest {
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1, presetInfo2), supportsSync = false)
            stubPreset(rightDevice, listOf(presetInfo1, presetInfo2), supportsSync = false)
            underTest.start()
            runAllReady()

            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getPresetNextIntent())
            advancePastPresetDebounce()

            verify(presetController).selectPreset(leftDevice, 2)
            verify(presetController).selectPreset(rightDevice, 2)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun presetNextBroadcast_synchronizedPreset_selectsPresetForGroup() =
        kosmos.runTest {
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1, presetInfo2), supportsSync = true)
            stubPreset(rightDevice, listOf(presetInfo1, presetInfo2), supportsSync = true)
            underTest.start()
            runAllReady()

            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getPresetNextIntent())
            advancePastPresetDebounce()

            verify(presetController).selectPresetForGroup(TEST_GROUP_ID, 2)
            verify(presetController, never()).selectPreset(any(), anyInt())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun presetNextBroadcast_continuousClicks_usesOptimisticCacheAndDebounces() =
        kosmos.runTest {
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            val presetInfo3 = createPresetInfo(3, "Preset 3")
            // Initial active preset is 1, not synchronized to simplify verification
            stubPreset(
                leftDevice,
                listOf(presetInfo1, presetInfo2, presetInfo3),
                activeIndex = 1,
                supportsSync = false,
            )
            underTest.start()
            runAllReady()

            // Click 1: Expect to target Preset 2
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getPresetNextIntent())
            runAllReady()

            // Click 2 (fast): Expect to target Preset 3 (based on cache of Preset 2)
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getPresetNextIntent())
            runAllReady()

            // Advance time but less than debounce
            advanceTimeBy(100L)
            runAllReady()

            // Verify no commands sent yet
            verify(presetController, never()).selectPreset(any(), anyInt())

            // Advance past debounce
            advancePastPresetDebounce()

            // Verify selectPreset called with final targeted preset (3)
            verify(presetController, times(1)).selectPreset(leftDevice, 3)
            // And verify it didn't call for preset 2
            verify(presetController, never()).selectPreset(leftDevice, 2)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onPresetChangedFromRemote_updatesNotification_unifiedLayout() =
        kosmos.runTest {
            val presetInfo = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo, presetInfo2))
            stubPreset(rightDevice, listOf(presetInfo, presetInfo2))
            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)

            presetController.stub { on { getActivePreset(leftDevice) } doReturn 2 }

            underTest.onPresetChangedFromRemote(leftDevice, 2)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)
            val expectedFeedback =
                context.getString(
                    R.string.accessibility_hearing_device_preset_change_feedback,
                    "Preset 2",
                )
            verifyNotificationText(notification, expectedFeedback)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onPresetChangedFromRemote_updatesNotification_separateLayout() =
        kosmos.runTest {
            val presetInfo = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo, presetInfo2))
            stubPreset(rightDevice, listOf(presetInfo))
            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)

            presetController.stub { on { getActivePreset(leftDevice) } doReturn 2 }

            underTest.onPresetChangedFromRemote(leftDevice, 2)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)
            val expectedFeedback =
                context.getString(
                    R.string.accessibility_hearing_device_preset_left_feedback,
                    "Preset 2",
                )
            verifyNotificationText(notification, expectedFeedback)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onPresetInfoChangedFromRemote_updatesNotification() =
        kosmos.runTest {
            val presetInfo = createPresetInfo(1, "Preset Old Name")
            stubPreset(leftDevice, listOf(presetInfo))
            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)

            val presetInfoRenamed = createPresetInfo(1, "Preset New Name")
            stubPreset(leftDevice, listOf(presetInfoRenamed))

            underTest.onPresetInfoChangedFromRemote(leftDevice, listOf(presetInfoRenamed))
            advanceToRefresh()

            // Simulate user clicking next preset button. Should display the new renamed preset.
            // The new name won't show if we only get the info changed from remote because the
            // active preset is not changed.
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getPresetNextIntent())
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)
            val expectedFeedback =
                context.getString(
                    R.string.accessibility_hearing_device_preset_change_feedback,
                    "Preset New Name",
                )
            verifyNotificationText(notification, expectedFeedback)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsAmbientOnly_showAmbientButtons() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(true)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(2)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_down))
            assertThat(notification.actions[0].getIcon().getResId()).isEqualTo(R.drawable.ic_remove)
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_up))
            assertThat(notification.actions[1].getIcon().getResId()).isEqualTo(R.drawable.ic_add)
        }

    @Test
    @EnableFlags(
        Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION,
        android.app.Flags.FLAG_API_NOTIFICATION_ACTION_CUSTOM,
        android.app.Flags.FLAG_OPT_IN_RICH_ONGOING,
    )
    fun updateNotification_supportsPresetAndAmbient_showPrestAndAmbientButtons() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(3)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_preset_change))
            assertThat(notification.actions[0].getStyleHint())
                .isEqualTo(Notification.Action.STYLE_ICON_ONLY)
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_down))
            assertThat(notification.actions[1].getStyleHint())
                .isEqualTo(Notification.Action.STYLE_ICON_ONLY)
            assertThat(notification.actions[2].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_up))
            assertThat(notification.actions[2].getStyleHint())
                .isEqualTo(Notification.Action.STYLE_ICON_ONLY)
        }

    @Test
    @EnableFlags(
        Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION,
        android.app.Flags.FLAG_API_NOTIFICATION_ACTION_CUSTOM,
        android.app.Flags.FLAG_OPT_IN_RICH_ONGOING,
    )
    fun updateNotification_supportsPresetAndAmbient_differentPreset_showAmbientButtons() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            val presetInfo1 = createPresetInfo(1, "Preset 1")
            val presetInfo2 = createPresetInfo(2, "Preset 2")
            stubPreset(leftDevice, listOf(presetInfo1))
            stubPreset(rightDevice, listOf(presetInfo1, presetInfo2))

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(2)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_down))
            assertThat(notification.actions[0].getStyleHint())
                .isEqualTo(Notification.Action.STYLE_ICON_ONLY)
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_up))
            assertThat(notification.actions[1].getStyleHint())
                .isEqualTo(Notification.Action.STYLE_ICON_ONLY)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsAmbient_setsProgressBarCorrectly() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 30, 10, 50)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(50)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX)).isEqualTo(100)
            assertThat(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
                .isFalse()
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsPresetOnly_doesNotSetProgressBar() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(false)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(0)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX)).isEqualTo(0)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun ambientAdjustment_clicksAmbientDown_decreasesGainLevelBy5Percent() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 50)
            stubAmbient(rightDevice, 50)
            var mutableVolume = 50
            ambientVolumeController.stub {
                on { getAmbient(leftDevice) } doAnswer { mutableVolume }
                on { setAmbient(eq(leftDevice), any()) } doAnswer
                    { invocation ->
                        mutableVolume = invocation.getArgument(1)
                        null
                    }
            }

            underTest.start()
            runAllReady()

            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientDownIntent())
            advancePastAmbientDebounce()

            // Verify VCP gain is adjusted down by 5% (50 -> 45)
            verify(ambientVolumeController).setAmbient(leftDevice, 45)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun ambientAdjustment_continuousClicksAmbientDown_debouncesAndAppliesFinalValue() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 50)
            stubAmbient(rightDevice, 50)
            var mutableVolume = 50
            ambientVolumeController.stub {
                on { getAmbient(leftDevice) } doAnswer { mutableVolume }
                on { setAmbient(eq(leftDevice), any()) } doAnswer
                    { invocation ->
                        mutableVolume = invocation.getArgument(1)
                        null
                    }
            }

            underTest.start()
            runAllReady()

            // Click 1
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientDownIntent())
            runAllReady() // Process intent, start debounce timer

            // Advance time but less than debounce (300ms)
            advanceTimeBy(100L)
            runAllReady()

            // Click 2 before debounce finishes
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientDownIntent())
            runAllReady() // Cancel previous job, start new one

            // Advance time but less than debounce
            advanceTimeBy(100L)
            runAllReady()

            // Verify no commands sent yet
            verify(ambientVolumeController, never()).setAmbient(eq(leftDevice), anyInt())

            // Advance past debounce
            advancePastAmbientDebounce()

            // Verify setAmbient called only once with final value (50 - 5 - 5 = 40)
            verify(ambientVolumeController, times(1)).setAmbient(leftDevice, 40)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun ambientAdjustment_clicksAmbientDown_showsPercentageFeedbackString() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 50)
            stubAmbient(rightDevice, 50)
            var mutableVolume = 50
            ambientVolumeController.stub {
                on { getAmbient(leftDevice) } doAnswer { mutableVolume }
                on { setAmbient(eq(leftDevice), any()) } doAnswer
                    { invocation ->
                        mutableVolume = invocation.getArgument(1)
                        null
                    }
            }

            underTest.start()
            runAllReady()
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientDownIntent())
            advanceToRefresh()

            val notification = verifyAndCaptureNotification(2)
            verifyNotificationText(notification, "Surrounding volume: 45%")
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun ambientToggle_clicksAmbientToggle_cyclesTargetDeviceSides() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 50)
            stubAmbient(rightDevice, 60)
            val batteryInfo = BatteryLevelsInfo(50, 60, -1, -1)
            leftCachedDevice.stub { on { batteryLevelsInfo } doReturn batteryInfo }

            underTest.start()
            runAllReady()

            // Initial state is LEFT ("Left ear") by default at startup
            var notification = verifyAndCaptureNotification(1)
            verifyAmbientToggle(notification, isLeftSide = true)
            val expectedLeftMessage =
                context.getString(R.string.accessibility_hearing_device_left_battery_level, "50%") +
                    " • " +
                    context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedLeftMessage)

            // Send first toggle intent -> Target cycles to RIGHT ("Right ear")
            val intent = getAmbientToggleIntent()
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, intent)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)
            verifyAmbientToggle(notification, isLeftSide = false)
            val expectedRightMessage =
                context.getString(
                    R.string.accessibility_hearing_device_right_battery_level,
                    "60%",
                ) + " • " + context.getString(R.string.quick_settings_bluetooth_device_connected)
            verifyNotificationText(notification, expectedRightMessage)

            // Send second toggle intent -> Target cycles back to LEFT ("Left ear")
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, intent)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(3)
            verifyAmbientToggle(notification, isLeftSide = true)
            verifyNotificationText(notification, expectedLeftMessage)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onAmbientChangedFromRemote_updatesNotification_separateLayout() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 30)
            stubAmbient(rightDevice, 40)

            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)

            stubAmbient(leftDevice, 50)
            underTest.onAmbientChanged(leftDevice, 50)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)

            val expectedFeedback =
                context.getString(R.string.accessibility_hearing_device_ambient_left_feedback, 50)
            verifyNotificationText(notification, expectedFeedback)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onAmbientChangedFromRemote_updatesNotification_unifiedLayout() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, 30)
            stubAmbient(rightDevice, 30)

            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)

            stubAmbient(leftDevice, 50)
            underTest.onAmbientChanged(leftDevice, 50)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)

            val expectedFeedback =
                context.getString(R.string.accessibility_hearing_device_ambient_change_feedback, 50)
            verifyNotificationText(notification, expectedFeedback)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun deviceConnected_ambientNotAvailable_vcpCallbackNotRegistered() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(false)

            underTest.start()
            runAllReady()

            verify(ambientVolumeController, never()).registerCallback(any(), any())
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun deviceConnected_ambientAvailableLater_vcpCallbackRegistered() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(false)

            underTest.start()
            runAllReady()

            verify(ambientVolumeController, never()).registerCallback(any(), any())

            stubAmbientSupported(true)
            underTest.onDeviceAttributesChanged()
            runAllReady()

            verify(ambientVolumeController).registerCallback(eq(fakeExecutor), eq(leftDevice))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun deviceConnected_ambientAvailable_multipleAttributeChanges_vcpCallbackRegisteredOnce() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(true)

            underTest.start()
            runAllReady()

            verify(ambientVolumeController, times(1))
                .registerCallback(eq(fakeExecutor), eq(leftDevice))

            underTest.onDeviceAttributesChanged()
            runAllReady()

            verify(ambientVolumeController, times(1))
                .registerCallback(eq(fakeExecutor), eq(leftDevice))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun deviceDisconnected_vcpCallbackUnregistered() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(true)

            underTest.start()
            runAllReady()

            verify(ambientVolumeController).registerCallback(eq(fakeExecutor), eq(leftDevice))

            bluetoothRepository.setConnectedDevices(emptyList())
            runAllReady()

            verify(ambientVolumeController).unregisterCallback(eq(leftDevice))
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_supportsAmbient_deviceMuted_setsProgressBarToZero() =
        kosmos.runTest {
            stubPresetSupported(true)
            stubAmbientSupported(true)
            stubAmbient(
                leftDevice,
                ambient = 30,
                ambientMin = 10,
                ambientMax = 50,
                mute = AudioInputControl.MUTE_MUTED,
            )

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(0)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun ambientAdjustment_clicksAmbientUp_deviceMuted_unmutesAndAdjustsAfterDelay() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, ambient = 50, mute = AudioInputControl.MUTE_MUTED)
            stubAmbient(rightDevice, ambient = 50, mute = AudioInputControl.MUTE_MUTED)
            var mutableVolume = 50
            ambientVolumeController.stub {
                on { getAmbient(leftDevice) } doAnswer { mutableVolume }
                on { setAmbient(eq(leftDevice), any()) } doAnswer
                    { invocation ->
                        mutableVolume = invocation.getArgument(1)
                        null
                    }
            }

            underTest.start()
            runAllReady()

            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientUpIntent())
            runAllReady()

            // Due to debounce, commands are not sent yet
            verify(ambientVolumeController, never()).setMuted(leftDevice, false)

            advancePastAmbientDebounce()

            verify(ambientVolumeController).setMuted(leftDevice, false)
            verify(ambientVolumeController, never()).setAmbient(eq(leftDevice), anyInt())

            advancePastBtCommandDelay()

            verify(ambientVolumeController).setAmbient(leftDevice, 55)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun onMuteChangedFromRemote_updatesNotification() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, ambient = 30)

            underTest.start()
            runAllReady()

            var notification = verifyAndCaptureNotification(1)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(30)

            stubAmbient(leftDevice, ambient = 30, mute = AudioInputControl.MUTE_MUTED)

            underTest.onMuteChanged(leftDevice, AudioInputControl.MUTE_MUTED)
            advanceToRefresh()

            notification = verifyAndCaptureNotification(2)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(0)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun deviceReconnects_clearsLocalCaches_displaysNewRemoteValues() =
        kosmos.runTest {
            stubAmbientSupported(true)
            stubAmbient(leftDevice, ambient = 50)

            underTest.start()
            runAllReady()

            // 1. Initial notification shows 50%
            var notification = verifyAndCaptureNotification(1)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(50)

            // 2. Adjust volume to 55% (caches 55 locally)
            broadcastDispatcher.sendIntentToMatchingReceiversOnly(context, getAmbientUpIntent())
            runAllReady()
            advancePastAmbientDebounce()

            // 3. Disconnect device -> clearTrackedDevices() is called
            bluetoothRepository.setConnectedDevices(emptyList())
            runAllReady()

            // 4. Reconnect the same device, but remote now reports volume = 30%
            stubAmbient(leftDevice, ambient = 30)
            bluetoothRepository.setConnectedDevices(listOf(leftCachedDevice))
            runAllReady()

            // 5. The new notification should show 30% (proving the cached 55% was cleared)
            notification = verifyAndCaptureNotification(3)
            assertThat(notification.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(30)
        }

    @Test
    @EnableFlags(Flags.FLAG_HEARING_DEVICE_CONTROL_NOTIFICATION)
    fun updateNotification_binaural_differentMuteStates_showsAmbientToggleButton() =
        kosmos.runTest {
            stubPresetSupported(false)
            stubAmbientSupported(true)
            stubAmbient(leftDevice, ambient = 50, mute = AudioInputControl.MUTE_NOT_MUTED)
            stubAmbient(rightDevice, ambient = 50, mute = AudioInputControl.MUTE_MUTED)

            underTest.start()
            runAllReady()

            val notification = verifyAndCaptureNotification()
            assertThat(notification.actions).hasLength(3)
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_left))
            assertThat(notification.actions[1].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_down))
            assertThat(notification.actions[2].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_up))
        }

    private fun getDismissIntent(): Intent {
        return Intent("com.android.systemui.accessibility.hearingaid.DISMISS_NOTIFICATION").apply {
            putExtra("device_address", TEST_DEVICE_ADDRESS)
        }
    }

    private fun getPresetNextIntent(): Intent {
        return Intent("com.android.systemui.accessibility.hearingaid.notification.PRESET_NEXT")
            .apply { putExtra("device_address", TEST_DEVICE_ADDRESS) }
    }

    private fun getAmbientDownIntent(): Intent {
        return Intent("com.android.systemui.accessibility.hearingaid.notification.AMBIENT_DOWN")
            .apply { putExtra("device_address", TEST_DEVICE_ADDRESS) }
    }

    private fun getAmbientUpIntent(): Intent {
        return Intent("com.android.systemui.accessibility.hearingaid.notification.AMBIENT_UP")
            .apply { putExtra("device_address", TEST_DEVICE_ADDRESS) }
    }

    private fun getAmbientToggleIntent(): Intent {
        return Intent("com.android.systemui.accessibility.hearingaid.notification.AMBIENT_TOGGLE")
            .apply { putExtra("device_address", TEST_DEVICE_ADDRESS) }
    }

    private fun createPresetInfo(presetIndex: Int, presetName: String): BluetoothHapPresetInfo {
        return mock {
            on { index } doReturn presetIndex
            on { name } doReturn presetName
            on { isAvailable } doReturn true
        }
    }

    private fun stubPreset(
        device: BluetoothDevice,
        presets: List<BluetoothHapPresetInfo> = emptyList(),
        activeIndex: Int = 1,
        supportsSync: Boolean = true,
        connectionStatus: Int = BluetoothProfile.STATE_CONNECTED,
    ) {
        hapProfile.stub {
            on { getAllPresetInfo(device) } doReturn presets
            on { getActivePresetIndex(device) } doReturn activeIndex
            on { getConnectionStatus(device) } doReturn connectionStatus
        }
        presetController.stub {
            on { getPresetInfos(device) } doReturn presets
            on { getActivePreset(device) } doReturn activeIndex
            on { supportsSynchronizedPresets(device) } doReturn supportsSync
            on { getHapGroupId(device) } doReturn TEST_GROUP_ID
            on { isConnectedToHap(device) } doReturn
                (connectionStatus == BluetoothProfile.STATE_CONNECTED)
        }
    }

    private fun stubPresetSupported(supported: Boolean) {
        presetController.stub { on { isConnectedToHap(any()) } doReturn supported }
    }

    private fun stubAmbient(
        device: BluetoothDevice,
        ambient: Int,
        ambientMin: Int = 0,
        ambientMax: Int = 100,
        mute: Int = AudioInputControl.MUTE_NOT_MUTED,
    ) {
        ambientVolumeController.stub {
            on { getAmbientMin(device) } doReturn ambientMin
            on { getAmbientMax(device) } doReturn ambientMax
            on { getAmbient(device) } doReturn ambient
            on { getMute(device) } doReturn mute
        }
    }

    private fun stubAmbientSupported(supported: Boolean) {
        ambientVolumeController.stub { on { isAmbientControlAvailable(any()) } doReturn supported }
    }

    private fun verifyAndCaptureNotification(expectedCount: Int = 1): Notification {
        val notificationCaptor = argumentCaptor<Notification>()
        verify(notificationManager, times(expectedCount))
            .notify(anyString(), anyInt(), notificationCaptor.capture())
        return notificationCaptor.allValues.last()
    }

    private fun verifyAmbientToggle(notification: Notification, isLeftSide: Boolean) {
        if (isLeftSide) {
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_left))
            assertThat(notification.actions[0].getIcon().getResId())
                .isEqualTo(R.drawable.ic_hearing_aid)
        } else {
            assertThat(notification.actions[0].title.toString())
                .isEqualTo(context.getString(R.string.accessibility_hearing_device_ambient_right))
            assertThat(notification.actions[0].getIcon().getResId())
                .isEqualTo(R.drawable.ic_hearing_aid_right)
        }
    }

    private fun verifyNotificationText(notification: Notification, text: String) {
        assertThat(notification.extras.getString(Notification.EXTRA_TEXT)).isEqualTo(text)
    }

    private fun Kosmos.runAllReady() {
        runCurrent()
        fakeExecutor.runAllReady()
    }

    private fun Kosmos.advanceToRefresh() {
        runAllReady()
        advanceTimeBy(TEST_REFRESH_DELAY_MS)
        runAllReady()
    }

    private fun Kosmos.advancePastAmbientDebounce() {
        advanceTimeBy(HearingDeviceNotificationStartable.AMBIENT_ADJUST_DEBOUNCE_MS)
        runAllReady()
    }

    private fun Kosmos.advancePastPresetDebounce() {
        advanceTimeBy(HearingDeviceNotificationStartable.PRESET_ADJUST_DEBOUNCE_MS)
        runAllReady()
    }

    private fun Kosmos.advancePastBtCommandDelay() {
        advanceTimeBy(HearingDeviceNotificationStartable.BT_COMMAND_DELAY_MS)
        runAllReady()
    }

    companion object {
        private const val TEST_DEVICE_NAME = "test_device_name"
        private const val TEST_DEVICE_ADDRESS = "AA:BB:CC:DD:EE:FF"
        private const val TEST_MEMBER_DEVICE_NAME = "test_member_device_name"
        private const val TEST_MEMBER_DEVICE_ADDRESS = "AA:BB:CC:DD:EE:GG"
        private const val TEST_GROUP_ID = 10
        private const val TEST_REFRESH_DELAY_MS = 500L
    }
}
