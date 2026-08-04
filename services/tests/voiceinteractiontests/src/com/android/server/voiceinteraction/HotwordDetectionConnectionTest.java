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

package com.android.server.voiceinteraction;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.server.voiceinteraction.VoiceInteractionManagerServiceImpl.SERVICE_TYPE_ISOLATED;
import static com.android.server.voiceinteraction.VoiceInteractionManagerServiceImpl.SERVICE_TYPE_PCC;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

import android.app.privatecompute.flags.Flags;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.permission.Identity;
import android.os.IBinder;
import android.os.ServiceManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.voice.HotwordDetector;
import android.service.voice.ISandboxedDetectionService;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.app.IAppOpsService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class HotwordDetectionConnectionTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int DETECTION_SERVICE_TYPE_HOTWORD = 1;
    private static final int DETECTION_SERVICE_TYPE_VISUAL_QUERY = 2;

    private static final ComponentName HOTWORD_COMPONENT =
            new ComponentName("test.package", "test.HotwordService");
    private static final ComponentName VISUAL_QUERY_COMPONENT =
            new ComponentName("test.package", "test.VisualQueryService");
    private static final int USER_ID = 0;
    private static final int VOICE_INTERACTION_UID = 1000;

    @Mock
    private IBinder mMockAudioFlingerBinder;
    @Mock
    private IBinder mMockAppOpsBinder;
    @Mock
    private IAppOpsService mMockAppOpsService;
    @Mock
    private ISandboxedDetectionService mMockSandboxedDetectionService;

    private MockitoSession mMockingSession;
    private Context mContext;

    @Before
    public void setUp() {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .mockStatic(ServiceManager.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        mContext = ApplicationProvider.getApplicationContext();

        doReturn(mMockAppOpsService).when(mMockAppOpsBinder).queryLocalInterface(anyString());
        doReturn(mMockAudioFlingerBinder).when(
                () -> ServiceManager.waitForService("media.audio_flinger"));
        doReturn(mMockAppOpsBinder).when(() -> ServiceManager.getService(Context.APP_OPS_SERVICE));
        doReturn(mMockAppOpsBinder).when(
                () -> ServiceManager.getServiceOrThrow(Context.APP_OPS_SERVICE));
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    private HotwordDetectionConnection createHotwordDetectionConnection(int serviceType) {
        Identity identity = new Identity();
        identity.packageName = "test.package";
        identity.uid = VOICE_INTERACTION_UID;

        return new HotwordDetectionConnection(
                new Object(),
                mContext,
                VOICE_INTERACTION_UID,
                identity,
                HOTWORD_COMPONENT,
                VISUAL_QUERY_COMPONENT,
                USER_ID,
                /* bindInstantServiceAllowed= */ false,
                HotwordDetector.DETECTOR_TYPE_TRUSTED_HOTWORD_SOFTWARE,
                /* listener= */ null,
                serviceType);
    }

    private HotwordDetectionConnection.ServiceConnection createServiceConnection(
            HotwordDetectionConnection connection, int detectionServiceType) {
        ComponentName componentName =
                (detectionServiceType == DETECTION_SERVICE_TYPE_VISUAL_QUERY)
                        ? VISUAL_QUERY_COMPONENT
                        : HOTWORD_COMPONENT;
        Intent intent = new Intent().setComponent(componentName);
        return connection.new ServiceConnection(
                mContext,
                intent,
                /* bindingFlags= */ 0,
                USER_ID,
                ISandboxedDetectionService.Stub::asInterface,
                /* instanceNumber= */ 1,
                detectionServiceType);
    }

    @Test
    @DisableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testBackoffDisabled_whenFlagOffAndNotPcc() {
        HotwordDetectionConnection connection =
                createHotwordDetectionConnection(SERVICE_TYPE_ISOLATED);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        assertFalse(serviceConnection.shouldDeferUnbindOnCrash());
        assertFalse(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testBackoffDisabled_whenFlagOnAndNotPcc() {
        HotwordDetectionConnection connection =
                createHotwordDetectionConnection(SERVICE_TYPE_ISOLATED);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        assertFalse(serviceConnection.shouldDeferUnbindOnCrash());
        assertFalse(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @DisableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testBackoffDisabled_whenFlagOffAndPcc() {
        HotwordDetectionConnection connection =
                createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        assertFalse(serviceConnection.shouldDeferUnbindOnCrash());
        assertFalse(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testBackoffEnabled_whenFlagOnAndPcc() {
        HotwordDetectionConnection connection =
                createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        assertTrue(serviceConnection.shouldDeferUnbindOnCrash());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testCooldown_notActiveInitially() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        assertFalse(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testCooldown_activeOnCrash() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        // Simulate crash
        serviceConnection.binderDied();

        assertTrue(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testCooldown_resetsOnReconnect() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        // Simulate crash
        serviceConnection.binderDied();
        assertTrue(serviceConnection.shouldRejectNewRequests());

        // Simulate reconnection
        serviceConnection.onServiceConnectionStatusChanged(
                mMockSandboxedDetectionService, true);

        // Check that requests are allowed immediately (cooldown reset)
        assertFalse(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testCooldown_persistsAcrossInnerServiceConnectionInstances() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection1 =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        // Simulate crash on first connection instance
        serviceConnection1.binderDied();
        assertTrue(serviceConnection1.shouldRejectNewRequests());

        // Recreate inner ServiceConnection on the SAME outer HotwordDetectionConnection instance
        HotwordDetectionConnection.ServiceConnection serviceConnection2 =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_HOTWORD);

        // Verify second instance also observes the active cooldown from outer instance
        assertTrue(serviceConnection2.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testVisualQueryCooldown_activeOnCrash() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_VISUAL_QUERY);

        // Simulate crash
        serviceConnection.binderDied();

        assertTrue(serviceConnection.shouldRejectNewRequests());
    }

    @Test
    @EnableFlags(Flags.FLAG_IMPLEMENT_BACKOFF_ON_PCC_SERVICE_CRASH_V2)
    public void testVisualQueryCooldown_resetsOnReconnect() {
        HotwordDetectionConnection connection = createHotwordDetectionConnection(SERVICE_TYPE_PCC);
        HotwordDetectionConnection.ServiceConnection serviceConnection =
                createServiceConnection(connection, DETECTION_SERVICE_TYPE_VISUAL_QUERY);

        // Simulate crash
        serviceConnection.binderDied();
        assertTrue(serviceConnection.shouldRejectNewRequests());

        // Simulate reconnection
        serviceConnection.onServiceConnectionStatusChanged(
                mMockSandboxedDetectionService, true);

        // Check that requests are allowed immediately (cooldown reset)
        assertFalse(serviceConnection.shouldRejectNewRequests());
    }
}
