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

package android.hardware.contexthub;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.hardware.location.IContextHubService;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.Executor;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class HubEndpointTest {
    private static final String TAG = "HubEndpointTest";

    private Context mContext;
    private Executor mDirectExecutor = Runnable::run;

    @Mock private IContextHubService mMockService;
    @Mock private IContextHubEndpoint mMockEndpointToken;
    @Mock private HubEndpointLifecycleCallback mMockLifecycleCallback;
    @Mock private HubEndpointMessageCallback mMockMessageCallback;

    private HubEndpointInfo mAssignedInfo;

    @Before
    public void setUp() throws RemoteException {
        MockitoAnnotations.initMocks(this);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        // Construct a mock HubEndpointInfo using the hidden constructor that takes a HAL
        // EndpointInfo parcelable. This allows us to mock a valid assigned HubEndpointInfo
        // returned by the ContextHubService registration token.
        android.hardware.contexthub.EndpointId halId = new android.hardware.contexthub.EndpointId();
        halId.hubId = 1;
        halId.id = 2;

        android.hardware.contexthub.EndpointInfo halInfo =
                new android.hardware.contexthub.EndpointInfo();
        halInfo.id = halId;
        halInfo.type = 2; // APP
        halInfo.name = mContext.getPackageName();
        halInfo.version = 1;
        halInfo.tag = "test-tag";
        halInfo.requiredPermissions = new String[0];
        halInfo.services = new android.hardware.contexthub.Service[0];
        halInfo.sharedDataSupportVersion = null;

        mAssignedInfo = new HubEndpointInfo(halInfo);

        when(mMockService.registerEndpoint(any(), any(), any(), any()))
                .thenReturn(mMockEndpointToken);
        when(mMockEndpointToken.getAssignedHubEndpointInfo()).thenReturn(mAssignedInfo);
    }

    /**
     * Tests that the HubEndpoint.Builder correctly sets and exposes all configuration parameters
     * including version, tag, and callbacks.
     */
    @Test
    public void testBuilder() {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setVersion(2)
                        .setTag("custom-tag")
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .setMessageCallback(mDirectExecutor, mMockMessageCallback)
                        .build();

        assertThat(endpoint.getVersion()).isEqualTo(2);
        assertThat(endpoint.getTag()).isEqualTo("custom-tag");
        assertThat(endpoint.getLifecycleCallback()).isEqualTo(mMockLifecycleCallback);
        assertThat(endpoint.getMessageCallback()).isEqualTo(mMockMessageCallback);
    }

    /**
     * Tests the registration and unregistration lifecycle of a HubEndpoint, ensuring it correctly
     * registers with the IContextHubService and cleans up on unregister.
     */
    @Test
    public void testRegisterUnregister() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setVersion(1)
                        .setTag("test-tag")
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .setMessageCallback(mDirectExecutor, mMockMessageCallback)
                        .build();

        endpoint.register(mMockService);

        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService)
                .registerEndpoint(
                        any(HubEndpointInfo.class),
                        callbackCaptor.capture(),
                        eq(mContext.getPackageName()),
                        eq("test-tag"));

        assertThat(callbackCaptor.getValue()).isNotNull();

        endpoint.unregister();
        verify(mMockEndpointToken).unregister();
    }

    /**
     * Tests the full lifecycle of a client-initiated session, verifying the open complete callback,
     * session object creation, closing the session, and receiving the close confirmation callback.
     */
    @Test
    public void testSessionLifecycle_ClientInitiated() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .build();
        endpoint.register(mMockService);

        // 1. Capture the callback registered to the service
        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService).registerEndpoint(any(), callbackCaptor.capture(), any(), any());
        IContextHubEndpointCallback serviceCallback = callbackCaptor.getValue();

        // 2. Client opens session
        HubEndpointInfo destInfo = createMockDestinationInfo();
        int sessionId = 100;
        when(mMockEndpointToken.openSession(eq(destInfo), eq("service-descriptor")))
                .thenReturn(sessionId);
        endpoint.openSession(destInfo, "service-descriptor");

        // 3. Service completes session open
        serviceCallback.onSessionOpenComplete(sessionId);

        // 4. Verify lifecycle callback is called with the session.
        // We assert on public properties and serialize toString() to verify private fields
        // (destination/initiator) to comply with ClassLoader isolation rules.
        ArgumentCaptor<HubEndpointSession> sessionCaptor =
                ArgumentCaptor.forClass(HubEndpointSession.class);
        verify(mMockLifecycleCallback).onSessionOpened(sessionCaptor.capture());
        HubEndpointSession session = sessionCaptor.getValue();
        assertThat(session).isNotNull();
        assertThat(session.getId()).isEqualTo(sessionId);
        assertThat(session.getServiceDescriptor()).isEqualTo("service-descriptor");
        assertThat(session.toString()).contains("Session [" + sessionId + "]");
        assertThat(session.toString()).contains(destInfo.toString());
        assertThat(session.toString()).contains(mAssignedInfo.toString());

        // 5. Client closes session
        endpoint.closeSession(session);
        verify(mMockEndpointToken)
                .closeSession(
                        eq(sessionId), eq(HubEndpoint.REASON_CLOSE_ENDPOINT_SESSION_REQUESTED));

        // 6. Service confirms close (no-op for client's lifecycle callback since it was
        // client-initiated)
        serviceCallback.onSessionClosed(
                sessionId, HubEndpoint.REASON_CLOSE_ENDPOINT_SESSION_REQUESTED);
        verify(mMockLifecycleCallback, never()).onSessionClosed(any(), anyInt());
    }

    /**
     * Tests the lifecycle when a session is closed by the remote peer (server-initiated close),
     * verifying that the client's lifecycle callback is correctly notified of the close.
     */
    @Test
    public void testSessionLifecycle_RemoteInitiated_Close() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .build();
        endpoint.register(mMockService);

        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService).registerEndpoint(any(), callbackCaptor.capture(), any(), any());
        IContextHubEndpointCallback serviceCallback = callbackCaptor.getValue();

        // Open a session first
        HubEndpointInfo destInfo = createMockDestinationInfo();
        int sessionId = 100;
        when(mMockEndpointToken.openSession(eq(destInfo), eq("service-descriptor")))
                .thenReturn(sessionId);
        endpoint.openSession(destInfo, "service-descriptor");
        serviceCallback.onSessionOpenComplete(sessionId);

        ArgumentCaptor<HubEndpointSession> sessionCaptor =
                ArgumentCaptor.forClass(HubEndpointSession.class);
        verify(mMockLifecycleCallback).onSessionOpened(sessionCaptor.capture());
        HubEndpointSession session = sessionCaptor.getValue();

        // Simulate remote peer closing the session
        serviceCallback.onSessionClosed(
                sessionId, HubEndpoint.REASON_CLOSE_ENDPOINT_SESSION_REQUESTED);

        // Verify that the client's lifecycle callback is notified
        verify(mMockLifecycleCallback)
                .onSessionClosed(
                        eq(session), eq(HubEndpoint.REASON_CLOSE_ENDPOINT_SESSION_REQUESTED));
    }

    /**
     * Tests the lifecycle of an incoming (server-initiated) session request that is accepted by the
     * client lifecycle callback, verifying that the service is notified of acceptance and the
     * session is opened.
     */
    @Test
    public void testSessionLifecycle_ServerInitiated_Accept() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .build();
        endpoint.register(mMockService);

        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService).registerEndpoint(any(), callbackCaptor.capture(), any(), any());
        IContextHubEndpointCallback serviceCallback = callbackCaptor.getValue();

        HubEndpointInfo initiatorInfo = createMockDestinationInfo();
        int sessionId = 200;

        // Mock lifecycle callback to accept the session
        HubEndpointSessionResult acceptResult = HubEndpointSessionResult.accept();
        when(mMockLifecycleCallback.onSessionOpenRequest(
                        eq(initiatorInfo), eq("service-descriptor")))
                .thenReturn(acceptResult);

        // Simulate incoming session request
        serviceCallback.onSessionOpenRequest(sessionId, initiatorInfo, "service-descriptor");

        // Verify client callback was queried
        verify(mMockLifecycleCallback)
                .onSessionOpenRequest(eq(initiatorInfo), eq("service-descriptor"));

        // Verify service token was notified of acceptance
        verify(mMockEndpointToken).openSessionRequestComplete(eq(sessionId));

        // Verify lifecycle callback notified that session is opened.
        // We assert on public properties and serialize toString() to verify private fields
        // (destination/initiator) to comply with ClassLoader isolation rules.
        ArgumentCaptor<HubEndpointSession> sessionCaptor =
                ArgumentCaptor.forClass(HubEndpointSession.class);
        verify(mMockLifecycleCallback).onSessionOpened(sessionCaptor.capture());
        HubEndpointSession session = sessionCaptor.getValue();
        assertThat(session).isNotNull();
        assertThat(session.getId()).isEqualTo(sessionId);
        assertThat(session.getServiceDescriptor()).isEqualTo("service-descriptor");
        assertThat(session.toString()).contains("Session [" + sessionId + "]");
        assertThat(session.toString()).contains(initiatorInfo.toString());
        assertThat(session.toString()).contains(mAssignedInfo.toString());
    }

    /**
     * Tests the lifecycle of an incoming (server-initiated) session request that is rejected by the
     * client lifecycle callback, verifying that the service is notified of rejection and the
     * session is closed.
     */
    @Test
    public void testSessionLifecycle_ServerInitiated_Reject() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .build();
        endpoint.register(mMockService);

        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService).registerEndpoint(any(), callbackCaptor.capture(), any(), any());
        IContextHubEndpointCallback serviceCallback = callbackCaptor.getValue();

        HubEndpointInfo initiatorInfo = createMockDestinationInfo();
        int sessionId = 200;

        // Mock lifecycle callback to reject the session
        HubEndpointSessionResult rejectResult =
                HubEndpointSessionResult.reject("Permission Denied");
        when(mMockLifecycleCallback.onSessionOpenRequest(
                        eq(initiatorInfo), eq("service-descriptor")))
                .thenReturn(rejectResult);

        // Simulate incoming session request
        serviceCallback.onSessionOpenRequest(sessionId, initiatorInfo, "service-descriptor");

        // Verify client callback was queried
        verify(mMockLifecycleCallback)
                .onSessionOpenRequest(eq(initiatorInfo), eq("service-descriptor"));

        // Verify service token was notified of rejection (closes session)
        verify(mMockEndpointToken)
                .closeSession(
                        eq(sessionId),
                        eq(HubEndpoint.REASON_OPEN_ENDPOINT_SESSION_REQUEST_REJECTED));

        // Verify session opened callback was NOT called
        verify(mMockLifecycleCallback, never()).onSessionOpened(any());
    }

    /**
     * Tests message exchange over an active session, including sending a message from the client
     * and receiving a message from the service (with delivery status acknowledgement).
     */
    @Test
    public void testMessageExchange() throws RemoteException {
        HubEndpoint endpoint =
                new HubEndpoint.Builder(mContext)
                        .setLifecycleCallback(mDirectExecutor, mMockLifecycleCallback)
                        .setMessageCallback(mDirectExecutor, mMockMessageCallback)
                        .build();
        endpoint.register(mMockService);

        ArgumentCaptor<IContextHubEndpointCallback> callbackCaptor =
                ArgumentCaptor.forClass(IContextHubEndpointCallback.class);
        verify(mMockService).registerEndpoint(any(), callbackCaptor.capture(), any(), any());
        IContextHubEndpointCallback serviceCallback = callbackCaptor.getValue();

        // Open a session first
        HubEndpointInfo destInfo = createMockDestinationInfo();
        int sessionId = 100;
        when(mMockEndpointToken.openSession(eq(destInfo), eq("service-descriptor")))
                .thenReturn(sessionId);
        endpoint.openSession(destInfo, "service-descriptor");
        serviceCallback.onSessionOpenComplete(sessionId);

        ArgumentCaptor<HubEndpointSession> sessionCaptor =
                ArgumentCaptor.forClass(HubEndpointSession.class);
        verify(mMockLifecycleCallback).onSessionOpened(sessionCaptor.capture());
        HubEndpointSession session = sessionCaptor.getValue();

        // 1. Client sends message using the PUBLIC API on the session
        HubMessage messageToSend =
                new HubMessage.Builder(1, new byte[] {1, 2, 3}).setResponseRequired(false).build();
        session.sendMessage(messageToSend);
        verify(mMockEndpointToken).sendMessage(eq(sessionId), eq(messageToSend), any());

        // 2. Incoming message from service
        HubMessage receivedMessage =
                new HubMessage.Builder(2, new byte[] {4, 5, 6}).setResponseRequired(true).build();
        receivedMessage.setMessageSequenceNumber(42);

        serviceCallback.onMessageReceived(sessionId, receivedMessage);

        // Verify message callback received it
        verify(mMockMessageCallback).onMessageReceived(eq(session), eq(receivedMessage));

        // Verify delivery status was sent back (since response was required)
        verify(mMockEndpointToken)
                .sendMessageDeliveryStatus(eq(sessionId), eq(42), eq((byte) ErrorCode.OK));
    }

    private HubEndpointInfo createMockDestinationInfo() {
        android.hardware.contexthub.EndpointId halId = new android.hardware.contexthub.EndpointId();
        halId.hubId = 1;
        halId.id = 3;

        android.hardware.contexthub.EndpointInfo halInfo =
                new android.hardware.contexthub.EndpointInfo();
        halInfo.id = halId;
        halInfo.type = 2; // APP
        halInfo.name = "dest-package";
        halInfo.version = 1;
        halInfo.tag = "dest-tag";
        halInfo.requiredPermissions = new String[0];
        halInfo.services = new android.hardware.contexthub.Service[0];
        halInfo.sharedDataSupportVersion = null;

        return new HubEndpointInfo(halInfo);
    }
}
