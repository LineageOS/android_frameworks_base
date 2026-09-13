/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.ambientcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.PendingIntent;
import android.app.ambientcontext.AmbientContextEvent;
import android.app.ambientcontext.AmbientContextEventRequest;
import android.app.ambientcontext.AmbientContextManager;
import android.app.ambientcontext.IAmbientContextObserver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.RemoteCallback;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.ambientcontext.AmbientContextDetectionResult;
import android.service.ambientcontext.AmbientContextDetectionServiceStatus;
import android.service.ambientcontext.IAmbientContextDetectionService;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;

import com.android.server.ambientcontext.AmbientContextManagerPerUserService.ServiceType;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.List;

/**
 * Unit test for {@link AmbientContextManagerService}.
 * atest FrameworksServicesTests:AmbientContextManagerServiceTest
 */
public class AmbientContextManagerServiceTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public static final String SYSTEM_PACKAGE_NAME = "com.android.frameworks.servicestests";
    private static final int USER_ID = UserHandle.USER_SYSTEM;

    @SmallTest
    @Test
    public void testClientRequest() {
        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        Intent intent = new Intent();
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0,
                intent, PendingIntent.FLAG_IMMUTABLE);
        IAmbientContextObserver observer = new IAmbientContextObserver.Stub() {
            @Override
            public void onEvents(List<AmbientContextEvent> events) {
            }

            @Override
            public void onRegistrationComplete(int statusCode) {
            }
        };
        AmbientContextManagerService.ClientRequest clientRequest =
                new AmbientContextManagerService.ClientRequest(USER_ID, request,
                        pendingIntent.getCreatorPackage(), observer);

        assertThat(clientRequest.getRequest()).isEqualTo(request);
        assertThat(clientRequest.getPackageName()).isEqualTo(SYSTEM_PACKAGE_NAME);
        assertThat(clientRequest.getObserver()).isEqualTo(observer);
        assertThat(clientRequest.hasUserId(USER_ID)).isTrue();
        assertThat(clientRequest.hasUserId(-1)).isFalse();
        assertThat(clientRequest.hasUserIdAndPackageName(USER_ID, SYSTEM_PACKAGE_NAME)).isTrue();
        assertThat(clientRequest.hasUserIdAndPackageName(-1, SYSTEM_PACKAGE_NAME)).isFalse();
        assertThat(clientRequest.hasUserIdAndPackageName(USER_ID, "random.package.name"))
                .isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultRemoteDetectionService_shouldDeferUnbindOnCrash_flagEnabled() {
        ComponentName componentName = new ComponentName("com.example", "com.example.Service");
        DefaultRemoteAmbientContextDetectionService service =
                new DefaultRemoteAmbientContextDetectionService(
                        InstrumentationRegistry.getTargetContext(), componentName, USER_ID);
        try {
            assertThat(service.shouldDeferUnbindOnCrash()).isTrue();
        } finally {
            service.unbind();
        }
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultRemoteDetectionService_shouldDeferUnbindOnCrash_flagDisabled() {
        ComponentName componentName = new ComponentName("com.example", "com.example.Service");
        DefaultRemoteAmbientContextDetectionService service =
                new DefaultRemoteAmbientContextDetectionService(
                        InstrumentationRegistry.getTargetContext(), componentName, USER_ID);
        try {
            assertThat(service.shouldDeferUnbindOnCrash()).isFalse();
        } finally {
            service.unbind();
        }
    }

    @SmallTest
    @Test
    public void testDefaultRemoteDetectionService_connectionListener() {
        ComponentName componentName = new ComponentName("com.example", "com.example.Service");
        boolean[] connected = new boolean[]{false};
        DefaultRemoteAmbientContextDetectionService service =
                new DefaultRemoteAmbientContextDetectionService(
                        InstrumentationRegistry.getTargetContext(), componentName, USER_ID,
                        () -> connected[0] = true);
        try {
            IAmbientContextDetectionService mockBinderService =
                    new IAmbientContextDetectionService.Stub() {
                        @Override
                        public void startDetection(
                                AmbientContextEventRequest request, String packageName,
                                RemoteCallback detectionResultCallback,
                                RemoteCallback statusCallback) {}

                        @Override
                        public void stopDetection(String packageName) {}

                        @Override
                        public void queryServiceStatus(
                                int[] eventTypes, String packageName,
                                RemoteCallback statusCallback) {}
                    };

            service.onServiceConnectionStatusChanged(mockBinderService, false);
            assertThat(connected[0]).isFalse();

            // Initial connection should not trigger listener
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            assertThat(connected[0]).isFalse();

            // Reconnection should trigger listener
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            assertThat(connected[0]).isTrue();

            connected[0] = false;
            service.setConnectionListener(null);
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            assertThat(connected[0]).isFalse();
        } finally {
            service.unbind();
        }
    }

    @SmallTest
    @Test
    public void testDefaultRemoteDetectionService_setConnectionListener_notifiedOnReconnection() {
        ComponentName componentName = new ComponentName("com.example", "com.example.Service");
        DefaultRemoteAmbientContextDetectionService service =
                new DefaultRemoteAmbientContextDetectionService(
                        InstrumentationRegistry.getTargetContext(), componentName, USER_ID);
        try {
            RemoteAmbientDetectionService.ConnectionListener mockListener =
                    mock(RemoteAmbientDetectionService.ConnectionListener.class);
            service.setConnectionListener(mockListener);

            IAmbientContextDetectionService mockBinderService =
                    mock(IAmbientContextDetectionService.class);

            // Initial connection should not trigger listener
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            verify(mockListener, never()).onServiceConnected();

            // Reconnection should trigger listener
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            verify(mockListener).onServiceConnected();

            // Disconnect and verify no extra calls
            service.onServiceConnectionStatusChanged(mockBinderService, false);
            verify(mockListener).onServiceConnected();

            // Clearing listener stops notifications on subsequent reconnection
            service.setConnectionListener(null);
            service.onServiceConnectionStatusChanged(mockBinderService, true);
            verify(mockListener).onServiceConnected();
        } finally {
            service.unbind();
        }
    }

    @SmallTest
    @Test
    public void testRemoteAmbientDetectionService_defaultSetConnectionListener() {
        RemoteAmbientDetectionService service = new RemoteAmbientDetectionService() {
            @Override
            public void startDetection(
                    AmbientContextEventRequest request, String packageName,
                    RemoteCallback detectionResultCallback, RemoteCallback statusCallback) {}

            @Override
            public void stopDetection(String packageName) {}

            @Override
            public void queryServiceStatus(
                    int[] eventTypes, String packageName, RemoteCallback callback) {}

            @Override
            public void dump(String prefix, java.io.PrintWriter pw) {}

            @Override
            public void unbind() {}
        };
        // Verify default method on interface is a callable no-op without throwing
        service.setConnectionListener(() -> {});
        service.setConnectionListener(null);
    }

    @SmallTest
    @Test
    public void testDefaultPerUserService_ensureRemoteServiceInitiated_and_clearRemoteService() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                spy(new TestAmbientContextManagerService(context, null));
        Object lock = new Object();
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, lock, USER_ID,
                        ServiceType.DEFAULT,
                        "com.example/.TestService");

        assertThat(perUserService.getRemoteService()).isNull();

        // Clear when already null should be a no-op
        perUserService.clearRemoteService();
        assertThat(perUserService.getRemoteService()).isNull();

        // Ensure remote service is initiated
        perUserService.ensureRemoteServiceInitiated();
        RemoteAmbientDetectionService remoteService = perUserService.getRemoteService();
        assertThat(remoteService).isNotNull();

        // Second call should be a no-op (keep same instance)
        perUserService.ensureRemoteServiceInitiated();
        assertThat(perUserService.getRemoteService()).isSameInstanceAs(remoteService);

        // Verify the connection listener notifies master
        DefaultRemoteAmbientContextDetectionService defaultRemoteService =
                (DefaultRemoteAmbientContextDetectionService) remoteService;
        try {
            IAmbientContextDetectionService mockBinder =
                    mock(IAmbientContextDetectionService.class);
            // Initial connection: does not notify master
            defaultRemoteService.onServiceConnectionStatusChanged(mockBinder, true);
            verify(master, never()).onRemoteServiceConnected(USER_ID);

            // Reconnection: notifies master
            defaultRemoteService.onServiceConnectionStatusChanged(mockBinder, true);
            verify(master).onRemoteServiceConnected(USER_ID);

            // Clear remote service clears listener and nulls reference
            perUserService.clearRemoteService();
            assertThat(perUserService.getRemoteService()).isNull();

            // After clear, connection event should not notify master again
            defaultRemoteService.onServiceConnectionStatusChanged(mockBinder, true);
            verify(master).onRemoteServiceConnected(USER_ID); // still only 1 invocation
        } finally {
            defaultRemoteService.unbind();
        }
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void
            testDefaultPerUserService_recreatedService_initialConnectionDoesNotTriggerRestore() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                spy(new TestAmbientContextManagerService(context, null));
        Object lock = new Object();
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, lock, USER_ID,
                        ServiceType.DEFAULT,
                        "com.example/.TestService");

        // Initial setup and connection
        synchronized (perUserService.mLock) {
            perUserService.ensureRemoteServiceInitiated();
        }
        DefaultRemoteAmbientContextDetectionService firstService =
                (DefaultRemoteAmbientContextDetectionService) perUserService.getRemoteService();
        IAmbientContextDetectionService mockBinder =
                mock(IAmbientContextDetectionService.class);
        try {
            // Initial connection of the first instance does not trigger restore
            firstService.onServiceConnectionStatusChanged(mockBinder, true);
            verify(master, never()).onRemoteServiceConnected(USER_ID);

            // Reconnection of the first instance triggers restore
            firstService.onServiceConnectionStatusChanged(mockBinder, true);
            verify(master, times(1)).onRemoteServiceConnected(USER_ID);

            // Clear remote service (e.g. on package restart/update)
            perUserService.clearRemoteService();
            assertThat(perUserService.getRemoteService()).isNull();

            // Re-initiate creates a new connector instance
            synchronized (perUserService.mLock) {
                perUserService.ensureRemoteServiceInitiated();
            }
            DefaultRemoteAmbientContextDetectionService secondService =
                    (DefaultRemoteAmbientContextDetectionService) perUserService.getRemoteService();
            assertThat(secondService).isNotNull();
            assertThat(secondService).isNotSameInstanceAs(firstService);

            try {
                // Initial connection of the NEW instance must NOT trigger a second restore
                secondService.onServiceConnectionStatusChanged(mockBinder, true);
                verify(master, times(1)).onRemoteServiceConnected(USER_ID);

                // True reconnection of the NEW instance does trigger restore
                secondService.onServiceConnectionStatusChanged(mockBinder, true);
                verify(master, times(2)).onRemoteServiceConnected(USER_ID);
            } finally {
                secondService.unbind();
            }
        } finally {
            firstService.unbind();
        }
    }

    @SmallTest
    @Test
    public void testPerUserService_getServiceComponentName() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService = new TestPerUserService(master, new Object(), USER_ID);
        assertThat(perUserService.getServiceComponentName())
                .isEqualTo(perUserService.getComponentName());

        TestPerUserService perUserServiceWithNullComponent =
                new TestPerUserService(master, new Object(), USER_ID) {
                    @Override
                    ComponentName getComponentName() {
                        return null;
                    }
                };
        assertThat(perUserServiceWithNullComponent.getServiceComponentName()).isNull();

        DefaultAmbientContextManagerPerUserService defaultPerUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID, ServiceType.DEFAULT,
                        "com.example/.TestService");
        assertThat(defaultPerUserService.getServiceComponentName())
                .isEqualTo(defaultPerUserService.getComponentName());
        assertThat(defaultPerUserService.getServiceComponentName())
                .isEqualTo(new ComponentName("com.example", "com.example.TestService"));

        WearableAmbientContextManagerPerUserService wearablePerUserService =
                new WearableAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID, ServiceType.WEARABLE,
                        "com.wearable/.WearableService");
        assertThat(wearablePerUserService.getServiceComponentName())
                .isEqualTo(wearablePerUserService.getComponentName());
        assertThat(wearablePerUserService.getServiceComponentName())
                .isEqualTo(new ComponentName("com.wearable", "com.wearable.WearableService"));
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultPerUserService_clearRemoteService_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.DEFAULT,
                        "com.default/.DefaultService");
        DefaultRemoteAmbientContextDetectionService mockRemoteService =
                mock(DefaultRemoteAmbientContextDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;

        perUserService.clearRemoteService();

        verify(mockRemoteService).setConnectionListener(null);
        verify(mockRemoteService).unbind();
        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultPerUserService_clearRemoteService_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.DEFAULT,
                        "com.default/.DefaultService");
        DefaultRemoteAmbientContextDetectionService mockRemoteService =
                mock(DefaultRemoteAmbientContextDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;

        perUserService.clearRemoteService();

        verify(mockRemoteService).setConnectionListener(null);
        verify(mockRemoteService, never()).unbind();
        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultPerUserService_clearRemoteService_nullRemoteService_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.DEFAULT,
                        "com.default/.DefaultService");
        perUserService.mRemoteService = null;

        perUserService.clearRemoteService();

        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testDefaultPerUserService_clearRemoteService_nullRemoteService_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.DEFAULT,
                        "com.default/.DefaultService");
        perUserService.mRemoteService = null;

        perUserService.clearRemoteService();

        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testWearablePerUserService_clearRemoteService_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        WearableAmbientContextManagerPerUserService perUserService =
                new WearableAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.WEARABLE,
                        "com.wearable/.WearableService");
        RemoteWearableSensingService mockRemoteService =
                mock(RemoteWearableSensingService.class);
        perUserService.mRemoteService = mockRemoteService;

        perUserService.clearRemoteService();

        verify(mockRemoteService).unbind();
        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testWearablePerUserService_clearRemoteService_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        WearableAmbientContextManagerPerUserService perUserService =
                new WearableAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.WEARABLE,
                        "com.wearable/.WearableService");
        RemoteWearableSensingService mockRemoteService =
                mock(RemoteWearableSensingService.class);
        perUserService.mRemoteService = mockRemoteService;

        perUserService.clearRemoteService();

        verify(mockRemoteService, never()).unbind();
        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testWearablePerUserService_clearRemoteService_nullRemoteService_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        WearableAmbientContextManagerPerUserService perUserService =
                new WearableAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.WEARABLE,
                        "com.wearable/.WearableService");
        perUserService.mRemoteService = null;

        perUserService.clearRemoteService();

        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testWearablePerUserService_clearRemoteService_nullRemoteService_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        WearableAmbientContextManagerPerUserService perUserService =
                new WearableAmbientContextManagerPerUserService(
                        master, new Object(), USER_ID,
                        ServiceType.WEARABLE,
                        "com.wearable/.WearableService");
        perUserService.mRemoteService = null;

        perUserService.clearRemoteService();

        assertThat(perUserService.getRemoteService()).isNull();
    }

    @SmallTest
    @Test
    public void testPerUserService_restoreDetection_withRemoteService() throws Exception {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        Object lock = new Object();
        TestPerUserService perUserService = new TestPerUserService(master, lock, USER_ID);
        RemoteAmbientDetectionService mockRemoteService =
                mock(RemoteAmbientDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();

        perUserService.restoreDetection(request, SYSTEM_PACKAGE_NAME);

        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        ArgumentCaptor<RemoteCallback> statusCaptor =
                ArgumentCaptor.forClass(RemoteCallback.class);
        ArgumentCaptor<RemoteCallback> resultCaptor =
                ArgumentCaptor.forClass(RemoteCallback.class);

        verify(mockRemoteService).startDetection(
                eq(request),
                eq(SYSTEM_PACKAGE_NAME),
                resultCaptor.capture(),
                statusCaptor.capture());

        // Test status callback lambda execution
        AmbientContextDetectionServiceStatus serviceStatus =
                new AmbientContextDetectionServiceStatus.Builder(SYSTEM_PACKAGE_NAME)
                        .setStatusCode(AmbientContextManager.STATUS_SUCCESS)
                        .build();
        Bundle statusBundle = new Bundle();
        statusBundle.putParcelable(
                AmbientContextDetectionServiceStatus.STATUS_RESPONSE_BUNDLE_KEY,
                serviceStatus);
        statusCaptor.getValue().sendResult(statusBundle);

        // Test detection result callback execution
        IAmbientContextObserver observer = mock(IAmbientContextObserver.class);
        master.newClientAdded(USER_ID, request, SYSTEM_PACKAGE_NAME, observer);

        Bundle resultBundle = new Bundle();
        AmbientContextDetectionResult detectionResult =
                new AmbientContextDetectionResult.Builder(SYSTEM_PACKAGE_NAME)
                        .addEvent(new AmbientContextEvent.Builder()
                                .setEventType(AmbientContextEvent.EVENT_COUGH)
                                .build())
                        .build();
        resultBundle.putParcelable(
                AmbientContextDetectionResult.RESULT_RESPONSE_BUNDLE_KEY,
                detectionResult);
        resultCaptor.getValue().sendResult(resultBundle);

        verify(observer).onEvents(any());
    }

    @SmallTest
    @Test
    public void testPerUserService_restoreDetection_withoutRemoteService() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        Object lock = new Object();
        TestPerUserService perUserService = new TestPerUserService(master, lock, USER_ID);
        perUserService.mRemoteService = null;

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();

        // Should log warning and not throw exception
        perUserService.restoreDetection(request, SYSTEM_PACKAGE_NAME);
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testPerUserService_setUpServiceIfNeeded_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        Object lock = new Object();
        TestPerUserService perUserService = new TestPerUserService(master, lock, USER_ID);

        synchronized (lock) {
            assertThat(perUserService.setUpServiceIfNeeded()).isTrue();
        }
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testPerUserService_setUpServiceIfNeeded_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        Object lock = new Object();
        TestPerUserService perUserService = new TestPerUserService(master, lock, USER_ID);

        synchronized (lock) {
            assertThat(perUserService.setUpServiceIfNeeded()).isFalse();
        }
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testPerUserService_setUpServiceIfNeeded_nullComponentName() {
        Context context = InstrumentationRegistry.getTargetContext();
        AmbientContextManagerService master =
                new TestAmbientContextManagerService(context, null);
        Object lock = new Object();
        TestPerUserService perUserService = new TestPerUserService(master, lock, USER_ID) {
            @Override
            ComponentName getComponentName() {
                return null;
            }
        };

        synchronized (lock) {
            assertThat(perUserService.setUpServiceIfNeeded()).isFalse();
        }
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_withClientRequest() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        // Simulate stale remote service before package restart
        RemoteAmbientDetectionService staleRemoteService =
                mock(RemoteAmbientDetectionService.class);
        perUserService.mRemoteService = staleRemoteService;

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isTrue();
        assertThat(perUserService.mRemoteService).isNull();
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        assertThat(perUserService.mRestoreDetectionCalled).isTrue();

        // Reset and simulate stale remote service before package update
        perUserService.mClearRemoteServiceCalled = false;
        perUserService.mEnsureInitiatedCalled = false;
        perUserService.mRestoreDetectionCalled = false;
        perUserService.mRemoteService = staleRemoteService;
        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isTrue();
        assertThat(perUserService.mRemoteService).isNull();
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        assertThat(perUserService.mRestoreDetectionCalled).isTrue();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_withoutClientRequest() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);
        perUserService.mRemoteService = mock(RemoteAmbientDetectionService.class);

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();
        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_wearableOnly() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest wearableRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_VENDOR_WEARABLE_START)
                .build();
        service.newClientAdded(
                USER_ID, wearableRequest, SYSTEM_PACKAGE_NAME,
                mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();
        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_diffUserRequest() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID + 10, request, SYSTEM_PACKAGE_NAME,
                mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();
        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_serviceSetupFails() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        perUserService.mSetUpServiceResult = false;
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();
        assertThat(perUserService.mRestoreDetectionCalled).isFalse();

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isFalse();
        assertThat(perUserService.mEnsureInitiatedCalled).isFalse();
        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestarted_flagEnabled_mixedClientRequest() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest mixedRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .addEventType(AmbientContextEvent.EVENT_VENDOR_WEARABLE_START)
                .build();
        service.newClientAdded(
                USER_ID, mixedRequest, SYSTEM_PACKAGE_NAME,
                mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isTrue();
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        assertThat(perUserService.mRestoreDetectionCalled).isTrue();

        perUserService.mClearRemoteServiceCalled = false;
        perUserService.mEnsureInitiatedCalled = false;
        perUserService.mRestoreDetectionCalled = false;

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isTrue();
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        assertThat(perUserService.mRestoreDetectionCalled).isTrue();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestarted_flagEnabled_multipleRequestsMatchSecond() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest wearableRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_VENDOR_WEARABLE_START)
                .build();
        service.newClientAdded(
                USER_ID, wearableRequest, "wearable.package",
                mock(IAmbientContextObserver.class));

        AmbientContextEventRequest otherUserRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID + 10, otherUserRequest, "other.package",
                mock(IAmbientContextObserver.class));

        AmbientContextEventRequest matchingRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, matchingRequest, SYSTEM_PACKAGE_NAME,
                mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mClearRemoteServiceCalled).isTrue();
        assertThat(perUserService.mEnsureInitiatedCalled).isTrue();
        assertThat(perUserService.mRestoreDetectionCalled).isTrue();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestarted_flagEnabled_defaultPerUserService() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        DefaultAmbientContextManagerPerUserService perUserService =
                new DefaultAmbientContextManagerPerUserService(
                        service, service.getLock(), USER_ID,
                        ServiceType.DEFAULT,
                        "com.default/.DefaultService");
        service.setTestPerUserService(perUserService);

        DefaultRemoteAmbientContextDetectionService mockRemoteService =
                mock(DefaultRemoteAmbientContextDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }

        verify(mockRemoteService).setConnectionListener(null);
        verify(mockRemoteService).unbind();
        assertThat(perUserService.getRemoteService()).isNotNull();
        assertThat(perUserService.getRemoteService()).isNotSameInstanceAs(mockRemoteService);
        perUserService.getRemoteService().unbind();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestartedAndUpdated_flagEnabled_serviceNotFound() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        service.setTestPerUserService(null);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
            service.onServicePackageUpdatedLocked(USER_ID);
        }
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageRestarted_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageRestartedLocked(USER_ID);
        }
        assertThat(perUserService.mStartDetectionCalled).isTrue();
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_packageUpdated_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        synchronized (service.getLock()) {
            service.onServicePackageUpdatedLocked(USER_ID);
        }
        assertThat(perUserService.mStartDetectionCalled).isTrue();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_onRemoteServiceConnected_flagEnabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        RemoteAmbientDetectionService mockRemoteService =
                mock(RemoteAmbientDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;
        service.setTestPerUserService(perUserService);

        // Matching request
        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        // Wearable only request for same user (should be skipped)
        AmbientContextEventRequest wearableRequest = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_VENDOR_WEARABLE_START)
                .build();
        service.newClientAdded(
                USER_ID, wearableRequest, "wearable.package",
                mock(IAmbientContextObserver.class));

        // Request for different user (should be skipped)
        service.newClientAdded(
                USER_ID + 10, request, "other.user.package",
                mock(IAmbientContextObserver.class));

        service.onRemoteServiceConnected(USER_ID);

        assertThat(perUserService.mRestoreDetectionCalled).isTrue();
        verify(mockRemoteService).startDetection(
                eq(request), eq(SYSTEM_PACKAGE_NAME), any(), any());
        verify(mockRemoteService, never()).startDetection(
                any(), eq("wearable.package"), any(), any());
        verify(mockRemoteService, never()).startDetection(
                any(), eq("other.user.package"), any(), any());
    }

    @SmallTest
    @Test
    @DisableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_onRemoteServiceConnected_flagDisabled() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        service.setTestPerUserService(perUserService);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        service.onRemoteServiceConnected(USER_ID);

        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_onRemoteServiceConnected_serviceNotFound() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        service.setTestPerUserService(null);

        AmbientContextEventRequest request = new AmbientContextEventRequest.Builder()
                .addEventType(AmbientContextEvent.EVENT_COUGH)
                .build();
        service.newClientAdded(
                USER_ID, request, SYSTEM_PACKAGE_NAME, mock(IAmbientContextObserver.class));

        // Should return early safely without throwing NullPointerException
        service.onRemoteServiceConnected(USER_ID);
    }

    @SmallTest
    @Test
    @EnableFlags(Flags.FLAG_AMBIENT_CONTEXT_FIX_SETUP_CHECKING)
    public void testManagerService_onRemoteServiceConnected_flagEnabled_withoutClientRequest() {
        Context context = InstrumentationRegistry.getTargetContext();
        TestAmbientContextManagerService service =
                new TestAmbientContextManagerService(context, null);
        TestPerUserService perUserService =
                new TestPerUserService(service, new Object(), USER_ID);
        RemoteAmbientDetectionService mockRemoteService =
                mock(RemoteAmbientDetectionService.class);
        perUserService.mRemoteService = mockRemoteService;
        service.setTestPerUserService(perUserService);

        service.onRemoteServiceConnected(USER_ID);

        assertThat(perUserService.mRestoreDetectionCalled).isFalse();
        verify(mockRemoteService, never()).startDetection(any(), any(), any(), any());
    }

    private static class TestPerUserService extends AmbientContextManagerPerUserService {
        RemoteAmbientDetectionService mRemoteService;
        boolean mEnsureInitiatedCalled = false;
        boolean mStartDetectionCalled = false;
        boolean mRestoreDetectionCalled = false;
        boolean mSetUpServiceResult = true;
        boolean mClearRemoteServiceCalled = false;

        TestPerUserService(AmbientContextManagerService master, Object lock, int userId) {
            super(master, lock, userId);
        }

        @Override
        RemoteAmbientDetectionService getRemoteService() {
            return mRemoteService;
        }

        @Override
        void ensureRemoteServiceInitiated() {
            mEnsureInitiatedCalled = true;
        }

        @Override
        void clearRemoteService() {
            mClearRemoteServiceCalled = true;
            mRemoteService = null;
        }

        @Override
        ComponentName getComponentName() {
            return new ComponentName("com.example", "com.example.TestService");
        }

        @Override
        void setComponentName(ComponentName componentName) {}

        @Override
        ServiceType getServiceType() {
            return ServiceType.DEFAULT;
        }

        @Override
        int getConsentComponentConfig() {
            return 0;
        }

        @Override
        int getAmbientContextPackageNameExtraKeyConfig() {
            return 0;
        }

        @Override
        int getAmbientContextEventArrayExtraKeyConfig() {
            return 0;
        }

        @Override
        String getProtectedBindPermission() {
            return "";
        }

        @Override
        boolean setUpServiceIfNeeded() {
            if (!mSetUpServiceResult) {
                return false;
            }
            return super.setUpServiceIfNeeded();
        }

        @Override
        protected void startDetection(
                AmbientContextEventRequest request,
                String callingPackage,
                IAmbientContextObserver observer) {
            mStartDetectionCalled = true;
        }

        @Override
        void restoreDetection(AmbientContextEventRequest request, String packageName) {
            mRestoreDetectionCalled = true;
            super.restoreDetection(request, packageName);
        }
    }

    private static class TestAmbientContextManagerService extends AmbientContextManagerService {
        private AmbientContextManagerPerUserService mTestPerUserService;

        Object getLock() {
            return mLock;
        }

        TestAmbientContextManagerService(
                Context context, AmbientContextManagerPerUserService testPerUserService) {
            super(context);
            mTestPerUserService = testPerUserService;
        }

        void setTestPerUserService(AmbientContextManagerPerUserService perUserService) {
            mTestPerUserService = perUserService;
        }

        @Override
        protected List<AmbientContextManagerPerUserService> newServiceListLocked(
                int resolvedUserId, boolean disabled, String[] serviceNames) {
            if (mTestPerUserService != null) {
                return Collections.singletonList(mTestPerUserService);
            }
            return Collections.emptyList();
        }
    }
}
