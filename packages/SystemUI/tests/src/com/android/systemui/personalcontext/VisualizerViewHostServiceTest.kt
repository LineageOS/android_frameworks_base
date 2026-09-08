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

package com.android.systemui.personalcontext

import android.app.PendingIntent
import android.app.personalcontext.IOpCallback
import android.app.personalcontext.understander.FeedbackRequest
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelUuid
import android.os.RemoteException
import android.os.ResultReceiver
import android.os.UserHandle
import android.service.personalcontext.PersonalContextManager
import android.service.personalcontext.embedded.IInsightSurfaceClient
import android.service.personalcontext.embedded.IInsightSurfaceSession
import android.service.personalcontext.embedded.IInsightVisualizer
import android.service.personalcontext.embedded.IRemoteViewsReceiver
import android.service.personalcontext.embedded.IVisualizationEventCallback
import android.service.personalcontext.embedded.IVisualizerViewHost
import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.service.personalcontext.embedded.InsightSurfaceClientUpdate
import android.service.personalcontext.embedded.VisualizerViewAction
import android.service.personalcontext.insight.BundleInsight
import android.service.personalcontext.insight.interaction.InsightEvent
import android.testing.TestableLooper.RunWithLooper
import android.util.Pair
import android.view.Display
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class VisualizerViewHostServiceTest : SysuiTestCase() {

    @Mock private lateinit var personalContextManager: PersonalContextManager
    @Mock private lateinit var displayManager: DisplayManager
    @Mock private lateinit var injector: VisualizerViewHostService.Injector

    @Mock private lateinit var mockScvh: SurfaceControlViewHost

    @Mock private lateinit var mockClient: IInsightSurfaceClient
    @Mock private lateinit var mockEventCallback: IVisualizationEventCallback
    @Mock private lateinit var mockVisualizer: IInsightVisualizer
    @Mock private lateinit var mockVisualizerBinder: IBinder
    @Mock private lateinit var mockClientBinder: IBinder
    @Mock private lateinit var mockRemoteViews: RemoteViews
    @Mock private lateinit var mockRemoteResponse: RemoteViews.RemoteResponse

    private val executor = FakeExecutor(FakeSystemClock())
    private lateinit var service: VisualizerViewHostService
    private val clientId = ParcelUuid(UUID.randomUUID())
    private val understanderId = ParcelUuid(UUID.randomUUID())
    private lateinit var clientInfo: InsightSurfaceClientInfo

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(displayManager.getDisplay(anyInt())).thenReturn(mock(Display::class.java))
        whenever(injector.createSurfaceControlViewHost(any(), any())).thenReturn(mockScvh)
        whenever(injector.getPersonalContextManager(any(), any()))
            .thenReturn(personalContextManager)
        clientInfo =
            InsightSurfaceClientInfo(
                UUID.randomUUID(),
                Display.DEFAULT_DISPLAY,
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                Color.valueOf(Color.BLUE),
                /* nestedScrollAxes= */ 0,
                /* nestedScrollAxisLocked= */ false,
                /* shouldBlur= */ false,
                /* themeResourceId= */ 0,
                "com.android.systemui.personalcontext",
                Configuration(),
                Bundle(),
                mockClient,
            )
        whenever(mockVisualizer.asBinder()).thenReturn(mockVisualizerBinder)
        whenever(mockClient.asBinder()).thenReturn(mockClientBinder)

        val spyContext = spy(mContext)
        doReturn(mContext).whenever(spyContext).createWindowContext(any(), anyInt(), anyOrNull())
        service =
            VisualizerViewHostService(
                context = spyContext,
                personalContextManager = personalContextManager,
                displayManager = displayManager,
                mainExecutor = executor,
                layoutEngine = VisualizerLayoutEngine(),
                injector = injector,
            )
        whenever(mockScvh.view).thenReturn(FrameLayout(mContext))
        whenever(mockRemoteViews.apply(any(), any(), any())).thenReturn(View(mContext))
        whenever(mockRemoteResponse.getLaunchOptions(any())).thenReturn(Pair(Intent(), null))
    }

    @Test
    fun onBind_whenPersonalContextManagerIsNull_returnsNull() {
        val disabledService =
            VisualizerViewHostService(
                context = mContext,
                personalContextManager = null,
                displayManager = displayManager,
                mainExecutor = executor,
                layoutEngine = VisualizerLayoutEngine(),
                injector = injector,
            )
        val binder = disabledService.onBind(Intent())
        assertThat(binder).isNull()
    }

    @Test
    fun onBind_whenPersonalContextManagerIsNotNull_returnsBinder() {
        val binder = service.onBind(Intent())
        assertThat(binder).isNotNull()
    }

    @Test
    fun createVisualizerSession_withNullArguments_doesNotThrow() {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.createVisualizerSession(
            /* clientId= */ null,
            /* understanderComponentId= */ null,
            /* userHandle= */ null,
            /* clientInfo= */ null,
            /* visualizerBinder= */ null,
            /* visualizationEventCallback= */ null,
        )
        executor.runAllReady()
        assertThat(service.activeSessions.isEmpty()).isTrue()
    }

    @Test
    fun createVisualizerSession_withNullUserHandle_doesNotCreateSession() {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.createVisualizerSession(
            clientId,
            understanderId,
            /* userHandle= */ null,
            clientInfo,
            mockVisualizer,
            mockEventCallback,
        )
        executor.runAllReady()

        assertThat(service.activeSessions.isEmpty()).isTrue()
        verify(injector, never()).createSurfaceControlViewHost(any(), any())
    }

    @Test
    fun sendHints_withNullArguments_doesNotThrow() {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.sendHints(/* clientId= */ null, /* hints= */ null)
        executor.runAllReady()
    }

    @Test
    fun closeSession_withNullClientId_doesNotThrow() {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.closeSession(/* clientId= */ null)
        executor.runAllReady()
    }

    @Test
    fun createVisualizerSession_withValidClientInfo_addsSessionToActiveSessions() {
        createSession()

        assertThat(service.activeSessions.size).isEqualTo(1)
        assertThat(service.activeSessions.containsKey(clientId.uuid)).isTrue()
        verify(mockClient).onSurfaceCreated(anyOrNull(), anyOrNull())
    }

    @Test
    fun createVisualizerSession_whenClientOnSurfaceCreatedThrows_releasesScvh() {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        whenever(mockClient.onSurfaceCreated(anyOrNull(), anyOrNull()))
            .thenThrow(RemoteException("Client dead"))

        binder.createVisualizerSession(
            clientId,
            understanderId,
            context.user,
            clientInfo,
            mockVisualizer,
            mockEventCallback,
        )
        executor.runAllReady()

        assertThat(service.activeSessions.isEmpty()).isTrue()
        verify(mockScvh).release()
    }

    @Test
    fun closeSession_withActiveSession_removesSessionFromActiveSessions() {
        val binder = createSession()

        binder.closeSession(clientId)
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockScvh).release()
        verify(mockClient, never()).onSurfaceReleased(any())
        verify(mockEventCallback, never()).onSessionClosedByHost(any())
    }

    @Test
    fun onDestroy_withActiveSession_clearsAllActiveSessions() {
        createSession()

        service.onDestroy()
        executor.runAllReady()

        assertThat(service.activeSessions.isEmpty()).isTrue()
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Test
    fun sendHints_whenCreateRemoteViewsForHintsThrowsException_removesSessionAndNotifiesServer() {
        val binder = createSession()
        whenever(mockVisualizer.createRemoteViewsForHints(any(), any(), any()))
            .thenThrow(RemoteException("Test failure"))

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Test
    fun sendHints_withValidRemoteViews_appliesRemoteViewsToSession() {
        val binder = createSession()

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(1)
    }

    @Test
    fun onClientUpdated_withValidClientInfo_sendsUpdateOkAndSignalsCompletion() {
        createSession()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value
        assertThat(sessionBinder).isNotNull()

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)
        val update =
            InsightSurfaceClientUpdate.Builder()
                .setBackgroundColor(Color.valueOf(Color.RED))
                .build()

        sessionBinder.onClientUpdated(update, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_OK), anyOrNull())
        verify(mockOpCallback).signalCompletion()
    }

    @Test
    fun onClientUpdated_withoutSizingOrConfigChange_doesNotRequestRemoteViews() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)
        val update =
            InsightSurfaceClientUpdate.Builder()
                .setBackgroundColor(Color.valueOf(Color.RED))
                .setNestedScrollAxes(View.SCROLL_AXIS_VERTICAL)
                .build()

        sessionBinder.onClientUpdated(update, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_OK), anyOrNull())
        verify(mockOpCallback).signalCompletion()

        // createRemoteViewsForHints should only have been called once for initial sendHints
        verify(mockVisualizer, times(1)).createRemoteViewsForHints(any(), any(), any())
    }

    @Test
    fun onClientUpdated_updatesBackgroundColorOnRootFrame() {
        createSession()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        val updatedColor = Color.RED
        val update =
            InsightSurfaceClientUpdate.Builder()
                .setBackgroundColor(Color.valueOf(updatedColor))
                .build()

        sessionBinder.onClientUpdated(update, null, null)
        executor.runAllReady()

        val rootFrame = service.activeSessions[clientId.uuid]?.scvh?.view
        assertThat(rootFrame?.background).isInstanceOf(ColorDrawable::class.java)
        assertThat((rootFrame?.background as ColorDrawable).color).isEqualTo(updatedColor)
    }

    @Test
    fun onClientUpdated_withSizingOrConfigChange_RequestsRemoteViews() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)
        val newWidthSpec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        val update = InsightSurfaceClientUpdate.Builder().setMeasureSpecWidth(newWidthSpec).build()

        sessionBinder.onClientUpdated(update, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_OK), anyOrNull())
        verify(mockOpCallback).signalCompletion()

        val infoCaptor = ArgumentCaptor.forClass(InsightSurfaceClientInfo::class.java)
        val receiverCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), infoCaptor.capture(), receiverCaptor.capture())

        assertThat(infoCaptor.allValues[0].measureSpecWidth).isEqualTo(clientInfo.measureSpecWidth)
        assertThat(infoCaptor.allValues[1].measureSpecWidth).isEqualTo(newWidthSpec)
    }

    @Test
    fun onClientUpdated_withNullClientInfo_sendsUpdateDeclined() {
        createSession()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)

        sessionBinder.onClientUpdated(null, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_DECLINED), anyOrNull())
        verify(mockOpCallback).signalCompletion()
    }

    @Test
    fun onClientUpdated_forClosedSession_sendsUpdateDeclined() {
        val binder = createSession()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        binder.closeSession(clientId)
        executor.runAllReady()

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)
        val update = InsightSurfaceClientUpdate.Builder().build()

        sessionBinder.onClientUpdated(update, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_DECLINED), anyOrNull())
        verify(mockOpCallback).signalCompletion()
    }

    @Test
    fun onClientUpdated_whenVisualizerThrows_removesSession() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IInsightSurfaceSession::class.java)
        verify(mockClient).onSurfaceCreated(anyOrNull(), captor.capture())
        val sessionBinder = captor.value

        whenever(mockVisualizer.createRemoteViewsForHints(any(), any(), any()))
            .thenThrow(RemoteException("Test failure"))

        val mockResultReceiver = mock(ResultReceiver::class.java)
        val mockOpCallback = mock(IOpCallback::class.java)
        val newWidthSpec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        val update = InsightSurfaceClientUpdate.Builder().setMeasureSpecWidth(newWidthSpec).build()

        sessionBinder.onClientUpdated(update, mockResultReceiver, mockOpCallback)
        executor.runAllReady()

        verify(mockResultReceiver).send(eq(IInsightSurfaceSession.UPDATE_OK), anyOrNull())
        verify(mockOpCallback).signalCompletion()
        assertThat(service.activeSessions.size).isEqualTo(0)
    }

    @Test
    fun understanderDeathRecipient_binderDied_removesSessionAndNotifiesServer() {
        createSession()

        val captor = ArgumentCaptor.forClass(IBinder.DeathRecipient::class.java)
        verify(mockVisualizerBinder).linkToDeath(captor.capture(), eq(0))

        captor.value.binderDied()
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        val inOrder = inOrder(mockEventCallback, mockScvh)
        inOrder.verify(mockEventCallback).onSessionClosedByHost(clientId)
        inOrder.verify(mockScvh).release()
    }

    @Test
    fun clientDeathRecipient_binderDied_removesSessionAndNotifiesServer() {
        createSession()

        val captor = ArgumentCaptor.forClass(IBinder.DeathRecipient::class.java)
        verify(mockClientBinder).linkToDeath(captor.capture(), eq(0))

        captor.value.binderDied()
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        val inOrder = inOrder(mockEventCallback, mockScvh)
        inOrder.verify(mockEventCallback).onSessionClosedByHost(clientId)
        inOrder.verify(mockScvh).release()
    }

    @Test
    fun removeAndCleanUpSession_whenScvhReleaseThrowsException_doesNotCrash() {
        val binder = createSession()
        whenever(mockScvh.release()).thenThrow(RuntimeException("Release failure"))

        binder.closeSession(clientId)
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
    }

    @Test
    fun sendHints_onClickEgressAction_reportsInsightEvent() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setEgressInsight(insight).build()
        val intent = VisualizerViewAction.createIntent(action, null)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)

        assertThat(handled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_EGRESS_REQUESTED))
    }

    @Test
    fun sendHints_onClickCollectionItemAction_reportsInsightEvent() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setEgressInsight(insight).build()
        val fillInIntent = VisualizerViewAction.createIntent(action, null)

        // For collection items, template PendingIntent has empty intent, fillInIntent is in
        // RemoteResponse
        val templatePendingIntent = mock(PendingIntent::class.java)
        whenever(templatePendingIntent.intent).thenReturn(Intent())

        val mockView = mock(View::class.java)
        whenever(mockRemoteResponse.getLaunchOptions(any())).thenReturn(Pair(fillInIntent, null))

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled = handler!!.onInteraction(mockView, templatePendingIntent, mockRemoteResponse)

        assertThat(handled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_EGRESS_REQUESTED))
    }

    @Test
    fun sendHints_onClickAttributionAction_reportsInsightEvent() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setAttributionInsight(insight).build()
        val intent = VisualizerViewAction.createIntent(action, null)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)

        assertThat(handled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED))
    }

    @Test
    fun sendHints_onClickFeedbackAction_notifiesFeedbackRequested() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val insight = android.app.personalcontext.insight.BundleInsight.Builder().build()
        val feedbackRequest = FeedbackRequest(insight, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE)
        val action = VisualizerViewAction.Builder().setFeedbackRequest(feedbackRequest).build()
        val intent = VisualizerViewAction.createIntent(action, null)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)

        assertThat(handled).isTrue()
        verify(mockEventCallback).onFeedbackRequested(clientId, feedbackRequest)
    }

    @Test
    fun sendHints_onClickDismissAction_removesSession() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val action = VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build()
        val intent = VisualizerViewAction.createIntent(action, null)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)
        executor.runAllReady()

        assertThat(handled).isTrue()
        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Test
    fun sendHints_onClickNonVisualizerAction_returnsTrueAndDoesNotRemoveSession() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(Intent())

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)
        executor.runAllReady()

        assertThat(handled).isTrue()
        assertThat(service.activeSessions.size).isEqualTo(1)
    }

    @Test
    fun sendHints_withNullRemoteViews_removesSessionAndNotifiesServer() {
        val binder = createSession()

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        captor.value.onReceiveRemoteViews(null)
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Test
    fun sendHints_whenRemoteViewsApplyThrowsException_removesSession() {
        val binder = createSession()

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        whenever(mockRemoteViews.apply(any(), any(), any()))
            .thenThrow(RuntimeException("Apply failure"))

        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Test
    fun sendHints_onLongClickEgressAction_reportsInsightEvent() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setEgressInsight(insight).build()
        val intent = VisualizerViewAction.createIntent(null, action)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val testView =
            View(mContext).apply {
                setTagInternal(com.android.internal.R.id.pending_intent_tag, mockPendingIntent)
            }
        whenever(mockRemoteViews.apply(any(), any(), any())).thenReturn(testView)

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val handled = testView.performLongClick()

        assertThat(handled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_EGRESS_REQUESTED))
        verify(mockClient).onReceiveInsight(any())
    }

    @Test
    fun sendHints_onLongClickAttributionAction_reportsInsightEvent() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setAttributionInsight(insight).build()
        val intent = VisualizerViewAction.createIntent(null, action)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val parentLayout = FrameLayout(mContext)
        val childView =
            View(mContext).apply {
                setTagInternal(com.android.internal.R.id.pending_intent_tag, mockPendingIntent)
            }
        parentLayout.addView(childView)
        whenever(mockRemoteViews.apply(any(), any(), any())).thenReturn(parentLayout)

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val handled = childView.performLongClick()

        assertThat(handled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED))
    }

    @Test
    fun sendHints_onLongClickDismissAction_removesSession() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val action = VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build()
        val intent = VisualizerViewAction.createIntent(null, action)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val testView =
            View(mContext).apply {
                setTagInternal(com.android.internal.R.id.pending_intent_tag, mockPendingIntent)
            }
        whenever(mockRemoteViews.apply(any(), any(), any())).thenReturn(testView)

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val handled = testView.performLongClick()
        executor.runAllReady()

        assertThat(handled).isTrue()
        assertThat(service.activeSessions.size).isEqualTo(0)
        verify(mockEventCallback).onSessionClosedByHost(clientId)
        verify(mockScvh).release()
    }

    @Ignore("b/556406823")
    @Test
    fun sendHints_whenLongClickActionRemovedOnReapply_clearsLongClickListener() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val action = VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build()
        val intent = VisualizerViewAction.createIntent(null, action)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val testView =
            View(mContext).apply {
                setTagInternal(com.android.internal.R.id.pending_intent_tag, mockPendingIntent)
            }
        val initialRemoteViews = mock(RemoteViews::class.java)
        whenever(initialRemoteViews.apply(any(), any(), any())).thenReturn(testView)

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(initialRemoteViews)
        executor.runAllReady()

        assertThat(testView.hasOnClickListeners() || testView.isLongClickable).isTrue()

        // Reapply with no long-click action attached (tag removed / regular intent)
        testView.setTagInternal(com.android.internal.R.id.pending_intent_tag, null)
        val updatedRemoteViews = mock(RemoteViews::class.java)
        whenever(updatedRemoteViews.canRecycleView(testView)).thenReturn(true)

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val secondCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), eq(clientInfo), secondCaptor.capture())
        secondCaptor.allValues.last().onReceiveRemoteViews(updatedRemoteViews)
        executor.runAllReady()

        assertThat(testView.isLongClickable).isFalse()
        val handled = testView.performLongClick()
        assertThat(handled).isFalse()
        assertThat(service.activeSessions.size).isEqualTo(1)
    }

    @Test
    fun sendHints_dualClickAndLongClickActions_firesBothCorrectly() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val clickInsight = BundleInsight.Builder().build()
        val clickAction = VisualizerViewAction.Builder().setEgressInsight(clickInsight).build()

        val longClickInsight = BundleInsight.Builder().build()
        val longClickAction =
            VisualizerViewAction.Builder().setAttributionInsight(longClickInsight).build()

        val intent = VisualizerViewAction.createIntent(clickAction, longClickAction)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val testView =
            View(mContext).apply {
                setTagInternal(com.android.internal.R.id.pending_intent_tag, mockPendingIntent)
            }
        whenever(mockRemoteViews.apply(any(), any(), any())).thenReturn(testView)

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        // Test click interaction handler
        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val clickHandled = handler!!.onInteraction(testView, mockPendingIntent, mockRemoteResponse)
        assertThat(clickHandled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_EGRESS_REQUESTED))

        // Test long click listener
        val longClickHandled = testView.performLongClick()
        assertThat(longClickHandled).isTrue()
        verify(personalContextManager)
            ?.reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED))
    }

    @Test
    fun wrapContentView_whenNeedsHorizontalScroll_wrapsInEmbeddedHorizontalScrollView() {
        val view =
            createCustomView(
                naturalWidth = 1000,
                naturalHeight = 500,
                widthParam = 1000,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            VisualizerLayoutEngine.LayoutResult(
                surfaceWidth = 400,
                surfaceHeight = 500,
                needsHorizontalScroll = true,
                childLayoutParams =
                    FrameLayout.LayoutParams(1000, ViewGroup.LayoutParams.MATCH_PARENT),
            )

        val contentView = service.wrapContentView(mContext, clientInfo, view, result)

        assertThat(contentView).isInstanceOf(EmbeddedHorizontalScrollView::class.java)
        val scrollView = contentView as EmbeddedHorizontalScrollView
        assertThat(scrollView.childCount).isEqualTo(1)
        assertThat(scrollView.getChildAt(0)).isSameInstanceAs(view)
        assertThat(view.layoutParams.width).isEqualTo(1000)
        assertThat(view.layoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun wrapContentView_whenNoHorizontalScroll_wrapsInEmbeddedScrollLayoutWithMatchParent() {
        val view =
            createCustomView(
                naturalWidth = 400,
                naturalHeight = 160,
                widthParam = ViewGroup.LayoutParams.MATCH_PARENT,
                heightParam = ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        val result =
            VisualizerLayoutEngine.LayoutResult(
                surfaceWidth = 400,
                surfaceHeight = 160,
                needsHorizontalScroll = false,
                childLayoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
            )

        val contentView = service.wrapContentView(mContext, clientInfo, view, result)

        assertThat(contentView).isInstanceOf(EmbeddedScrollLayout::class.java)
        val scrollLayout = contentView as EmbeddedScrollLayout
        assertThat(scrollLayout.childCount).isEqualTo(1)
        assertThat(scrollLayout.getChildAt(0)).isSameInstanceAs(view)
        assertThat(view.layoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        assertThat(view.layoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @Test
    fun sendHints_subsequentUpdates_alwaysAppliesAndReplacesContainer() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        val initialView = View(mContext)
        val initialRemoteViews = mock(RemoteViews::class.java)
        whenever(initialRemoteViews.apply(any(), any(), any())).thenReturn(initialView)
        captor.value.onReceiveRemoteViews(initialRemoteViews)
        executor.runAllReady()

        val rootFrame = service.activeSessions[clientId.uuid]?.scvh?.view as ViewGroup
        assertThat(rootFrame.childCount).isEqualTo(1)
        val initialContainer = rootFrame.getChildAt(0)
        assertThat(initialContainer).isNotNull()
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(initialView)

        // Second RemoteViews received
        val updatedView = View(mContext)
        val updatedRemoteViews = mock(RemoteViews::class.java)
        whenever(updatedRemoteViews.apply(any(), any(), any())).thenReturn(updatedView)

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val secondCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), eq(clientInfo), secondCaptor.capture())
        secondCaptor.allValues.last().onReceiveRemoteViews(updatedRemoteViews)
        executor.runAllReady()

        // Verify apply was called on the second RemoteViews and the container/view was updated
        verify(updatedRemoteViews).apply(any(), any(), any())
        assertThat(rootFrame.childCount).isEqualTo(1)
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(updatedView)
    }

    @Ignore("b/556406823")
    @Test
    fun sendHints_withRecyclableRemoteViews_reappliesView() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        val testView = View(mContext)
        val initialRemoteViews = mock(RemoteViews::class.java)
        whenever(initialRemoteViews.apply(any(), any(), any())).thenReturn(testView)
        captor.value.onReceiveRemoteViews(initialRemoteViews)
        executor.runAllReady()

        val rootFrame = service.activeSessions[clientId.uuid]?.scvh?.view as ViewGroup
        val initialContainer = rootFrame.getChildAt(0)
        assertThat(initialContainer).isNotNull()
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(testView)

        // Second RemoteViews that can recycle the view
        val updatedRemoteViews = mock(RemoteViews::class.java)
        whenever(updatedRemoteViews.canRecycleView(testView)).thenReturn(true)

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val secondCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), eq(clientInfo), secondCaptor.capture())
        secondCaptor.allValues.last().onReceiveRemoteViews(updatedRemoteViews)
        executor.runAllReady()

        // Verify reapply was called instead of apply
        verify(updatedRemoteViews).reapply(any(), eq(testView), any())
        verify(updatedRemoteViews, never()).apply(any(), any(), any())

        // Verify the container instance and inflated view instance were preserved in-place
        val currentContainer = rootFrame.getChildAt(0)
        assertThat(currentContainer).isSameInstanceAs(initialContainer)
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(testView)
    }

    @Ignore("b/556406823")
    @Test
    fun sendHints_withNonRecyclableRemoteViews_fallsBackToApply() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        val initialView = View(mContext)
        val initialRemoteViews = mock(RemoteViews::class.java)
        whenever(initialRemoteViews.apply(any(), any(), any())).thenReturn(initialView)
        captor.value.onReceiveRemoteViews(initialRemoteViews)
        executor.runAllReady()

        // Second RemoteViews that cannot recycle the view
        val newView = View(mContext)
        val updatedRemoteViews = mock(RemoteViews::class.java)
        whenever(updatedRemoteViews.canRecycleView(initialView)).thenReturn(false)
        whenever(updatedRemoteViews.apply(any(), any(), any())).thenReturn(newView)

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val secondCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), eq(clientInfo), secondCaptor.capture())
        secondCaptor.allValues.last().onReceiveRemoteViews(updatedRemoteViews)
        executor.runAllReady()

        // Verify apply was called and reapply was not
        verify(updatedRemoteViews).apply(any(), any(), any())
        verify(updatedRemoteViews, never()).reapply(any(), any(), any())
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(newView)
    }

    @Ignore("b/556406823")
    @Test
    fun sendHints_whenReapplyFails_fallsBackToApply() {
        val binder = createSession()
        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())

        val initialView = View(mContext)
        val initialRemoteViews = mock(RemoteViews::class.java)
        whenever(initialRemoteViews.apply(any(), any(), any())).thenReturn(initialView)
        captor.value.onReceiveRemoteViews(initialRemoteViews)
        executor.runAllReady()

        // Second RemoteViews canRecycle is true, but reapply throws
        val fallbackView = View(mContext)
        val updatedRemoteViews = mock(RemoteViews::class.java)
        whenever(updatedRemoteViews.canRecycleView(initialView)).thenReturn(true)
        whenever(updatedRemoteViews.reapply(any(), any(), any()))
            .thenThrow(RuntimeException("Reapply failed"))
        whenever(updatedRemoteViews.apply(any(), any(), any())).thenReturn(fallbackView)

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val secondCaptor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer, times(2))
            .createRemoteViewsForHints(any(), eq(clientInfo), secondCaptor.capture())
        secondCaptor.allValues.last().onReceiveRemoteViews(updatedRemoteViews)
        executor.runAllReady()

        // Verify fallback to apply succeeded and session is still active
        verify(updatedRemoteViews).apply(any(), any(), any())
        assertThat(service.activeSessions.size).isEqualTo(1)
        assertThat(service.activeSessions[clientId.uuid]?.currentInflatedView)
            .isSameInstanceAs(fallbackView)
    }

    @Test
    fun sendHints_withCustomUserHandle_reportsEventToUserSpecificPersonalContextManager() {
        val targetUser = UserHandle.of(10)
        val userSpecificPcm = mock(PersonalContextManager::class.java)
        whenever(injector.getPersonalContextManager(any(), eq(targetUser)))
            .thenReturn(userSpecificPcm)

        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.createVisualizerSession(
            clientId,
            understanderId,
            targetUser,
            clientInfo,
            mockVisualizer,
            mockEventCallback,
        )
        executor.runAllReady()

        binder.sendHints(clientId, emptyList())
        executor.runAllReady()

        val captor = ArgumentCaptor.forClass(IRemoteViewsReceiver::class.java)
        verify(mockVisualizer).createRemoteViewsForHints(any(), eq(clientInfo), captor.capture())
        captor.value.onReceiveRemoteViews(mockRemoteViews)
        executor.runAllReady()

        val insight = BundleInsight.Builder().build()
        val action = VisualizerViewAction.Builder().setAttributionInsight(insight).build()
        val intent = VisualizerViewAction.createIntent(action, null)
        val mockPendingIntent = mock(PendingIntent::class.java)
        whenever(mockPendingIntent.intent).thenReturn(intent)

        val handler = service.activeSessions[clientId.uuid]?.currentInteractionHandler
        assertThat(handler).isNotNull()
        val handled =
            handler!!.onInteraction(mock(View::class.java), mockPendingIntent, mockRemoteResponse)

        assertThat(handled).isTrue()
        verify(userSpecificPcm)
            .reportInsightEvent(any(), eq(InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED))
        verify(personalContextManager, never()).reportInsightEvent(any(), anyInt())
    }

    private fun createCustomView(
        naturalWidth: Int,
        naturalHeight: Int,
        widthParam: Int,
        heightParam: Int,
    ): View {
        return object : View(mContext) {
            init {
                layoutParams = FrameLayout.LayoutParams(widthParam, heightParam)
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(naturalWidth, naturalHeight)
            }
        }
    }

    private fun createSession(): IVisualizerViewHost {
        val binder = service.onBind(Intent()) as IVisualizerViewHost
        binder.createVisualizerSession(
            clientId,
            understanderId,
            context.user,
            clientInfo,
            mockVisualizer,
            mockEventCallback,
        )
        executor.runAllReady()
        return binder
    }
}
