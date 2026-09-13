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

package com.android.server.audio

import android.content.AttributionSource
import android.bluetooth.BluetoothDevice
import android.media.AudioDeviceAttributes.ROLE_OUTPUT
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioManager.MODE_IN_COMMUNICATION
import android.media.AudioManager.MODE_NORMAL
import android.media.AudioManager.MODE_RINGTONE
import android.media.AudioModeSession.ROUTING_RESULT_FAILED
import android.media.AudioModeSession.ROUTING_RESULT_PREEMPTED
import android.media.AudioModeSession.ROUTING_RESULT_SUCCESSFUL
import android.media.audio.AudioModeSessionRequest
import android.media.audio.DeviceIdentity
import android.media.audio.IAudioModeSession.Route
import android.media.audio.IAudioModeSessionCallback
import android.os.IBinder
import android.os.RemoteException
import android.platform.test.annotations.Presubmit
import android.platform.test.ravenwood.RavenwoodRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Optional
import java.util.concurrent.CompletableFuture
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@Presubmit
@RunWith(AndroidJUnit4::class)
class AudioModeSessionTest {

    @get:Rule val mRavenwood = RavenwoodRule()

    // Standard mock routes
    private val mSpeaker: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, ""), null)
    private val mEarpiece: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, ""), null)
    private val mWiredHeadset: Route =
        Route(
            DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_WIRED_HEADSET, "headset_address"),
            null,
        )
    private val mScoHeadset: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "sco_address"), null)
    private val mUsbHeadset: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_USB_HEADSET, "usb_address"), null)
    private val mBleHeadset: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_BLE_HEADSET, "ble_address"), null)
    private val mHearingAid: Route =
        Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_HEARING_AID, "ha_address"), null)

    private val mAttributionSource = AttributionSource(1000, 1234, "com.test", null)
    private val mAudioService: AudioService = mock {
        on { requestAudioFocusForModeSession(any(), any(), any(), anyInt(), any()) } doReturn
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        on { setModeForSession(anyInt(), any(), any()) } doReturn
            CompletableFuture.completedFuture(null)
    }
    private val mCallbackBinder: IBinder = mock()
    private val mCallback: IAudioModeSessionCallback = mock {
        on { asBinder() } doReturn mCallbackBinder
    }
    private val mDeviceBroker: AudioDeviceBroker = mock {
        on { isRouteEligibleForMode(any(), any()) } doReturn true
    }

    private fun createDefaultRequest() =
        AudioModeSessionRequest().apply {
            attributionSource = mAttributionSource.asState()
            mode = MODE_IN_COMMUNICATION
            isDisplayActiveUseCase = false
            noFocusModes = intArrayOf()
        }

    private fun AudioModeSession.onRequestFulfilled(
        reqId: Int,
        success: Boolean,
        appliedRoute: Route?
    ) {
        this.onRequestFulfilled(reqId, success, Optional.ofNullable(appliedRoute))
    }

    private fun initSessionSynchronously(
        session: AudioModeSession,
        routes: List<Route> = emptyList(),
        autoFulfill: Boolean = true
    ): AudioModeSession.SessionDeviceRequest? {
        session.initializeState(routes)
        val requestOpt = session.serverResume()
        if (requestOpt.isPresent) {
            val request = requestOpt.get()
            val initialRoute = request.route
            mDeviceBroker.setCommunicationDeviceForSession(request)
            if (autoFulfill) {
                session.onRequestFulfilled(request.requestId, true, initialRoute)
            }
            return request
        }
        return null
    }

    private fun createSession(
        request: AudioModeSessionRequest = createDefaultRequest()
    ): AudioModeSession {
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        initSessionSynchronously(session)
        return session
    }

    private fun createSessionWithDevices(
        routes: List<Route>,
        request: AudioModeSessionRequest = createDefaultRequest(),
        autoFulfill: Boolean = true,
    ): AudioModeSession {
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        initSessionSynchronously(session, routes, autoFulfill)
        return session
    }

    private fun verifySetCommDevice(
        route: Route?,
        requestId: Int? = null,
        never: Boolean = false,
    ): Int {
        val mode = if (never) never() else atLeastOnce()
        val captor = argumentCaptor<AudioModeSession.SessionDeviceRequest>()
        verify(mDeviceBroker, mode).setCommunicationDeviceForSession(captor.capture())
        if (!never) {
            val info = captor.lastValue
            if (route != null) {
                assertThat(info.route).isEqualTo(route)
            }
            if (requestId != null) {
                assertThat(info.requestId).isEqualTo(requestId)
            }
            return info.requestId
        }
        return -1
    }

    @Test
    fun createSession_initializesState() {
        val request = createDefaultRequest()
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        session.initializeState(emptyList())

        verify(mAudioService, never()).requestAudioFocusForModeSession(any(), any(), any(), any(), any())
        verify(mAudioService, never()).setModeForSession(any(), any(), any())

        session.serverResume()

        val inOrderService = inOrder(mAudioService)
        inOrderService
            .verify(mAudioService)
            .requestAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
                any(),
            )
        inOrderService
            .verify(mAudioService)
            .setModeForSession(eq(MODE_IN_COMMUNICATION), eq(mCallbackBinder), any())
    }

    @Test
    fun setModeBeforeServerResume_appliesModeAndFocusOnResume() {
        val request =
            createDefaultRequest().apply {
                mode = MODE_IN_COMMUNICATION
                noFocusModes = intArrayOf(MODE_NORMAL)
            }
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        session.initializeState(emptyList())

        session.setMode(MODE_NORMAL)

        verify(mAudioService, never()).requestAudioFocusForModeSession(any(), any(), any(), any(), any())
        verify(mAudioService, never()).setModeForSession(any(), any(), any())

        session.serverResume()

        verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        verify(mAudioService, never()).requestAudioFocusForModeSession(any(), any(), any(), any(), any())
    }

    @Test
    fun setModeBeforeInitializeState_appliesModeAndFocusOnResume() {
        val request =
            createDefaultRequest().apply {
                mode = MODE_IN_COMMUNICATION
                noFocusModes = intArrayOf(MODE_NORMAL)
            }
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })

        session.setMode(MODE_NORMAL)

        session.initializeState(emptyList())

        verify(mAudioService, never()).requestAudioFocusForModeSession(any(), any(), any(), any(), any())
        verify(mAudioService, never()).setModeForSession(any(), any(), any())

        session.serverResume()

        verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        verify(mAudioService, never()).requestAudioFocusForModeSession(any(), any(), any(), any(), any())
    }

    @Test
    fun createSession_noFocusMode_neverGainsFocus() {
        val request =
            createDefaultRequest().apply { noFocusModes = intArrayOf(MODE_IN_COMMUNICATION) }

        createSession(request)

        verify(mAudioService, never())
            .requestAudioFocusForModeSession(any(), any(), any(), any(), any())
    }

    @Test
    fun close_cleansUp() {
        val session = createSession()
        session.close()
        verify(mDeviceBroker).removeAudioModeSession(session)
        verify(mCallback).onClosed()
        val inOrderService = inOrder(mAudioService)
        inOrderService.verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        inOrderService
            .verify(mAudioService)
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
    }

    @Test
    fun close_withLeAudio_delaysAudioFocusAbandonmentUntilVolumeApplied() {
        whenever(mDeviceBroker.isBluetoothLeAudioActive()).thenReturn(true)
        val session = createSessionWithDevices(listOf(mBleHeadset))
        clearInvocations(mAudioService, mDeviceBroker, mCallback)

        session.close()

        verify(mDeviceBroker).removeAudioModeSession(session)
        verify(mDeviceBroker).postModeSessionCloseTimeout(eq(session), eq(3000))
        verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        // Audio focus and onClosed should NOT be called synchronously
        verify(mAudioService, never())
            .abandonAudioFocusForModeSession(any(), any(), any(), any())
        verify(mCallback, never()).onClosed()

        // Volume applied callback arrives from BT stack via finalizeClose
        session.finalizeClose()

        verify(mCallback).onClosed()
        verify(mAudioService)
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
    }

    @Test
    fun close_withLeAudio_timeoutAbandonsFocus() {
        whenever(mDeviceBroker.isBluetoothLeAudioActive()).thenReturn(true)
        val session = createSessionWithDevices(listOf(mBleHeadset))
        clearInvocations(mAudioService, mDeviceBroker, mCallback)

        session.close()

        verify(mDeviceBroker).postModeSessionCloseTimeout(eq(session), eq(3000))
        verify(mAudioService, never())
            .abandonAudioFocusForModeSession(any(), any(), any(), any())
        verify(mCallback, never()).onClosed()

        // 3s timeout fires on broker handler
        session.finalizeClose()

        verify(mCallback).onClosed()
        verify(mAudioService)
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
    }

    @Test
    fun close_withLeAudio_duplicateFinalizeCalls_idempotent() {
        whenever(mDeviceBroker.isBluetoothLeAudioActive()).thenReturn(true)
        val session = createSessionWithDevices(listOf(mBleHeadset))
        clearInvocations(mAudioService, mDeviceBroker, mCallback)

        session.close()

        // Coordinated set: first callback arrives
        session.finalizeClose()
        // Coordinated set: second callback arrives
        session.finalizeClose()
        // Timeout fires afterwards
        session.finalizeClose()

        verify(mCallback, times(1)).onClosed()
        verify(mAudioService, times(1))
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
    }

    @Test
    fun matchesLeAudioDevice_matchingAddress_returnsTrue() {
        val session = createSessionWithDevices(listOf(mBleHeadset))
        val matchingDevice: BluetoothDevice = mock {
            on { address } doReturn "ble_address"
        }
        assertThat(session.matchesLeAudioDevice(matchingDevice)).isTrue()
    }

    @Test
    fun matchesLeAudioDevice_mismatchedAddress_returnsFalse() {
        val session = createSessionWithDevices(listOf(mBleHeadset))
        val otherDevice: BluetoothDevice = mock {
            on { address } doReturn "other_address"
        }
        assertThat(session.matchesLeAudioDevice(otherDevice)).isFalse()
    }

    @Test
    fun matchesLeAudioDevice_nullDevice_returnsFalse() {
        val session = createSessionWithDevices(listOf(mBleHeadset))
        assertThat(session.matchesLeAudioDevice(null)).isFalse()
    }

    @Test
    fun matchesLeAudioDevice_nonLeRoute_returnsFalse() {
        whenever(mDeviceBroker.isBluetoothLeAudioActive()).thenReturn(true)
        val session = createSessionWithDevices(listOf(mSpeaker))
        val device: BluetoothDevice = mock {
            on { address } doReturn "speaker_address"
        }
        assertThat(session.matchesLeAudioDevice(device)).isFalse()
    }

    @Test
    fun setMode_updatesService() {
        val session = createSession()
        session.setMode(MODE_RINGTONE)
        verify(mAudioService).setModeForSession(eq(MODE_RINGTONE), eq(mCallbackBinder), any())
    }

    @Test
    fun setMode_filtersAvailableRoutes() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        clearInvocations(mCallback)

        // Mock filter to exclude SCO in RINGTONE mode
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_RINGTONE))

        session.setMode(MODE_RINGTONE)

        val captor = argumentCaptor<List<Route>>()
        verify(mCallback).onAvailableRoutesChanged(captor.capture())
        assertThat(captor.lastValue).containsExactly(mSpeaker)
    }

    @Test
    fun getAvailableRoutes_returnsCurrentFilteredRoutes() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val routes = session.availableRoutes
        assertThat(routes).containsExactly(mSpeaker, mEarpiece).inOrder()
    }

    @Test
    fun setMode_preemptsIneligibleRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))

        val reqId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(reqId, true, mScoHeadset)
        clearInvocations(mCallback, mDeviceBroker)

        // Switch to RINGTONE where SCO is filtered out
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_RINGTONE))

        session.setMode(MODE_RINGTONE)

        verify(mCallback).onExternalRequestedRouteChanged(eq(null), anyInt())
    }

    @Test
    fun setRequestedRoute_rejectsFilteredRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))

        session.setMode(MODE_RINGTONE)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_RINGTONE))
        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))

        val result = session.setRequestedRoute(mScoHeadset)

        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun onAvailableDevicesChanged_routeRevoked_preemptsRequestedRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))

        val reqId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(reqId, true, mScoHeadset)
        clearInvocations(mCallback)

        // Mock filter to exclude SCO (e.g. async IBR policy change)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), anyInt())

        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))

        verify(mCallback).onExternalRequestedRouteChanged(eq(null), anyInt())
    }

    @Test
    fun onAvailableDevicesChanged_ineligibleDevice_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker))

        val reqId = session.setRequestedRoute(mSpeaker)
        session.onRequestFulfilled(reqId, true, mSpeaker)
        clearInvocations(mCallback)

        // Connect SCO headset, but mock filter to exclude SCO (e.g. IBR disabled in RINGTONE mode)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), anyInt())

        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))

        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), anyInt())
    }

    @Test
    fun onAvailableDevicesChanged_disabledCallRoutingDevice_filtersRoute() {
        val session = createSessionWithDevices(listOf(mScoHeadset, mUsbHeadset, mEarpiece))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(
            eq(mScoHeadset), eq(MODE_IN_COMMUNICATION))

        session.onAvailableRoutesChanged(listOf(mScoHeadset, mUsbHeadset, mEarpiece))

        val captor = argumentCaptor<List<Route>>()
        verify(mCallback).onAvailableRoutesChanged(captor.capture())
        assertThat(captor.lastValue).containsExactly(mUsbHeadset, mEarpiece).inOrder()

        val newDefaultReqId = verifySetCommDevice(mUsbHeadset)
        session.onRequestFulfilled(newDefaultReqId, true, mUsbHeadset)
        verify(mCallback).onRoutingResult(
            eq(newDefaultReqId), eq(mUsbHeadset), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_updatesCallback() {
        val session = createSession()
        clearInvocations(mCallback)
        val routes = listOf(mSpeaker)
        session.onAvailableRoutesChanged(routes)

        val captor = argumentCaptor<List<Route>>()
        verify(mCallback).onAvailableRoutesChanged(captor.capture())
        assertThat(captor.firstValue).containsExactly(mSpeaker)
    }

    @Test
    fun setRequestedRoute_success_async() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)
        val routes = listOf(mSpeaker, mEarpiece)
        session.onAvailableRoutesChanged(routes)

        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)

        val requestId = session.setRequestedRoute(mSpeaker)
        assertThat(requestId).isNotEqualTo(0)

        verifySetCommDevice(mSpeaker, requestId)

        session.onRequestFulfilled(requestId, true, mSpeaker)

        verify(mCallback).onRoutingResult(requestId, mSpeaker, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun setRequestedRoute_preempts_pending() {
        val session = createSessionWithDevices(listOf(mSpeaker, mWiredHeadset, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRequestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, speakerRequestId)

        val headsetRequestId = session.setRequestedRoute(mWiredHeadset)

        verify(mCallback).onRoutingResult(speakerRequestId, mSpeaker, ROUTING_RESULT_PREEMPTED)
        verifySetCommDevice(mWiredHeadset, headsetRequestId)

        session.onRequestFulfilled(headsetRequestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, mWiredHeadset, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun overrideRequestedRoute_notifiesAndUpdates() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mWiredHeadset))
        val defaultReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(defaultReqId, true, mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        session.overrideRequestedRoute(Optional.of(mSpeaker))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(mSpeaker), captor.capture())
        val requestId = captor.firstValue

        verifySetCommDevice(mSpeaker, requestId)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        verify(mCallback).onRoutingResult(requestId, mSpeaker, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_removesUnavailableRequestedRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mWiredHeadset, mScoHeadset))
        clearInvocations(mDeviceBroker, mCallback)

        // Request Headset
        val requestId = session.setRequestedRoute(mWiredHeadset)
        assertThat(requestId).isNotEqualTo(0)

        verifySetCommDevice(mWiredHeadset, requestId)

        session.onRequestFulfilled(requestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(requestId, mWiredHeadset, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.lastValue

        // Verify that the requested route is cleared (set to null), so we fall to default
        verifySetCommDevice(mScoHeadset, externalRequestId)

        session.onRequestFulfilled(externalRequestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(externalRequestId, mScoHeadset, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun setClientPaused_true_pauses() {
        val session = createSession()
        val inOrderService = inOrder(mAudioService)
        session.setClientPaused(true)
        inOrderService.verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        verify(mDeviceBroker).pauseAudioModeSession(eq(session), eq(true))
        // TODO(b/539741488): Re-evaluate audio focus management during pause
        verify(mAudioService, never())
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
        verify(mCallback, never()).onPaused()
    }

    @Test
    fun setClientPaused_false_resumes() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback, mAudioService)

        val speakerRequestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, speakerRequestId)
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)
        clearInvocations(mDeviceBroker, mCallback, mAudioService)

        session.setClientPaused(true)
        verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        clearInvocations(mDeviceBroker, mCallback, mAudioService)

        session.setClientPaused(false)
        verify(mDeviceBroker).pauseAudioModeSession(eq(session), eq(false))
        verify(mAudioService).setModeForSession(eq(MODE_IN_COMMUNICATION), eq(mCallbackBinder), any())
        verify(mCallback, never()).onResumed(any())
    }

    @Test
    fun setClientPaused_unpauseWhileServerPaused_doesNotApplyModeUntilServerResume() {
        val session = createSession()
        session.serverPause()
        clearInvocations(mAudioService)

        session.setClientPaused(true)
        verify(mAudioService).setModeForSession(eq(MODE_NORMAL), eq(mCallbackBinder), any())
        clearInvocations(mAudioService)

        session.setClientPaused(false)
        verify(mAudioService, never()).setModeForSession(any(), any(), any())

        session.serverResume()
        verify(mAudioService).setModeForSession(eq(MODE_IN_COMMUNICATION), eq(mCallbackBinder), any())
    }

    @Test
    fun serverPause_releasesControl() {
        val session = createSession()
        session.serverPause()
        verify(mCallback).onPaused()
        verify(mAudioService, never()).setModeForSession(eq(MODE_NORMAL), any(), any())
    }

    @Test
    fun serverResume_restoresControl() {
        val session = createSessionWithDevices(listOf(mSpeaker))
        session.serverPause()
        clearInvocations(mCallback)

        val info = session.serverResume().get()
        val reqId = info.requestId
        session.onRequestFulfilled(reqId, true, mSpeaker)
        val inOrderCallback = inOrder(mCallback)
        inOrderCallback.verify(mCallback).onResumed(eq(reqId))
        inOrderCallback.verify(mCallback).onRoutingResult(eq(reqId), any(), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun pausedSession_stateUpdates_noCallback_untilResume() {
        val session = createSessionWithDevices(listOf(mSpeaker))
        session.serverPause()
        clearInvocations(mCallback)

        session.setRequestedRoute(mSpeaker)
        verify(mCallback, never()).onRoutingResult(any(), any(), any())

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece))
        verify(mCallback, never()).onRoutingResult(any(), any(), any())

        val info = session.serverResume().get()
        val reqId = info.requestId
        session.onRequestFulfilled(reqId, true, mSpeaker)

        val inOrderCallback = inOrder(mCallback)
        inOrderCallback.verify(mCallback).onResumed(eq(reqId))
        inOrderCallback.verify(mCallback).onRoutingResult(eq(reqId), any(), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onCommunicationDeviceChanged_ignores_mismatch() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mCallback)

        // 1. Request A (Speaker) -> generates reqIdA1
        val reqIdA1 = session.setRequestedRoute(mSpeaker)

        // 2. Request B (Earpiece) -> preempts reqIdA1, generates reqIdB
        val reqIdB = session.setRequestedRoute(mEarpiece)

        // 3. Request A again (Speaker) -> preempts reqIdB, generates reqIdA2
        val reqIdA2 = session.setRequestedRoute(mSpeaker)

        clearInvocations(mCallback)

        // 4. Stale completion arrives for FIRST Request A (reqIdA1)
        session.onRequestFulfilled(reqIdA1, true, mSpeaker)

        // Verify SECOND Request A (reqIdA2) is NOT fulfilled by the stale Request A1 callback
        verify(mCallback, never()).onRoutingResult(eq(reqIdA2), any(), any())

        // 5. Valid completion arrives for SECOND Request A (reqIdA2)
        session.onRequestFulfilled(reqIdA2, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(reqIdA2), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun setRequestedRoute_unavailable_doesNotSetDevice() {
        val session = createSessionWithDevices(listOf(mSpeaker))
        clearInvocations(mDeviceBroker, mCallback)

        // Request: Wired Headset (Not available)
        val requestId = session.setRequestedRoute(mWiredHeadset)
        assertThat(requestId).isEqualTo(-1)

        // Should not apply communication device since it's unavailable
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
        // TODO: callback
    }

    @Test
    fun defaultRouting_ScoFailure_fallsBackToEarpiece() {
        val session =
            createSessionWithDevices(
                listOf(mSpeaker, mEarpiece, mScoHeadset),
                autoFulfill = false,
            )
        // Default routing is BT SCO (highest priority)
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Simulate BT SCO routing failure from Broker
        session.onRequestFulfilled(defaultReqId, false, null)

        // Verify callback receives ROUTING_RESULT_FAILED for defaultReqId
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mScoHeadset), eq(ROUTING_RESULT_FAILED))

        // Verify it triggers fallback routing to Earpiece (display active is false)
        val fallbackReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mEarpiece), eq(fallbackReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_displayActive_fallsBackToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mScoHeadset),
            request = request,
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Simulate BT SCO routing failure
        session.onRequestFulfilled(defaultReqId, false, null)

        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mScoHeadset), eq(ROUTING_RESULT_FAILED))

        // Verify fallback routing to Speaker for display active
        val fallbackReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mSpeaker), eq(fallbackReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_displayActive_speakerFails_fallsBackToEarpiece() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mScoHeadset),
            request = request,
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val speakerReqId = verifySetCommDevice(mSpeaker)
        clearInvocations(mDeviceBroker, mCallback)

        // Speaker ALSO fails
        session.onRequestFulfilled(speakerReqId, false, null)

        verify(mCallback)
            .onRoutingResult(eq(speakerReqId), eq(mSpeaker), eq(ROUTING_RESULT_FAILED))

        // Verify fallback routing to Earpiece as secondary choice
        val earpieceReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mEarpiece), eq(earpieceReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_displayActive_speakerAndEarpieceFail_halts() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mScoHeadset),
            request = request,
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val speakerReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(speakerReqId, false, null)

        val earpieceReqId = verifySetCommDevice(mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        // Earpiece ALSO fails (both Speaker and Earpiece failed)
        session.onRequestFulfilled(earpieceReqId, false, null)

        verify(mCallback)
            .onRoutingResult(eq(earpieceReqId), eq(mEarpiece), eq(ROUTING_RESULT_FAILED))

        // Verify NO further preemption occurs and system halts
        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), anyInt())
    }

    @Test
    fun evictRouteIfActive_speaker_displayActive_fallsBackToEarpiece() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece),
            request = request,
            autoFulfill = true
        )
        clearInvocations(mDeviceBroker, mCallback)

        // Evict Speaker route when display is active
        session.evictRouteIfActive(mSpeaker)

        // Verify it falls back to Earpiece
        val fallbackReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mEarpiece), eq(fallbackReqId))
    }

    @Test
    fun evictRouteIfActive_earpiece_displayInactive_fallsBackToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece),
            request = request,
            autoFulfill = true
        )
        clearInvocations(mDeviceBroker, mCallback)

        // Evict Earpiece route when display is inactive
        session.evictRouteIfActive(mEarpiece)

        // Verify it falls back to Speaker
        val fallbackReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mSpeaker), eq(fallbackReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_wiredHeadsetAvailable_fallsBackToWiredHeadset() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset),
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Simulate BT SCO routing failure
        session.onRequestFulfilled(defaultReqId, false, null)

        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mScoHeadset), eq(ROUTING_RESULT_FAILED))

        // Primary fallback must be Wired Headset
        val fallbackReqId = verifySetCommDevice(mWiredHeadset)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mWiredHeadset), eq(fallbackReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_displayActive_wiredHeadsetAvailable_fallsBackToWiredHeadset() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset),
            request = request,
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Simulate BT SCO routing failure during video call
        session.onRequestFulfilled(defaultReqId, false, null)

        // Primary fallback remains Wired Headset even when display is active
        val fallbackReqId = verifySetCommDevice(mWiredHeadset)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mWiredHeadset), eq(fallbackReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_wiredHeadsetFails_fallsBackToEarpiece() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset),
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val wiredReqId = verifySetCommDevice(mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Wired Headset also fails
        session.onRequestFulfilled(wiredReqId, false, null)

        // Secondary fallback is Earpiece
        val earpieceReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mEarpiece), eq(earpieceReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_wiredHeadsetAndEarpieceFail_halts() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset),
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val wiredReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(wiredReqId, false, null)

        val earpieceReqId = verifySetCommDevice(mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        // Earpiece also fails -> halt
        session.onRequestFulfilled(earpieceReqId, false, null)

        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), anyInt())
    }

    @Test
    fun defaultRouting_ScoFailure_noEarpiece_wiredHeadsetFails_fallsBackToSpeaker() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mWiredHeadset, mScoHeadset),
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val wiredReqId = verifySetCommDevice(mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Wired Headset fails on an earpiece-less device
        session.onRequestFulfilled(wiredReqId, false, null)

        // Secondary fallback must resolve to Speaker
        val speakerReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mSpeaker), eq(speakerReqId))
    }

    @Test
    fun defaultRouting_ScoFailure_displayActive_wiredHeadsetFails_fallsBackToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset),
            request = request,
            autoFulfill = false
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, false, null)

        val wiredReqId = verifySetCommDevice(mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Wired Headset fails during video call
        session.onRequestFulfilled(wiredReqId, false, null)

        // Secondary fallback during video call must be Speaker (not Earpiece)
        val speakerReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(mSpeaker), eq(speakerReqId))
    }

    @Test
    fun evictRouteIfActive_scoActive_wiredHeadsetAvailable_preemptsToWiredHeadset() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset, mScoHeadset)
        )
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        session.evictRouteIfActive(mScoHeadset)

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(mWiredHeadset), captor.capture())
        verifySetCommDevice(mWiredHeadset, captor.firstValue)
    }

    @Test
    fun evictRouteIfActive_wiredHeadsetActive_preemptsToEarpiece() {
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece, mWiredHeadset)
        )
        val defaultReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(defaultReqId, true, mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        session.evictRouteIfActive(mWiredHeadset)

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(mEarpiece), captor.capture())
        verifySetCommDevice(mEarpiece, captor.firstValue)
    }

    @Test
    fun setMode_focusMode_requestFocus() {
        // Use a session that starts in a NO_FOCUS mode
        val request =
            createDefaultRequest().apply {
                mode = MODE_NORMAL
                noFocusModes = intArrayOf(MODE_NORMAL)
            }
        val session = createSession(request)

        // Should NOT have requested focus initially
        verify(mAudioService, never())
            .requestAudioFocusForModeSession(any(), any(), any(), any(), any())

        // Switch to IN_COMMUNICATION (should acquire focus)
        session.setMode(MODE_IN_COMMUNICATION)
        verify(mAudioService)
            .requestAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
                any(),
            )
    }

    @Test
    fun setMode_noFocusMode_abandonsFocus() {
        // Start in IN_COMMUNICATION (default, gains focus)
        val request = createDefaultRequest().apply { noFocusModes = intArrayOf(MODE_NORMAL) }
        val session = createSession(request)
        val inOrderService = inOrder(mAudioService)
        inOrderService
            .verify(mAudioService)
            .requestAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
                any(),
            )

        // Switch to NORMAL (configured as no-focus)
        session.setMode(MODE_NORMAL)
        inOrderService
            .verify(mAudioService)
            .abandonAudioFocusForModeSession(
                eq(mAttributionSource),
                eq(mCallbackBinder),
                any(),
                any(),
            )
    }

    @Test
    fun defaultRouting_equalPriority_ScoAndLe_ScoLast() {
        val session = createSession()
        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mBleHeadset, mScoHeadset))
        verifySetCommDevice(mScoHeadset)
    }

    @Test
    fun defaultRouting_equalPriority_ScoAndLe_LeLast() {
        val session = createSession()
        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mScoHeadset, mBleHeadset))
        verifySetCommDevice(mBleHeadset)
    }

    @Test
    fun defaultRouting_prioritization_Le() {
        val session = createSession()

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset, mBleHeadset))

        verifySetCommDevice(mBleHeadset)
    }

    @Test
    fun defaultRouting_prioritization_Wired() {
        val session = createSession()

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset))

        verifySetCommDevice(mWiredHeadset)
    }

    @Test
    fun defaultRouting_prioritization_HearingAid() {
        val session = createSession()

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mHearingAid))

        verifySetCommDevice(mHearingAid)
    }

    @Test
    fun defaultRouting_preferredDeviceOverride() {
        val customDeviceBroker: AudioDeviceBroker = mock {
            on { preferredCommunicationRoute } doReturn Optional.of(mSpeaker)
            on { isRouteEligibleForMode(any(), any()) } doReturn true
        }
        val session =
            AudioModeSession(
                mAudioService,
                customDeviceBroker,
                createDefaultRequest(),
                mCallback,
                { it.run() },
            )
        initSessionSynchronously(session)

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mHearingAid))

        // speaker is prioritized by the external pref
        val captor = argumentCaptor<AudioModeSession.SessionDeviceRequest>()
        verify(customDeviceBroker)
            .setCommunicationDeviceForSession(captor.capture())
        assertThat(captor.lastValue.route).isEqualTo(mSpeaker)

        // Add SCO headset (priority 30). It should beat the external preference
        session.onAvailableRoutesChanged(listOf(mScoHeadset, mHearingAid, mWiredHeadset))
        verify(customDeviceBroker, times(2))
            .setCommunicationDeviceForSession(captor.capture())
        assertThat(captor.lastValue.route).isEqualTo(mScoHeadset)
    }

    @Test
    fun createSession_displayActive_defaultsToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSession(request)

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(defaultReqId, true, mSpeaker)

        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun createSession_displayInactive_defaultsToEarpiece() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)

        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mEarpiece), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun createSession_displayInactive_noEarpiece_defaultsToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        // Display inactive prefers earpiece, but we only have speaker available.
        session.onAvailableRoutesChanged(listOf(mSpeaker))
        verifySetCommDevice(mSpeaker)
    }

    @Test
    fun setDisplayActiveUseCase_updatesDefaultRouteAndDispatchesResult() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        // Default is Earpiece
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mEarpiece), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Set display active to true, should switch to Speaker
        session.setDisplayActiveUseCase(true)
        val newDefaultReqId = verifySetCommDevice(mSpeaker)

        // Simulate broker confirming the device
        session.onRequestFulfilled(newDefaultReqId, true, mSpeaker)

        verify(mCallback)
            .onRoutingResult(eq(newDefaultReqId), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun overrideRequestedRoute_empty_appliesDefaultRouting() {
        val session =
            createSessionWithDevices(listOf(mBleHeadset, mScoHeadset, mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val requestId = session.setRequestedRoute(mBleHeadset)
        verifySetCommDevice(mBleHeadset, requestId)
        session.onRequestFulfilled(requestId, true, mBleHeadset)

        verify(mCallback)
            .onRoutingResult(eq(requestId), eq(mBleHeadset), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        session.overrideRequestedRoute(Optional.empty())

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mScoHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mScoHeadset)

        verify(mCallback)
            .onRoutingResult(eq(externalRequestId), eq(mScoHeadset), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun defaultRoutePending_preemptedBySetRequestedRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        // Start the default routing
        session.onAvailableRoutesChanged(listOf(mEarpiece, mSpeaker))
        val earpieceReqId = verifySetCommDevice(mEarpiece)

        // Before onRequestFulfilled, client requests speaker
        val speakerRequestId = session.setRequestedRoute(mSpeaker)

        verify(mCallback)
            .onRoutingResult(eq(earpieceReqId), eq(mEarpiece), eq(ROUTING_RESULT_PREEMPTED))
        verifySetCommDevice(mSpeaker, speakerRequestId)

        // Success callback for the explicit request
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerRequestId), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_higherPriorityDeviceAvailable_updatesDefaultRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSession(request)

        // Start with speaker
        session.onAvailableRoutesChanged(listOf(mSpeaker))
        val speakerReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(speakerReqId, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerReqId), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Connect SCO
        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))
        val scoReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(scoReqId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(eq(scoReqId), eq(mScoHeadset), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_activeDeviceUnavailable_updatesDefaultRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }

        // Start with speaker and SCO
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(mScoHeadset), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Disconnect SCO
        session.onAvailableRoutesChanged(listOf(mSpeaker))
        val speakerReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(speakerReqId, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerReqId), eq(mSpeaker), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_newHigherPriorityDeviceConnected_preemptsClientRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRequestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, speakerRequestId)
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)
        verify(mCallback).onRoutingResult(speakerRequestId, mSpeaker, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableRoutesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mWiredHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mWiredHeadset)
        verify(mCallback)
            .onRoutingResult(externalRequestId, mWiredHeadset, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_newEqualPriorityDeviceConnected_preemptsClientRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mUsbHeadset))
        val defaultReqId = verifySetCommDevice(mUsbHeadset)
        session.onRequestFulfilled(defaultReqId, true, mUsbHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val headsetRequestId = session.setRequestedRoute(mUsbHeadset)
        verifySetCommDevice(mUsbHeadset, headsetRequestId)
        session.onRequestFulfilled(headsetRequestId, true, mUsbHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, mUsbHeadset, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableRoutesChanged(listOf(mSpeaker, mUsbHeadset, mWiredHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mWiredHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mWiredHeadset)
        verify(mCallback)
            .onRoutingResult(externalRequestId, mWiredHeadset, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_newLowerPriorityDeviceConnected_doesNotPreemptClientRoute() {
        val session = createSessionWithDevices(listOf(mWiredHeadset))
        val defaultReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(defaultReqId, true, mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val headsetRequestId = session.setRequestedRoute(mWiredHeadset)
        verifySetCommDevice(mWiredHeadset, headsetRequestId)
        session.onRequestFulfilled(headsetRequestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, mWiredHeadset, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableRoutesChanged(listOf(mWiredHeadset, mSpeaker))

        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun onAvailableDevicesChanged_unrelatedDeviceChanges_doesNotPreemptClientRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRequestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, speakerRequestId)
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)

        clearInvocations(mDeviceBroker, mCallback)
        val mHdmi =
            Route(DeviceIdentity(ROLE_OUTPUT, AudioDeviceInfo.TYPE_HDMI, "hdmi_address"), null)
        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset, mHdmi))

        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun evictRouteIfActive_earpieceAvailable_preemptsToEarpiece() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val requestId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, mScoHeadset, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mCallback)

        // Evict SCO route
        session.evictRouteIfActive(mScoHeadset)

        // Should dispatch external requested route changed to Earpiece
        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(mEarpiece), captor.capture())
        val extReqId = captor.firstValue
        verifySetCommDevice(mEarpiece, extReqId)
    }

    @Test
    fun evictRouteIfActive_onlySpeakerAvailable_preemptsToSpeaker() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val requestId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, mScoHeadset, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mCallback)

        // Evict SCO route
        session.evictRouteIfActive(mScoHeadset)

        // Should dispatch external requested route changed to Speaker (since Earpiece is not
        // available)
        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(mSpeaker), captor.capture())
        val extReqId = captor.firstValue
        verifySetCommDevice(mSpeaker, extReqId)
    }

    @Test
    fun evictRouteIfActive_notCurrentRoute_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request Speaker explicitly (SCO is NOT the winning route, Speaker is)
        val requestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, requestId)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        clearInvocations(mDeviceBroker, mCallback)

        // Try to evict SCO route
        session.evictRouteIfActive(mScoHeadset)

        // Should NOT dispatch callback
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun evictRouteIfActive_mismatchedAddress_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val requestId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, mScoHeadset, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mDeviceBroker, mCallback)

        // Try to evict SCO with a different address
        val otherScoRoute =
            Route(
                DeviceIdentity(
                    ROLE_OUTPUT,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    "other_sco_address",
                ),
                null,
            )
        session.evictRouteIfActive(otherScoRoute)

        // Should NOT dispatch callback
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun setRequestedRoute_whilePaused_returnsError() {
        val session = createSession()
        clearInvocations(mDeviceBroker)
        session.setClientPaused(true)

        val requestId = session.setRequestedRoute(mSpeaker)
        assertThat(requestId).isEqualTo(-1)
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun setClientPaused_preemptsPendingRequest() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val requestId = session.setRequestedRoute(mSpeaker)
        verifySetCommDevice(mSpeaker, requestId)

        session.setClientPaused(true)

        verify(mCallback).onRoutingResult(requestId, mSpeaker, ROUTING_RESULT_PREEMPTED)
        clearInvocations(mCallback)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        verify(mCallback, never()).onRoutingResult(any(), any(), any())
    }

    @Test
    fun onRequestFulfilled_error_dispatchesError() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val reqId = session.setRequestedRoute(mSpeaker)

        session.onRequestFulfilled(reqId, false, mEarpiece)

        verify(mCallback).onRoutingResult(eq(reqId), eq(mSpeaker), eq(ROUTING_RESULT_FAILED))
    }

    @Test
    fun serverDeathAndRecovery_preservesExplicitRouteIfAvailable() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val reqId = session.setRequestedRoute(mSpeaker)

        // Trigger audio server death
        session.onAudioServerDied()

        // Verify pending request completed with ROUTING_RESULT_FAILED
        verify(mCallback).onRoutingResult(eq(reqId), eq(mSpeaker), eq(ROUTING_RESULT_FAILED))
        clearInvocations(mDeviceBroker)

        // Upon reconnect, the session re-applies the explicit route since speaker is still
        // available
        session.onAudioServerConnected()

        verifySetCommDevice(mSpeaker)
    }

    @Test
    fun serverDeathAndRecovery_requestedDeviceUnavailable_fallsBackToDefault() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        session.setRequestedRoute(mSpeaker)
        session.onAudioServerDied()

        // Speaker becomes unavailable while server is dead
        session.onAvailableRoutesChanged(listOf(mEarpiece))
        clearInvocations(mDeviceBroker)

        session.onAudioServerConnected()

        verifySetCommDevice(mEarpiece)
    }

    @Test
    fun modeNormal_scoFiltered_defaultsToSpeakerOrEarpiece() {
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_NORMAL))
        val request = createDefaultRequest().apply { mode = MODE_NORMAL }
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset), request = request)

        assertThat(session.availableRoutes).containsExactly(mSpeaker)

        verifySetCommDevice(mSpeaker)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableRoutesChanged(listOf(mSpeaker, mScoHeadset))
        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        assertThat(session.availableRoutes).containsExactly(mSpeaker)
    }

    @Test
    fun modeTransition_commToNormal_filtersScoAndPreemptsExplicitScoRoute() {
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_NORMAL))
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))

        val reqId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(reqId, true, mScoHeadset)
        clearInvocations(mCallback, mDeviceBroker)

        session.setMode(MODE_NORMAL)

        verify(mCallback).onExternalRequestedRouteChanged(eq(null), anyInt())
        assertThat(session.availableRoutes).containsExactly(mSpeaker)
        val normalReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(normalReqId, true, mSpeaker)
        clearInvocations(mCallback, mDeviceBroker)

        session.setMode(MODE_IN_COMMUNICATION)
        assertThat(session.availableRoutes).containsExactly(mSpeaker, mScoHeadset)

        val commReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(commReqId, true, mScoHeadset)
    }

    @Test
    fun modeTransition_defaultRouting_commToNormal_updatesFromScoToSpeaker() {
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(mScoHeadset), eq(MODE_NORMAL))
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))

        val defaultCommReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultCommReqId, true, mScoHeadset)
        clearInvocations(mCallback, mDeviceBroker)

        session.setMode(MODE_NORMAL)
        val defaultNormalReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(defaultNormalReqId, true, mSpeaker)
        clearInvocations(mCallback, mDeviceBroker)

        session.setMode(MODE_IN_COMMUNICATION)
        val restoreCommReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(restoreCommReqId, true, mScoHeadset)
    }

    @Test
    fun dump_includesAllSessionPropertiesAndState() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val reqId = session.setRequestedRoute(mScoHeadset)
        session.onRequestFulfilled(reqId, true, mScoHeadset)

        val stringWriter = StringWriter()
        val printWriter = PrintWriter(stringWriter)
        session.dump(printWriter, "  ")
        val dumpOutput = stringWriter.toString()

        assertThat(dumpOutput).contains("AudioModeSession [${session.shortId}]:")
        assertThat(dumpOutput).contains("actual caller: uid=1000 pid=1234 pkg=com.test")
        assertThat(dumpOutput).contains("on-behalf-of: none")
        assertThat(dumpOutput).contains("mode: MODE_IN_COMMUNICATION (3)")
        assertThat(dumpOutput).contains("isDisplayActiveUseCase: false")
        assertThat(dumpOutput).contains("clientPaused=false")
        assertThat(dumpOutput).contains("serverPaused=false")
        assertThat(dumpOutput).contains("closed=false")
        assertThat(dumpOutput).contains("isLive=true")
        assertThat(dumpOutput).contains("requestedRoute: Optional[$mScoHeadset]")
        assertThat(dumpOutput).contains("appliedRoute: Optional[$mScoHeadset]")
        assertThat(dumpOutput).contains("pendingRequest: reqId=0")
        assertThat(dumpOutput).contains("availableRoutes: [$mSpeaker, $mScoHeadset]")
        assertThat(dumpOutput).contains("filteredRoutes: [$mSpeaker, $mScoHeadset]")

        val eventWriter = StringWriter()
        val eventPrintWriter = PrintWriter(eventWriter)
        AudioModeSession.dumpEvents(eventPrintWriter, "  ")
        val eventOutput = eventWriter.toString()
        assertThat(eventOutput).contains("AudioModeSession events:")
        assertThat(eventOutput).contains("[${session.shortId}]")
    }

    @Test
    fun testPreInitDeath_skipsInitialization() {
        val failingBinder: IBinder = mock {
            on { linkToDeath(any(), anyInt()) } doThrow RemoteException("Binder died")
        }
        val failingCallback: IAudioModeSessionCallback = mock {
            on { asBinder() } doReturn failingBinder
        }

        val session = AudioModeSession(
            mAudioService,
            mDeviceBroker,
            createDefaultRequest(),
            failingCallback,
            { it.run() }
        )

        clearInvocations(mAudioService, mDeviceBroker)

        assertThat(session.initializeState(listOf(mSpeaker, mScoHeadset))).isFalse()

        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        verify(mAudioService, never()).setModeForSession(anyInt(), any(), any())
    }

    @Test
    fun testPreInitClose_skipsInitialization() {
        val session = AudioModeSession(
            mAudioService,
            mDeviceBroker,
            createDefaultRequest(),
            mCallback,
            { it.run() }
        )

        session.close()

        clearInvocations(mAudioService, mDeviceBroker)
        assertThat(session.initializeState(listOf(mSpeaker, mScoHeadset))).isFalse()

        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        verify(mAudioService, never()).setModeForSession(anyInt(), any(), any())
    }
}
