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
import android.media.AudioDeviceAttributes.ROLE_OUTPUT
import android.media.AudioDeviceInfo
import android.media.AudioDevicePort
import android.media.AudioManager
import android.media.AudioManager.MODE_IN_COMMUNICATION
import android.media.AudioManager.MODE_NORMAL
import android.media.AudioManager.MODE_RINGTONE
import android.media.AudioModeSession.ROUTING_RESULT_FAILED
import android.media.AudioModeSession.ROUTING_RESULT_PREEMPTED
import android.media.AudioModeSession.ROUTING_RESULT_SUCCESSFUL
import android.media.AudioSystem
import android.media.audio.AudioModeSessionRequest
import android.media.audio.DeviceIdentity
import android.media.audio.IAudioModeSession
import android.media.audio.IAudioModeSessionCallback
import android.os.IBinder
import android.platform.test.annotations.Presubmit
import android.platform.test.ravenwood.RavenwoodRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@Presubmit
@RunWith(AndroidJUnit4::class)
class AudioModeSessionTest {

    @get:Rule val mRavenwood = RavenwoodRule()

    // Standard mock devices
    private val mSpeaker: AudioDeviceInfo =
        AudioDeviceInfo(AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_SPEAKER, "", ""))
    private val mEarpiece: AudioDeviceInfo =
        AudioDeviceInfo(AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_EARPIECE, "", ""))
    private val mWiredHeadset: AudioDeviceInfo =
        AudioDeviceInfo(
            AudioDevicePort.createForTesting(
                AudioSystem.DEVICE_OUT_WIRED_HEADSET,
                "",
                "headset_address",
            )
        )
    private val mScoHeadset: AudioDeviceInfo =
        AudioDeviceInfo(
            AudioDevicePort.createForTesting(
                AudioSystem.DEVICE_OUT_BLUETOOTH_SCO,
                "",
                "sco_address",
            )
        )

    private val mUsbHeadset: AudioDeviceInfo =
        AudioDeviceInfo(
            AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_USB_HEADSET, "", "usb_address")
        )

    private val mBleHeadset: AudioDeviceInfo =
        AudioDeviceInfo(
            AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_BLE_HEADSET, "", "ble_address")
        )

    private val mHearingAid: AudioDeviceInfo =
        AudioDeviceInfo(
            AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_HEARING_AID, "", "ha_address")
        )

    private val mAttributionSource = AttributionSource(1000, 1234, "com.test", null)
    private val mAudioService: AudioService = mock {
        on { requestAudioFocusForModeSession(any(), any(), any(), anyInt(), any()) } doReturn
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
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

    private fun initSessionSynchronously(
        session: AudioModeSession,
        stableDevice: AudioDeviceInfo? = null,
        devices: List<AudioDeviceInfo> = emptyList(),
        autoFulfill: Boolean = true
    ): AudioModeSession.SessionDeviceInfo? {
        session.initializeState(stableDevice, devices)
        val info = session.serverResume()
        if (info != null) {
            val initialDevice = info.device?.let { attr ->
                devices.firstOrNull { it.type == attr.type && it.address == attr.address }
            } ?: stableDevice ?: devices.firstOrNull()
            mDeviceBroker.setCommunicationDeviceForSession(info)
            if (autoFulfill) {
                session.onRequestFulfilled(info.requestId, true, initialDevice)
            }
        }
        return info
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
        devices: List<AudioDeviceInfo>,
        stableDevice: AudioDeviceInfo? = null,
        request: AudioModeSessionRequest = createDefaultRequest(),
        autoFulfill: Boolean = true,
    ): AudioModeSession {
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        initSessionSynchronously(session, stableDevice, devices, autoFulfill)
        return session
    }

    private fun createRoute(device: AudioDeviceInfo) =
        IAudioModeSession.Route(
            DeviceIdentity(ROLE_OUTPUT, device.type, device.address),
            null
        )

    private fun verifySetCommDevice(
        device: AudioDeviceInfo?,
        requestId: Int? = null,
        never: Boolean = false,
    ): Int {
        val mode = if (never) never() else atLeastOnce()
        val captor = argumentCaptor<AudioModeSession.SessionDeviceInfo>()
        verify(mDeviceBroker, mode).setCommunicationDeviceForSession(captor.capture())
        if (!never) {
            val info = captor.lastValue
            if (device != null) {
                assertThat(info.device?.type).isEqualTo(device.type)
                assertThat(info.device?.address).isEqualTo(device.address)
            }
            if (requestId != null) {
                assertThat(info.requestId).isEqualTo(requestId)
            }
            return info.requestId
        }
        return 0
    }

    @Test
    fun createSession_initializesState() {
        val request = createDefaultRequest()
        val session =
            AudioModeSession(mAudioService, mDeviceBroker, request, mCallback, { it.run() })
        session.initializeState(null, emptyList())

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
        val scoRoute = createRoute(mScoHeadset)
        val speakerRoute = createRoute(mSpeaker)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(scoRoute), eq(MODE_RINGTONE))

        session.setMode(MODE_RINGTONE)

        val captor = argumentCaptor<List<IAudioModeSession.Route>>()
        verify(mCallback).onAvailableRoutesChanged(captor.capture())
        assertThat(captor.lastValue).containsExactly(speakerRoute)
    }

    @Test
    fun setMode_preemptsIneligibleRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val scoRoute = createRoute(mScoHeadset)

        val reqId = session.setRequestedRoute(scoRoute)
        session.onRequestFulfilled(reqId, true, mScoHeadset)
        clearInvocations(mCallback, mDeviceBroker)

        // Switch to RINGTONE where SCO is filtered out
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(scoRoute), eq(MODE_RINGTONE))

        session.setMode(MODE_RINGTONE)

        verify(mCallback).onExternalRequestedRouteChanged(eq(null), anyInt())
    }

    @Test
    fun setRequestedRoute_rejectsFilteredRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val scoRoute = createRoute(mScoHeadset)

        session.setMode(MODE_RINGTONE)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(scoRoute), eq(MODE_RINGTONE))
        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset))

        val result = session.setRequestedRoute(scoRoute)

        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun onAvailableDevicesChanged_routeRevoked_preemptsRequestedRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val scoRoute = createRoute(mScoHeadset)

        val reqId = session.setRequestedRoute(scoRoute)
        session.onRequestFulfilled(reqId, true, mScoHeadset)
        clearInvocations(mCallback)

        // Mock filter to exclude SCO (e.g. async IBR policy change)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(scoRoute), anyInt())

        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset))

        verify(mCallback).onExternalRequestedRouteChanged(eq(null), anyInt())
    }

    @Test
    fun onAvailableDevicesChanged_ineligibleDevice_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker))
        val speakerRoute = createRoute(mSpeaker)
        val scoRoute = createRoute(mScoHeadset)

        val reqId = session.setRequestedRoute(speakerRoute)
        session.onRequestFulfilled(reqId, true, mSpeaker)
        clearInvocations(mCallback)

        // Connect SCO headset, but mock filter to exclude SCO (e.g. IBR disabled in RINGTONE mode)
        doReturn(false).whenever(mDeviceBroker).isRouteEligibleForMode(eq(scoRoute), anyInt())

        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset))

        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), anyInt())
    }

    @Test
    fun onAvailableDevicesChanged_updatesCallback() {
        val session = createSession()
        clearInvocations(mCallback)
        val devices = listOf(mSpeaker)
        session.onAvailableDevicesChanged(devices)

        val captor = argumentCaptor<List<IAudioModeSession.Route>>()
        verify(mCallback).onAvailableRoutesChanged(captor.capture())
        val routes = captor.firstValue
        assertThat(routes).isNotEmpty()
        val outputDevice = routes[0].output
        assertThat(outputDevice.type).isEqualTo(mSpeaker.type)
        assertThat(outputDevice.address).isEqualTo(mSpeaker.address)
    }

    @Test
    fun setRequestedRoute_success_async() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)
        val devices = listOf(mSpeaker, mEarpiece)
        session.onAvailableDevicesChanged(devices)

        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)

        val route = createRoute(mSpeaker)
        val requestId = session.setRequestedRoute(route)
        assertThat(requestId).isNotEqualTo(0)

        verifySetCommDevice(mSpeaker, requestId)

        session.onRequestFulfilled(requestId, true, mSpeaker)

        verify(mCallback).onRoutingResult(requestId, route, ROUTING_RESULT_SUCCESSFUL)
        assertThat(session.getSetCommDevice()).isEqualTo(mSpeaker)
    }

    @Test
    fun setRequestedRoute_preempts_pending() {
        val session = createSessionWithDevices(listOf(mSpeaker, mWiredHeadset, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRoute = createRoute(mSpeaker)
        val speakerRequestId = session.setRequestedRoute(speakerRoute)
        verifySetCommDevice(mSpeaker, speakerRequestId)

        val headsetRoute = createRoute(mWiredHeadset)
        val headsetRequestId = session.setRequestedRoute(headsetRoute)

        verify(mCallback).onRoutingResult(speakerRequestId, speakerRoute, ROUTING_RESULT_PREEMPTED)
        verifySetCommDevice(mWiredHeadset, headsetRequestId)

        session.onRequestFulfilled(headsetRequestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, headsetRoute, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun preemptClientRoute_notifiesAndUpdates() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mWiredHeadset))
        val defaultReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(defaultReqId, true, mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRoute = createRoute(mSpeaker)
        session.preemptClientRoute(speakerRoute)

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(speakerRoute), captor.capture())
        val requestId = captor.firstValue

        verifySetCommDevice(mSpeaker, requestId)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        verify(mCallback).onRoutingResult(requestId, speakerRoute, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_removesUnavailableRequestedRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mWiredHeadset, mScoHeadset))
        clearInvocations(mDeviceBroker, mCallback)

        // Request Headset
        val wiredRoute = createRoute(mWiredHeadset)
        val requestId = session.setRequestedRoute(wiredRoute)
        assertThat(requestId).isNotEqualTo(0)

        verifySetCommDevice(mWiredHeadset, requestId)

        session.onRequestFulfilled(requestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(requestId, wiredRoute, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.lastValue

        // Verify that the requested route is cleared (set to null), so we fall to default
        verifySetCommDevice(mScoHeadset, externalRequestId)

        session.onRequestFulfilled(externalRequestId, true, mScoHeadset)
        val scoRoute = createRoute(mScoHeadset)
        verify(mCallback).onRoutingResult(externalRequestId, scoRoute, ROUTING_RESULT_SUCCESSFUL)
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

        val speakerRoute = createRoute(mSpeaker)
        val speakerRequestId = session.setRequestedRoute(speakerRoute)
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

        val info = session.serverResume()
        val reqId = info!!.requestId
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

        session.setRequestedRoute(createRoute(mSpeaker))
        verify(mCallback, never()).onRoutingResult(any(), any(), any())

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece))
        verify(mCallback, never()).onRoutingResult(any(), any(), any())

        val info = session.serverResume()
        val reqId = info!!.requestId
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

        val speakerRoute = createRoute(mSpeaker)
        val earpieceRoute = createRoute(mEarpiece)

        // 1. Request A (Speaker) -> generates reqIdA1
        val reqIdA1 = session.setRequestedRoute(speakerRoute)

        // 2. Request B (Earpiece) -> preempts reqIdA1, generates reqIdB
        val reqIdB = session.setRequestedRoute(earpieceRoute)

        // 3. Request A again (Speaker) -> preempts reqIdB, generates reqIdA2
        val reqIdA2 = session.setRequestedRoute(speakerRoute)

        clearInvocations(mCallback)

        // 4. Stale completion arrives for FIRST Request A (reqIdA1)
        session.onRequestFulfilled(reqIdA1, true, mSpeaker)

        // Verify SECOND Request A (reqIdA2) is NOT fulfilled by the stale Request A1 callback
        verify(mCallback, never()).onRoutingResult(eq(reqIdA2), any(), any())

        // 5. Valid completion arrives for SECOND Request A (reqIdA2)
        session.onRequestFulfilled(reqIdA2, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(reqIdA2), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun setRequestedRoute_unavailable_doesNotSetDevice() {
        val session = createSessionWithDevices(listOf(mSpeaker))
        clearInvocations(mDeviceBroker, mCallback)

        // Request: Wired Headset (Not available)
        val route = createRoute(mWiredHeadset)
        val requestId = session.setRequestedRoute(route)
        assertThat(requestId).isEqualTo(-1)

        // Should not apply communication device since it's unavailable
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
        // TODO: callback
    }

    @Test
    fun defaultRouting_ScoFailure_fallsBackToEarpiece() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset), autoFulfill = false)
        // Default routing is BT SCO (highest priority)
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Simulate BT SCO routing failure from Broker
        session.onRequestFulfilled(defaultReqId, false, null)

        // Verify callback receives ROUTING_RESULT_FAILED for defaultReqId
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(createRoute(mScoHeadset)), eq(ROUTING_RESULT_FAILED))

        // Verify it triggers fallback routing to Earpiece (display active is false)
        val fallbackReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(createRoute(mEarpiece)), eq(fallbackReqId))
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
            .onRoutingResult(eq(defaultReqId), eq(createRoute(mScoHeadset)), eq(ROUTING_RESULT_FAILED))

        // Verify fallback routing to Speaker for display active
        val fallbackReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(createRoute(mSpeaker)), eq(fallbackReqId))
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
            .onRoutingResult(eq(speakerReqId), eq(createRoute(mSpeaker)), eq(ROUTING_RESULT_FAILED))

        // Verify fallback routing to Earpiece as secondary choice
        val earpieceReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(createRoute(mEarpiece)), eq(earpieceReqId))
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
            .onRoutingResult(eq(earpieceReqId), eq(createRoute(mEarpiece)), eq(ROUTING_RESULT_FAILED))

        // Verify NO further preemption occurs and system halts
        verify(mDeviceBroker, never()).setCommunicationDeviceForSession(any())
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), anyInt())
    }

    @Test
    fun preemptRoute_speaker_displayActive_fallsBackToEarpiece() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece),
            request = request,
            autoFulfill = true
        )
        clearInvocations(mDeviceBroker, mCallback)

        // Preempt Speaker route when display is active
        session.preemptRoute(createRoute(mSpeaker))

        // Verify it falls back to Earpiece
        val fallbackReqId = verifySetCommDevice(mEarpiece)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(createRoute(mEarpiece)), eq(fallbackReqId))
    }

    @Test
    fun preemptRoute_earpiece_displayInactive_fallsBackToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSessionWithDevices(
            listOf(mSpeaker, mEarpiece),
            request = request,
            autoFulfill = true
        )
        clearInvocations(mDeviceBroker, mCallback)

        // Preempt Earpiece route when display is inactive
        session.preemptRoute(createRoute(mEarpiece))

        // Verify it falls back to Speaker
        val fallbackReqId = verifySetCommDevice(mSpeaker)
        verify(mCallback)
            .onExternalRequestedRouteChanged(eq(createRoute(mSpeaker)), eq(fallbackReqId))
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
        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mBleHeadset, mScoHeadset))
        verifySetCommDevice(mScoHeadset)
    }

    @Test
    fun defaultRouting_equalPriority_ScoAndLe_LeLast() {
        val session = createSession()
        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mScoHeadset, mBleHeadset))
        verifySetCommDevice(mBleHeadset)
    }

    @Test
    fun defaultRouting_prioritization_Le() {
        val session = createSession()

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset, mBleHeadset))

        verifySetCommDevice(mBleHeadset)
    }

    @Test
    fun defaultRouting_prioritization_Wired() {
        val session = createSession()

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset))

        verifySetCommDevice(mWiredHeadset)
    }

    @Test
    fun defaultRouting_prioritization_HearingAid() {
        val session = createSession()

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mHearingAid))

        verifySetCommDevice(mHearingAid)
    }

    @Test
    fun defaultRouting_preferredDeviceOverride() {
        val customDeviceBroker: AudioDeviceBroker = mock {
            on { preferredCommunicationDevice } doReturn mSpeaker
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

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mHearingAid))

        // speaker is prioritized by the external pref
        val captor = argumentCaptor<AudioModeSession.SessionDeviceInfo>()
        verify(customDeviceBroker)
            .setCommunicationDeviceForSession(captor.capture())
        assertThat(captor.lastValue.device?.type).isEqualTo(mSpeaker.type)

        // Add SCO headset (priority 30). It should beat the external preference
        session.onAvailableDevicesChanged(listOf(mScoHeadset, mHearingAid, mWiredHeadset))
        verify(customDeviceBroker, times(2))
            .setCommunicationDeviceForSession(captor.capture())
        assertThat(captor.lastValue.device?.type).isEqualTo(mScoHeadset.type)
    }

    @Test
    fun createSession_displayActive_defaultsToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSession(request)

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(defaultReqId, true, mSpeaker)

        val speakerRoute = createRoute(mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun createSession_displayInactive_defaultsToEarpiece() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)

        val earpieceRoute = createRoute(mEarpiece)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(earpieceRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun createSession_displayInactive_noEarpiece_defaultsToSpeaker() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        // Display inactive prefers earpiece, but we only have speaker available.
        session.onAvailableDevicesChanged(listOf(mSpeaker))
        verifySetCommDevice(mSpeaker)
    }

    @Test
    fun setDisplayActiveUseCase_updatesDefaultRouteAndDispatchesResult() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        // Default is Earpiece
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        val earpieceRoute = createRoute(mEarpiece)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(earpieceRoute), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Set display active to true, should switch to Speaker
        session.setDisplayActiveUseCase(true)
        val newDefaultReqId = verifySetCommDevice(mSpeaker)

        // Simulate broker confirming the device
        session.onRequestFulfilled(newDefaultReqId, true, mSpeaker)

        val speakerRoute = createRoute(mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(newDefaultReqId), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun preemptClientRoute_null_appliesDefaultRouting() {
        val session =
            createSessionWithDevices(listOf(mBleHeadset, mScoHeadset, mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val requestId = session.setRequestedRoute(createRoute(mBleHeadset))
        verifySetCommDevice(mBleHeadset, requestId)
        session.onRequestFulfilled(requestId, true, mBleHeadset)

        val bleRoute = createRoute(mBleHeadset)
        verify(mCallback)
            .onRoutingResult(eq(requestId), eq(bleRoute), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        session.preemptClientRoute(null)

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mScoHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mScoHeadset)

        val defaultRoute = createRoute(mScoHeadset)
        verify(mCallback)
            .onRoutingResult(eq(externalRequestId), eq(defaultRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun defaultRoutePending_preemptedBySetRequestedRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = false }
        val session = createSession(request)

        // Start the default routing
        session.onAvailableDevicesChanged(listOf(mEarpiece, mSpeaker))
        val earpieceReqId = verifySetCommDevice(mEarpiece)
        val earpieceRoute = createRoute(mEarpiece)

        // Before onRequestFulfilled, client requests speaker
        val speakerRoute = createRoute(mSpeaker)
        val speakerRequestId = session.setRequestedRoute(speakerRoute)

        verify(mCallback)
            .onRoutingResult(eq(earpieceReqId), eq(earpieceRoute), eq(ROUTING_RESULT_PREEMPTED))
        verifySetCommDevice(mSpeaker, speakerRequestId)

        // Success callback for the explicit request
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerRequestId), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_higherPriorityDeviceAvailable_updatesDefaultRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }
        val session = createSession(request)

        // Start with speaker
        session.onAvailableDevicesChanged(listOf(mSpeaker))
        val speakerReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(speakerReqId, true, mSpeaker)
        val speakerRoute = createRoute(mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerReqId), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Connect SCO
        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset))
        val scoReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(scoReqId, true, mScoHeadset)
        val scoRoute = createRoute(mScoHeadset)
        verify(mCallback).onRoutingResult(eq(scoReqId), eq(scoRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_activeDeviceUnavailable_updatesDefaultRoute() {
        val request = createDefaultRequest().apply { isDisplayActiveUseCase = true }

        // Start with speaker and SCO
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        val scoRoute = createRoute(mScoHeadset)
        verify(mCallback)
            .onRoutingResult(eq(defaultReqId), eq(scoRoute), eq(ROUTING_RESULT_SUCCESSFUL))
        clearInvocations(mDeviceBroker, mCallback)

        // Disconnect SCO
        session.onAvailableDevicesChanged(listOf(mSpeaker))
        val speakerReqId = verifySetCommDevice(mSpeaker)
        session.onRequestFulfilled(speakerReqId, true, mSpeaker)
        val speakerRoute = createRoute(mSpeaker)
        verify(mCallback)
            .onRoutingResult(eq(speakerReqId), eq(speakerRoute), eq(ROUTING_RESULT_SUCCESSFUL))
    }

    @Test
    fun onAvailableDevicesChanged_newHigherPriorityDeviceConnected_preemptsClientRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val speakerRoute = createRoute(mSpeaker)
        val speakerRequestId = session.setRequestedRoute(speakerRoute)
        verifySetCommDevice(mSpeaker, speakerRequestId)
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)
        verify(mCallback).onRoutingResult(speakerRequestId, speakerRoute, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableDevicesChanged(listOf(mSpeaker, mEarpiece, mWiredHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mWiredHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mWiredHeadset)
        val headsetRoute = createRoute(mWiredHeadset)
        verify(mCallback)
            .onRoutingResult(externalRequestId, headsetRoute, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_newEqualPriorityDeviceConnected_preemptsClientRoute() {
        val session = createSessionWithDevices(listOf(mSpeaker, mUsbHeadset))
        val defaultReqId = verifySetCommDevice(mUsbHeadset)
        session.onRequestFulfilled(defaultReqId, true, mUsbHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val headsetRoute = createRoute(mUsbHeadset)
        val headsetRequestId = session.setRequestedRoute(headsetRoute)
        verifySetCommDevice(mUsbHeadset, headsetRequestId)
        session.onRequestFulfilled(headsetRequestId, true, mUsbHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, headsetRoute, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableDevicesChanged(listOf(mSpeaker, mUsbHeadset, mWiredHeadset))

        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(null), captor.capture())
        val externalRequestId = captor.firstValue

        verifySetCommDevice(mWiredHeadset, externalRequestId)
        session.onRequestFulfilled(externalRequestId, true, mWiredHeadset)
        val fallbackRoute = createRoute(mWiredHeadset)
        verify(mCallback)
            .onRoutingResult(externalRequestId, fallbackRoute, ROUTING_RESULT_SUCCESSFUL)
    }

    @Test
    fun onAvailableDevicesChanged_newLowerPriorityDeviceConnected_doesNotPreemptClientRoute() {
        val session = createSessionWithDevices(listOf(mWiredHeadset))
        val defaultReqId = verifySetCommDevice(mWiredHeadset)
        session.onRequestFulfilled(defaultReqId, true, mWiredHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        val headsetRoute = createRoute(mWiredHeadset)
        val headsetRequestId = session.setRequestedRoute(headsetRoute)
        verifySetCommDevice(mWiredHeadset, headsetRequestId)
        session.onRequestFulfilled(headsetRequestId, true, mWiredHeadset)
        verify(mCallback).onRoutingResult(headsetRequestId, headsetRoute, ROUTING_RESULT_SUCCESSFUL)

        clearInvocations(mDeviceBroker, mCallback)
        session.onAvailableDevicesChanged(listOf(mWiredHeadset, mSpeaker))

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

        val speakerRoute = createRoute(mSpeaker)
        val speakerRequestId = session.setRequestedRoute(speakerRoute)
        verifySetCommDevice(mSpeaker, speakerRequestId)
        session.onRequestFulfilled(speakerRequestId, true, mSpeaker)

        clearInvocations(mDeviceBroker, mCallback)
        val mHdmi =
            AudioDeviceInfo(
                AudioDevicePort.createForTesting(AudioSystem.DEVICE_OUT_HDMI, "", "hdmi_address")
            )
        session.onAvailableDevicesChanged(listOf(mSpeaker, mScoHeadset, mHdmi))

        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun preemptRoute_earpieceAvailable_preemptsToEarpiece() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val scoRoute = createRoute(mScoHeadset)
        val requestId = session.setRequestedRoute(scoRoute)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, scoRoute, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mCallback)

        // Preempt SCO route
        session.preemptRoute(scoRoute)

        // Should dispatch external requested route changed to Earpiece
        val earpieceRoute = createRoute(mEarpiece)
        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(earpieceRoute), captor.capture())
        val extReqId = captor.firstValue
        verifySetCommDevice(mEarpiece, extReqId)
    }

    @Test
    fun preemptRoute_onlySpeakerAvailable_preemptsToSpeaker() {
        val session = createSessionWithDevices(listOf(mSpeaker, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val scoRoute = createRoute(mScoHeadset)
        val requestId = session.setRequestedRoute(scoRoute)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, scoRoute, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mCallback)

        // Preempt SCO route
        session.preemptRoute(scoRoute)

        // Should dispatch external requested route changed to Speaker (since Earpiece is not
        // available)
        val speakerRoute = createRoute(mSpeaker)
        val captor = argumentCaptor<Int>()
        verify(mCallback).onExternalRequestedRouteChanged(eq(speakerRoute), captor.capture())
        val extReqId = captor.firstValue
        verifySetCommDevice(mSpeaker, extReqId)
    }

    @Test
    fun preemptRoute_notCurrentRoute_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request Speaker explicitly (SCO is NOT the winning route, Speaker is)
        val speakerRoute = createRoute(mSpeaker)
        val requestId = session.setRequestedRoute(speakerRoute)
        verifySetCommDevice(mSpeaker, requestId)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        clearInvocations(mDeviceBroker, mCallback)

        // Try to preempt SCO route
        val scoRoute = createRoute(mScoHeadset)
        session.preemptRoute(scoRoute)

        // Should NOT dispatch callback
        verify(mCallback, never()).onExternalRequestedRouteChanged(any(), any())
        verify(mDeviceBroker, never())
            .setCommunicationDeviceForSession(any())
    }

    @Test
    fun preemptRoute_mismatchedAddress_doesNotPreempt() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece, mScoHeadset))
        val defaultReqId = verifySetCommDevice(mScoHeadset)
        session.onRequestFulfilled(defaultReqId, true, mScoHeadset)
        clearInvocations(mDeviceBroker, mCallback)

        // Request SCO explicitly
        val scoRoute = createRoute(mScoHeadset)
        val requestId = session.setRequestedRoute(scoRoute)
        session.onRequestFulfilled(requestId, true, mScoHeadset)
        verify(mCallback).onRoutingResult(requestId, scoRoute, ROUTING_RESULT_SUCCESSFUL)
        clearInvocations(mDeviceBroker, mCallback)

        // Try to preempt SCO with a different address
        val otherScoDevice =
            AudioDeviceInfo(
                AudioDevicePort.createForTesting(
                    AudioSystem.DEVICE_OUT_BLUETOOTH_SCO,
                    "",
                    "other_sco_address",
                )
            )
        val otherScoRoute = createRoute(otherScoDevice)
        session.preemptRoute(otherScoRoute)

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

        val route = createRoute(mSpeaker)
        val requestId = session.setRequestedRoute(route)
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

        val route = createRoute(mSpeaker)
        val requestId = session.setRequestedRoute(route)
        verifySetCommDevice(mSpeaker, requestId)

        session.setClientPaused(true)

        verify(mCallback).onRoutingResult(requestId, route, ROUTING_RESULT_PREEMPTED)
        clearInvocations(mCallback)
        session.onRequestFulfilled(requestId, true, mSpeaker)
        verify(mCallback, never()).onRoutingResult(any(), any(), any())
    }

    @Test
    fun onRequestFulfilled_error_dispatchesError() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mCallback)

        val route = createRoute(mSpeaker)
        val reqId = session.setRequestedRoute(route)

        session.onRequestFulfilled(reqId, false, mEarpiece)

        verify(mCallback).onRoutingResult(eq(reqId), eq(route), eq(ROUTING_RESULT_FAILED))
        // Verify cached communication device is updated to applied device (earpiece)
        assertThat(session.getSetCommDevice()).isEqualTo(mEarpiece)
    }

    @Test
    fun serverDeathAndRecovery_preservesExplicitRouteIfAvailable() {
        val session = createSessionWithDevices(listOf(mSpeaker, mEarpiece))
        val defaultReqId = verifySetCommDevice(mEarpiece)
        session.onRequestFulfilled(defaultReqId, true, mEarpiece)
        clearInvocations(mDeviceBroker, mCallback)

        val route = createRoute(mSpeaker)
        val reqId = session.setRequestedRoute(route)

        // Trigger audio server death
        session.onAudioServerDied()

        // Verify pending request completed with ROUTING_RESULT_FAILED
        verify(mCallback).onRoutingResult(eq(reqId), eq(route), eq(ROUTING_RESULT_FAILED))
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

        val route = createRoute(mSpeaker)
        session.setRequestedRoute(route)
        session.onAudioServerDied()

        // Speaker becomes unavailable while server is dead
        session.onAvailableDevicesChanged(listOf(mEarpiece))
        clearInvocations(mDeviceBroker)

        session.onAudioServerConnected()

        verifySetCommDevice(mEarpiece)
    }
}
