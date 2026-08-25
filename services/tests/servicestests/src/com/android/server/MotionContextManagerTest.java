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

package com.android.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.motioncontext.EventDeliveryReason;
import android.hardware.motioncontext.IMotionContext;
import android.hardware.motioncontext.IMotionContextCallback;
import android.hardware.motioncontext.IMotionContextClient;
import android.hardware.motioncontext.MotionEvent;
import android.hardware.motioncontext.MotionState;
import android.hardware.motioncontext.MotionSubscription;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.RejectedExecutionException;

/**
 * Test class for {@link MotionContextManager}.
 *
 * Build/Install/Run:
 * atest FrameworksServicesTests:com.android.server.MotionContextManagerTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MotionContextManagerTest {
    private MotionContextManager mMotionContextManager;

    @Mock
    private IMotionContext mMotionContextService;
    @Mock
    private IMotionContextClient mMotionContextClient;
    @Mock
    private MotionContextManager.ClientCallbacks mClientCallbacks;
    @Mock
    private IBinder mBinder;

    @Captor
    private ArgumentCaptor<IMotionContextCallback> mCallbackCaptor;
    @Captor
    private ArgumentCaptor<MotionSubscription[]> mSubscriptionCaptor;
    @Captor
    private ArgumentCaptor<IBinder.DeathRecipient> mDeathRecipientCaptor;

    private AutoCloseable mOpenMocks;

    @Before
    public void setUp() throws RemoteException {
        mOpenMocks = MockitoAnnotations.openMocks(this);
        when(mMotionContextService.asBinder()).thenReturn(mBinder);
        when(mMotionContextService.registerClient(mCallbackCaptor.capture()))
                .thenReturn(mMotionContextClient);

        mMotionContextManager =
                MotionContextManager.create(mClientCallbacks, Runnable::run, mMotionContextService);
    }

    @After
    public void tearDown() throws Exception {
        if (mOpenMocks != null) {
            mOpenMocks.close();
        }
    }

    @Test
    public void testCreate_registerClientThrowsRemoteException() throws RemoteException {
        // Use local mocks to avoid interference from setUp() interactions
        IMotionContext localMockService = mock(IMotionContext.class);
        IBinder localMockBinder = mock(IBinder.class);
        when(localMockService.asBinder()).thenReturn(localMockBinder);

        // Setup service to throw exception on registerClient
        when(localMockService.registerClient(any())).thenThrow(new RemoteException());

        // Create new instance
        MotionContextManager manager = MotionContextManager.create(mClientCallbacks,
                Runnable::run, localMockService);

        // Should be null
        assertNull(manager);
        verify(localMockBinder).unlinkToDeath(any(IBinder.DeathRecipient.class), eq(0));
    }

    @Test
    public void testCreate_registerClientReturnsNull() throws RemoteException {
        // Use local mocks to avoid interference from setUp() interactions
        IMotionContext localMockService = mock(IMotionContext.class);
        IBinder localMockBinder = mock(IBinder.class);
        when(localMockService.asBinder()).thenReturn(localMockBinder);

        // Setup service to return null on registerClient
        when(localMockService.registerClient(any())).thenReturn(null);

        // Create new instance
        MotionContextManager manager = MotionContextManager.create(mClientCallbacks,
                Runnable::run, localMockService);

        // Should be null
        assertNull(manager);
        verify(localMockBinder).unlinkToDeath(any(IBinder.DeathRecipient.class), eq(0));
    }

    @Test
    public void testCreate_linkToDeathThrowsRemoteException() throws RemoteException {
        // Use local mocks to avoid interference from setUp() interactions
        IMotionContext localMockService = mock(IMotionContext.class);
        IBinder localMockBinder = mock(IBinder.class);
        when(localMockService.asBinder()).thenReturn(localMockBinder);

        // Setup binder to throw exception on linkToDeath
        doThrow(new RemoteException()).when(localMockBinder).linkToDeath(any(), anyInt());

        // Create new instance
        MotionContextManager manager = MotionContextManager.create(mClientCallbacks,
                Runnable::run, localMockService);

        // Should be null
        assertNull(manager);

        // Verify registerClient was NOT called
        verify(localMockService, never()).registerClient(any());
    }

    @Test
    public void testSubscribeForState() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        verify(mMotionContextClient).configureMotionSubscription(mSubscriptionCaptor.capture(),
                anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(1, subscriptions.length);
        assertEquals(MotionState.STILL, subscriptions[0].targetState);
        assertEquals(1000, subscriptions[0].dwellTimeMs);
    }

    @Test
    public void testSubscribeForState_multipleStates() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        mMotionContextManager.subscribeForState(MotionState.LOCAL_MOTION, 2000);

        verify(mMotionContextClient, times(2))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        List<MotionSubscription[]> allSubscriptions = mSubscriptionCaptor.getAllValues();
        assertEquals(2, allSubscriptions.size());

        // First call should have 1 subscription
        MotionSubscription[] firstCallSubs = allSubscriptions.get(0);
        assertEquals(1, firstCallSubs.length);
        assertEquals(MotionState.STILL, firstCallSubs[0].targetState);
        assertEquals(1000, firstCallSubs[0].dwellTimeMs);

        // Second call should have 2 subscriptions
        MotionSubscription[] secondCallSubs = allSubscriptions.get(1);
        assertEquals(2, secondCallSubs.length);
        assertEquals(MotionState.STILL, secondCallSubs[0].targetState);
        assertEquals(MotionState.LOCAL_MOTION, secondCallSubs[1].targetState);
    }

    @Test
    public void testSubscribeForState_updateDwellTime() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        mMotionContextManager.subscribeForState(MotionState.STILL, 2000);

        verify(mMotionContextClient, times(2))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(1, subscriptions.length);
        assertEquals(MotionState.STILL, subscriptions[0].targetState);
        assertEquals(2000, subscriptions[0].dwellTimeMs);
    }

    @Test
    public void testUnsubscribeForState() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        mMotionContextManager.unsubscribeForState(MotionState.STILL);
        verify(mMotionContextClient, times(2))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(0, subscriptions.length);
    }

    @Test
    public void testUnsubscribeForState_notFound() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        mMotionContextManager.unsubscribeForState(MotionState.LOCAL_MOTION);

        verify(mMotionContextClient, times(2))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(1, subscriptions.length);
        assertEquals(MotionState.STILL, subscriptions[0].targetState);
    }

    @Test
    public void testUnsubscribe() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        mMotionContextManager.unsubscribe();
        verify(mMotionContextClient, times(2))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(0, subscriptions.length);
    }

    @Test
    public void testIsValid() {
        assertTrue(mMotionContextManager.isValid());
        mMotionContextManager.disable();
        assertFalse(mMotionContextManager.isValid());
    }

    @Test
    public void testDisable_unlinksDeathRecipient() {
        mMotionContextManager.disable();
        verify(mBinder).unlinkToDeath(any(IBinder.DeathRecipient.class), eq(0));
    }

    @Test
    public void testDisable_clearsSubscriptionsInHal() throws RemoteException {
        mMotionContextManager.disable();
        verify(mMotionContextClient, timeout(1000))
                .configureMotionSubscription(mSubscriptionCaptor.capture(), anyInt());
        MotionSubscription[] subscriptions = mSubscriptionCaptor.getValue();
        assertEquals(0, subscriptions.length);
    }

    @Test
    public void testOnMotionEvent() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.STILL;
        event.durationMs = 1500;
        event.sequenceNumber = 42;
        mCallbackCaptor.getValue().onMotionEvent(event);

        verify(mMotionContextClient).ackEvent(42);
        verify(mClientCallbacks).onMotionEvent(event);
    }

    @Test
    public void testOnMotionEvent_shortDuration() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.STILL;
        event.durationMs = 500;
        event.sequenceNumber = 43;
        mCallbackCaptor.getValue().onMotionEvent(event);

        verify(mMotionContextClient).ackEvent(43);
        verify(mClientCallbacks, never()).onMotionEvent(any());
    }

    @Test
    public void testOnMotionEvent_noSubscription() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.LOCAL_MOTION;
        event.durationMs = 1500;
        event.sequenceNumber = 44;
        mCallbackCaptor.getValue().onMotionEvent(event);

        verify(mMotionContextClient).ackEvent(44);
        verify(mClientCallbacks, never()).onMotionEvent(any());
    }

    @Test
    public void testOnMotionContextError() throws RemoteException {
        mCallbackCaptor.getValue().onMotionContextError((byte) 1, 123);
        verify(mClientCallbacks).onMotionContextError((byte) 1);
    }

    @Test
    public void testSubscribeForState_remoteExceptionCallsServiceError() throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        // Setup client to throw exception on next call
        doThrow(new RemoteException()).when(mMotionContextClient)
                .configureMotionSubscription(any(), anyInt());

        // Trigger another subscription to cause exception
        mMotionContextManager.subscribeForState(MotionState.LOCAL_MOTION, 2000);

        verify(mClientCallbacks).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_REMOTE_EXCEPTION);
    }

    @Test
    public void testOnBinderDied() throws RemoteException {
        verify(mBinder).linkToDeath(mDeathRecipientCaptor.capture(), anyInt());
        mDeathRecipientCaptor.getValue().binderDied();
        verify(mClientCallbacks).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_BINDER_DIED);
    }

    @Test
    public void testDisable_unlinkThrowsException() throws RemoteException {
        // Setup binder to throw exception on unlink
        when(mBinder.unlinkToDeath(any(), anyInt())).thenThrow(new NoSuchElementException());

        // Should not crash
        mMotionContextManager.disable();

        // Subscriptions should still be cleared (verified by not throwing/crashing)
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);
        verify(mClientCallbacks, never()).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_CLIENT_NULL);
    }

    @Test
    public void testOnBinderDied_afterDisable_doesNotCallServiceError() throws RemoteException {
        verify(mBinder).linkToDeath(mDeathRecipientCaptor.capture(), anyInt());
        mMotionContextManager.disable();
        mDeathRecipientCaptor.getValue().binderDied();
        verify(mClientCallbacks, never()).onServiceError(anyInt());
    }

    @Test
    public void testOnMotionContextError_afterDisable_isDropped() throws RemoteException {
        mMotionContextManager.disable();

        mCallbackCaptor.getValue().onMotionContextError((byte) 1, 123);
        verify(mClientCallbacks, never()).onMotionContextError(anyByte());
    }

    @Test
    public void testExecuteCallbackSafe_rejectedExecutionException() throws RemoteException {
        java.util.concurrent.Executor rejectingExecutor = r -> {
            throw new RejectedExecutionException();
        };
        MotionContextManager manager = MotionContextManager.create(mClientCallbacks,
                rejectingExecutor, mMotionContextService);

        // Ensure manager has a subscription so event isn't dropped early
        manager.subscribeForState(MotionState.STILL, 1000);

        // Trigger a callback, e.g. via onMotionEvent
        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.STILL;
        event.durationMs = 1500;
        event.sequenceNumber = 42;

        // Should not crash
        mCallbackCaptor.getValue().onMotionEvent(event);

        // Verify callback was NOT called (since it was rejected)
        verify(mClientCallbacks, never()).onMotionEvent(any());
    }

    @Test
    public void testExecuteCallbackSafe_runtimeException() throws RemoteException {
        // Setup ClientCallbacks to throw RuntimeException on onMotionEvent
        doThrow(new RuntimeException("Test Crash")).when(mClientCallbacks).onMotionEvent(any());

        // Ensure manager has a subscription so event isn't dropped early
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        // Trigger a callback via onMotionEvent
        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.STILL;
        event.durationMs = 1500;
        event.sequenceNumber = 42;

        // Should not crash the calling thread
        mCallbackCaptor.getValue().onMotionEvent(event);

        // Verify callback was actually called (and exception wrapped/absorbed)
        verify(mClientCallbacks).onMotionEvent(eq(event));
    }

    @Test
    public void testSubscribeForState_invalidState_triggersErrorCallback() {
        mMotionContextManager.subscribeForState((byte) 99, 1000);
        verify(mClientCallbacks).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_INVALID_ARGUMENT);
    }

    @Test
    public void testSubscribeForState_negativeDwellTime_triggersErrorCallback() {
        mMotionContextManager.subscribeForState(MotionState.STILL, -1);
        verify(mClientCallbacks).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_INVALID_ARGUMENT);
    }

    @Test
    public void testUnsubscribeForState_invalidState_triggersErrorCallback() {
        mMotionContextManager.unsubscribeForState((byte) 99);
        verify(mClientCallbacks).onServiceError(
                MotionContextManager.ClientCallbacks.ERROR_INVALID_ARGUMENT);
    }

    @Test
    public void testCreate_nullBinderReturnsNull() {
        IMotionContext localMockService = mock(IMotionContext.class);
        when(localMockService.asBinder()).thenReturn(null);

        MotionContextManager manager = MotionContextManager.create(mClientCallbacks,
                Runnable::run, localMockService);

        assertNull(manager);
    }

    @Test
    public void testOnMotionEvent_nullEvent_isDropped() throws RemoteException {
        mCallbackCaptor.getValue().onMotionEvent(null);

        verify(mMotionContextClient, never()).ackEvent(anyInt());
        verify(mClientCallbacks, never()).onMotionEvent(any());
    }

    @Test
    public void testOnMotionEvent_shortDurationConfiguredReason_isDropped()
            throws RemoteException {
        mMotionContextManager.subscribeForState(MotionState.STILL, 1000);

        MotionEvent event = new MotionEvent();
        event.currentState = MotionState.STILL;
        event.durationMs = 500;
        event.sequenceNumber = 45;
        event.deliveryReason = EventDeliveryReason.MOTION_SUBSCRIPTION_CONFIGURED;
        mCallbackCaptor.getValue().onMotionEvent(event);

        verify(mMotionContextClient).ackEvent(45);
        verify(mClientCallbacks, never()).onMotionEvent(any());
    }
}
