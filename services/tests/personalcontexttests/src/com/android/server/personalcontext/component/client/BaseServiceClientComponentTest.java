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

package com.android.server.personalcontext.component.client;

import static com.android.server.personalcontext.component.client.BaseServiceClientComponent.UNBIND_TIMEOUT_MS;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.personalcontext.IOpCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.test.TestLooper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.util.Slog;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.OperatingModeProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.Stack;
import java.util.UUID;
import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class BaseServiceClientComponentTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final BaseServiceClientComponent.Injector TEST_INJECTOR =
            new BaseServiceClientComponent.Injector() { };

    private static final int TEST_MAX_PENDING_CALLS = TEST_INJECTOR.getMaxPendingCalls();
    private static final long TEST_BINDER_CONNECTION_TIMEOUT_MS =
            TEST_INJECTOR.getBinderConnectionTimeoutMs();

    @Mock
    private Context mContext;
    private final FakeExecutor mFakeExecutor = new FakeExecutor();

    @Mock private UserHandle mUserHandle;
    @Mock private AccessController mAccessController;

    private TestLooper mTestLooper;
    private Handler mTestHandler;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mTestLooper = new TestLooper();
        mTestHandler = new Handler(mTestLooper.getLooper());
        doReturn(true).when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    private static class TestServiceClientComponent
            extends BaseServiceClientComponent<ITestService> {
        TestServiceClientComponent(
                Context context,
                AccessController accessController,
                UUID componentId,
                ServiceInfo serviceInfo,
                UserHandle userHandle,
                Executor executor,
                Handler handler) {
            super(
                    context,
                    accessController,
                    componentId,
                    serviceInfo,
                    userHandle,
                    executor,
                    handler,
                    new OperatingModeProvider(),
                    TEST_INJECTOR);
        }

        @Override
        protected ITestService getServiceWrapper(IBinder binder) {
            return ITestService.Stub.asInterface(binder);
        }

        public void runOp() {
            runWithScopedBinder((binder, opCallback) -> {
                try {
                    binder.runOp(getParcelComponentId(), opCallback);
                } catch (RemoteException e) {
                    Slog.w(TAG, this + " runOp() failed", e);
                }
            });
        }
    }

    private TestServiceClientComponent createComponent() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);
        return component;
    }

    private ServiceConnection connectComponent(TestServiceClientComponent component,
            ArrayDeque<IOpCallback> receivedCallbacks) {
        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.addFirst(opCallback);
            }
        };
        ServiceConnection connection = connectToService(component);
        connection.onServiceConnected(mock(ComponentName.class),
                testServiceBinder.asBinder());
        mFakeExecutor.runAll();
        return connection;
    }

    @Test
    @EnableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    public void unbindAfterAllCompletions_withDebounce() throws RemoteException {
        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();

        final TestServiceClientComponent component = createComponent();
        connectComponent(component, receivedCallbacks);

        assertThat(receivedCallbacks).hasSize(1);

        // Make another request, capture this callback as well.
        component.runOp();
        mFakeExecutor.runAll();
        assertThat(receivedCallbacks).hasSize(2);

        // Close one request, ensure binding connection left open.
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();
        verify(mContext, never()).unbindService(any());

        // Cancel last request, making sure that the connection is closed after debounce.
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();

        // Unbind is debounced, so it shouldn't happen immediately
        verify(mContext, never()).unbindService(any());

        // Advance time to trigger the debounced unbind
        mTestLooper.moveTimeForward(BaseServiceClientComponent.UNBIND_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext).unbindService(any());
    }


    @Test
    @EnableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    public void testDebouncedUnbind_reschedulesOnSubsequentStop() throws RemoteException {
        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final TestServiceClientComponent component = createComponent();
        connectComponent(component, receivedCallbacks);

        // Complete first operation, scheduling unbind at T+DEBOUNCE
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();

        // Advance time by one half a debounce
        mTestLooper.moveTimeForward((long) (UNBIND_TIMEOUT_MS * 0.5));
        mTestLooper.dispatchAll();

        // Start second operation
        component.runOp();
        mFakeExecutor.runAll();

        // Complete second operation, rescheduling unbind to T+(1.5*DEBOUNCE)
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();

        // Advance time by 3 / 5 a debounce (Total 11 tenths since first completion)
        mTestLooper.moveTimeForward((long) (UNBIND_TIMEOUT_MS * .6));
        mTestLooper.dispatchAll();

        // Verify unbind was not called (original unbind was cancelled)
        verify(mContext, never()).unbindService(any());

        // Advance time by 2 / 5 a debounce (One complete debounce since second completion)
        mTestLooper.moveTimeForward((long) (UNBIND_TIMEOUT_MS * .4));
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        // Verify unbind is now called
        verify(mContext).unbindService(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    public void unbindAfterAllCompletions_WithoutDebounce() throws RemoteException {
        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();

        final TestServiceClientComponent component = createComponent();
        connectComponent(component, receivedCallbacks);

        assertThat(receivedCallbacks).hasSize(1);

        // Make another request, capture this callback as well.
        component.runOp();
        mFakeExecutor.runAll();
        assertThat(receivedCallbacks).hasSize(2);

        // Close one request, ensure binding connection left open.
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();
        verify(mContext, never()).unbindService(any());

        // Cancel last request, making sure that the connection is closed after debounce.
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();

        // Verify unbind is now called.
        verify(mContext).unbindService(any());
    }

    @Test
    public void testBindOnRequest() {
        TestServiceClientComponent component = createComponent();
        component.runOp();
        mFakeExecutor.runAll();
        ArgumentCaptor<Intent> intentArgumentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext).bindServiceAsUser(intentArgumentCaptor.capture(), any(), anyInt(),
                eq(mUserHandle));
        assertThat(intentArgumentCaptor.getValue().getComponent())
                .isEqualTo(component.getServiceInfo().getComponentName());
    }

    @Test
    @DisableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    public void startAgainAfterExceptionInBindServiceAsUser() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        doThrow(new SecurityException("Test exception"))
                .doReturn(true)
                .when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // First attempt
        component.runOp();
        mFakeExecutor.runAll();

        // Second attempt
        component.runOp();
        mFakeExecutor.runAll();

        // bindServiceAsUser should be called twice
        verify(mContext, times(2)).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    @EnableFlags({
            Flags.FLAG_SERVICE_CLIENT_CLEANUP,
            Flags.FLAG_FORCE_STOP_CLIENT_UNBIND,
            Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND
    })
    public void startAgainAfterExceptionInBindServiceAsUser_withCleanupFlags() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final Stack<IOpCallback> receivedCallbacks = new Stack<>();

        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.push(opCallback);
            }
        };

        doThrow(new SecurityException("Test exception"))
                .doReturn(true)
                .when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // First attempt throws exception
        component.runOp();
        mFakeExecutor.runAll();

        // Verify unbindService was never called since bind threw an exception
        verify(mContext, never()).unbindService(any());

        // Second attempt succeeds
        clearInvocations(mContext);
        final ServiceConnection connection = connectToService(component);
        connection.onServiceConnected(mock(ComponentName.class), testServiceBinder.asBinder());
        mFakeExecutor.runAll();

        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());
        verify(mContext, never()).unbindService(any());
        // Original call was cleared on bind failure, only callback from 2nd attempt is run
        assertThat(receivedCallbacks).hasSize(1);
    }

    @EnableFlags(Flags.FLAG_SERVICE_CLIENT_CLEANUP)
    @DisableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    @Test
    public void testPendingCallbacksClearedOnBindFailure() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final Stack<IOpCallback> receivedCallbacks = new Stack<>();

        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.push(opCallback);
            }
        };

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // Attempt a connection.
        ServiceConnection connection = connectToService(component);

        // Connection fails.
        connection.onBindingDied(mock(ComponentName.class));
        mFakeExecutor.runAll();

        // Connect again, succeeds this time.
        clearInvocations(mContext);
        ServiceConnection connection2 = connectToService(component);
        connection2.onServiceConnected(mock(ComponentName.class), testServiceBinder.asBinder());
        mFakeExecutor.runAll();

        // Original call was cleared when the connection failed, only the callback from the second
        // connection is run.
        assertThat(receivedCallbacks).hasSize(1);
    }

    @EnableFlags(Flags.FLAG_SERVICE_CLIENT_CLEANUP)
    @EnableFlags(Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND)
    @Test
    public void testPendingCallbacksClearedOnBindFailureAfterDebounce() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final Stack<IOpCallback> receivedCallbacks = new Stack<>();

        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.push(opCallback);
            }
        };

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // Attempt a connection.
        ServiceConnection connection = connectToService(component);

        // Connection fails.
        connection.onBindingDied(mock(ComponentName.class));

        mFakeExecutor.runAll();

        // Forward through debounce to unbind.
        mTestLooper.moveTimeForward(BaseServiceClientComponent.UNBIND_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        // Connect again, succeeds this time.
        clearInvocations(mContext);
        ServiceConnection connection2 = connectToService(component);
        connection2.onServiceConnected(mock(ComponentName.class), testServiceBinder.asBinder());
        mFakeExecutor.runAll();

        // Original call was cleared when the connection failed, only the callback from the second
        // connection is run.
        assertThat(receivedCallbacks).hasSize(1);
    }

    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND})
    @DisableFlags(Flags.FLAG_FORCE_STOP_CLIENT_UNBIND)
    @Test
    public void testBindReturnsFalse_forceStopFlagOff_stateNotCleared() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        // bindServiceAsUser returns false.
        doReturn(false).when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // Attempt a connection.
        component.runOp();
        mFakeExecutor.runAll();

        // Service bind attempted
        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());

        // Second attempt does not reset state and so bindServiceAsUser is not called again
        component.runOp();
        mFakeExecutor.runAll();
        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @EnableFlags({
        Flags.FLAG_SERVICE_CLIENT_CLEANUP,
        Flags.FLAG_FORCE_STOP_CLIENT_UNBIND,
        Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND
    })
    @Test
    public void testBindReturnsFalse_stateReset() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        // bindServiceAsUser returns false.
        doReturn(false).when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        final TestServiceClientComponent component = new TestServiceClientComponent(
                mContext,
                mAccessController,
                UUID.randomUUID(),
                serviceInfo,
                mUserHandle,
                mFakeExecutor,
                mTestHandler);

        // Attempt a connection.
        component.runOp();
        mFakeExecutor.runAll();

        // Service bind attempted
        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        // Second attempt should call bindServiceAsUser again because state has been reset
        component.runOp();
        mFakeExecutor.runAll();
        verify(mContext, times(2)).bindServiceAsUser(any(), any(), anyInt(), any());
        verify(mContext, never()).unbindService(any());
    }

    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND})
    @DisableFlags(Flags.FLAG_FORCE_STOP_CLIENT_UNBIND)
    @Test
    public void testBindingDied_forceStopFlagOff_stateNotCleared() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final TestServiceClientComponent component = createComponent();

        // Connect and start an operation (creates an active callback)
        ServiceConnection connection = connectComponent(component, receivedCallbacks);
        assertThat(receivedCallbacks).hasSize(1);

        // Binding died
        connection.onBindingDied(mock(ComponentName.class));
        mFakeExecutor.runAll();

        // Unbind does not happen immediately
        verify(mContext, never()).unbindService(any());

        // Second attempt does not reset state and so bindServiceAsUser is not called again
        connectComponent(component, receivedCallbacks);
        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @EnableFlags({
            Flags.FLAG_SERVICE_CLIENT_CLEANUP,
            Flags.FLAG_FORCE_STOP_CLIENT_UNBIND,
            Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND
    })
    @Test
    public void testBindingDied_stateReset() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final TestServiceClientComponent component = createComponent();

        // Connect and start an operation (creates an active callback)
        ServiceConnection connection = connectComponent(component, receivedCallbacks);
        assertThat(receivedCallbacks).hasSize(1);

        // Binding died
        connection.onBindingDied(mock(ComponentName.class));
        mFakeExecutor.runAll();

        // Unbind happens immediately
        verify(mContext).unbindService(any());

        // Try to connect again, it should call bindServiceAsUser again because state was reset
        clearInvocations(mContext);
        connectComponent(component, receivedCallbacks);
        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_UNBIND_ON_UNREGISTER)
    public void testRelease_unbindOnUnregisterEnabled_notBound_doesNotUnbind() {
        final TestServiceClientComponent component = createComponent();

        component.release();
        mFakeExecutor.runAll();

        verify(mContext, never()).unbindService(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_UNBIND_ON_UNREGISTER)
    public void testRelease_unbindOnUnregisterEnabled_isBound_unbinds() {
        final TestServiceClientComponent component = createComponent();
        connectToService(component);

        component.release();
        mFakeExecutor.runAll();

        verify(mContext).unbindService(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_UNBIND_ON_UNREGISTER)
    public void testRelease_unbindOnUnregisterEnabled_cancelsPendingDebouncedUnbind()
            throws RemoteException {
        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final TestServiceClientComponent component = createComponent();
        connectComponent(component, receivedCallbacks);

        // Complete operation, scheduling debounced unbind
        receivedCallbacks.removeFirst().signalCompletion();
        mFakeExecutor.runAll();

        // Release component before debounce timeout
        component.release();
        mFakeExecutor.runAll();

        verify(mContext, times(1)).unbindService(any());

        // Fast forward past unbind timeout; should not unbind again
        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS * 2);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext, times(1)).unbindService(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_CLIENT_MEMORY_LEAK_FIX)
    public void testMaxPendingCalls_dropsNewCallsWhenExceeded() {
        final TestServiceClientComponent component = createComponent();
        final int totalCalls = TEST_MAX_PENDING_CALLS + 2;

        // Queue calls exceeding the max.
        for (int i = 0; i < totalCalls; i++) {
            component.runOp();
        }
        mFakeExecutor.runAll();

        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.add(opCallback);
            }
        };

        final ArgumentCaptor<ServiceConnection> connectionCaptor = ArgumentCaptor.forClass(
                ServiceConnection.class);
        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());
        connectionCaptor.getValue().onServiceConnected(mock(ComponentName.class),
                testServiceBinder.asBinder());
        mFakeExecutor.runAll();

        // Exactly TEST_MAX_PENDING_CALLS should have been executed, newer calls have been dropped.
        assertThat(receivedCallbacks).hasSize(TEST_MAX_PENDING_CALLS);
    }

    @Test
    @DisableFlags(Flags.FLAG_CLIENT_MEMORY_LEAK_FIX)
    public void testMaxPendingCalls_flagDisabled_doesNotDropNewCalls() {
        final TestServiceClientComponent component = createComponent();
        final int totalCalls = TEST_MAX_PENDING_CALLS + 2;

        // Queue calls exceeding the max.
        for (int i = 0; i < totalCalls; i++) {
            component.runOp();
        }
        mFakeExecutor.runAll();

        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final ITestService.Stub testServiceBinder = new ITestService.Stub() {
            @Override
            public void runOp(ParcelUuid componentId, IOpCallback opCallback) {
                receivedCallbacks.add(opCallback);
            }
        };

        final ArgumentCaptor<ServiceConnection> connectionCaptor = ArgumentCaptor.forClass(
                ServiceConnection.class);
        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());
        connectionCaptor.getValue().onServiceConnected(mock(ComponentName.class),
                testServiceBinder.asBinder());
        mFakeExecutor.runAll();

        // When flag is disabled, all calls should be dispatched
        assertThat(receivedCallbacks).hasSize(totalCalls);
    }

    @Test
    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_CLIENT_MEMORY_LEAK_FIX})
    public void testBindWatchdogTimeout_triggersForceStopWhenNotConnected() {
        final TestServiceClientComponent component = createComponent();

        component.runOp();
        mFakeExecutor.runAll();

        // Verify bindServiceAsUser was called
        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());
        verify(mContext, never()).unbindService(any());

        // Timeout the bind call.
        mTestLooper.moveTimeForward(TEST_BINDER_CONNECTION_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        // Force stop should unbind the service
        verify(mContext).unbindService(any());
    }

    @Test
    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_CLIENT_MEMORY_LEAK_FIX})
    public void testBindWatchdogTimeout_cancelledOnServiceConnected() {
        final ArrayDeque<IOpCallback> receivedCallbacks = new ArrayDeque<>();
        final TestServiceClientComponent component = createComponent();

        connectComponent(component, receivedCallbacks);

        // Timeout the bind call.
        mTestLooper.moveTimeForward(TEST_BINDER_CONNECTION_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        // Because service connected, timeout was cancelled and unbind was not called
        verify(mContext, never()).unbindService(any());
    }

    @Test
    public void testStart_defaultAllowsBackgroundActivityStarts() {
        final TestServiceClientComponent component = createComponent();

        component.runOp();
        mFakeExecutor.runAll();

        verify(mContext)
                .bindServiceAsUser(
                        any(),
                        any(),
                        eq(
                                Context.BIND_AUTO_CREATE
                                        | Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS),
                        any());
    }

    @Test
    public void testStart_disallowBackgroundActivityStarts_omitsFlag() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.foo.bar";
        serviceInfo.name = "baz";

        final TestServiceClientComponent component =
                new TestServiceClientComponent(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        mFakeExecutor,
                        mTestHandler) {
                    @Override
                    protected boolean allowBackgroundActivityStarts() {
                        return false;
                    }
                };

        component.runOp();
        mFakeExecutor.runAll();

        verify(mContext).bindServiceAsUser(any(), any(), eq(Context.BIND_AUTO_CREATE), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND})
    public void testAcquireKeepAliveLease_keepsServiceBoundUntilClosed() throws Exception {
        final TestServiceClientComponent component = createComponent();

        final AutoCloseable lease = component.acquireKeepAliveLease(UUID.randomUUID());
        mFakeExecutor.runAll();

        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());
        verify(mContext, never()).unbindService(any());

        // Fast forward past unbind debounce timeout
        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS * 2);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        // Still bound while lease is held
        verify(mContext, never()).unbindService(any());

        // Close the lease
        lease.close();
        mFakeExecutor.runAll();

        // Move past unbind timeout after lease is released
        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext).unbindService(any());
    }

    @Test
    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND})
    public void testAcquireKeepAliveLease_multipleLeases_unbindsOnLastLease() throws Exception {
        final TestServiceClientComponent component = createComponent();

        final AutoCloseable lease1 = component.acquireKeepAliveLease(UUID.randomUUID());
        final AutoCloseable lease2 = component.acquireKeepAliveLease(UUID.randomUUID());
        mFakeExecutor.runAll();

        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());

        // Close lease1, lease2 still held
        lease1.close();
        mFakeExecutor.runAll();

        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS * 2);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext, never()).unbindService(any());

        // Close lease2 (last lease)
        lease2.close();
        mFakeExecutor.runAll();

        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext, times(1)).unbindService(any());
    }

    @Test
    @EnableFlags({Flags.FLAG_SERVICE_CLIENT_CLEANUP, Flags.FLAG_DEBOUNCE_COMPONENT_SERVICE_UNBIND})
    public void testAcquireKeepAliveLease_immediateClose_unbindsService() throws Exception {
        final TestServiceClientComponent component = createComponent();

        final AutoCloseable lease = component.acquireKeepAliveLease(UUID.randomUUID());
        lease.close();

        mFakeExecutor.runAll();

        verify(mContext, times(1)).bindServiceAsUser(any(), any(), anyInt(), any());

        mTestLooper.moveTimeForward(UNBIND_TIMEOUT_MS);
        mTestLooper.dispatchAll();
        mFakeExecutor.runAll();

        verify(mContext, times(1)).unbindService(any());
    }

    private ServiceConnection connectToService(TestServiceClientComponent component) {
        component.runOp();
        mFakeExecutor.runAll();
        final ArgumentCaptor<ServiceConnection> connectionCaptor = ArgumentCaptor.forClass(
                ServiceConnection.class);
        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());
        return connectionCaptor.getValue();
    }

    private static class FakeExecutor implements Executor {
        private final Queue<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            mQueue.add(command);
        }

        public void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove().run();
            }
        }

        public void clearAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove();
            }
        }
    }
}
