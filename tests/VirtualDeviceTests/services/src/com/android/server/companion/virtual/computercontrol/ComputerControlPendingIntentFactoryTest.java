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

package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.ActivityOptions;
import android.app.AppInteractionAccessServiceInterface;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentSender;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlPendingIntentFactoryTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .mockStatic(PendingIntent.class)
                    .build();

    @Mock
    private DisplayManager mDisplayManager;
    @Mock
    private Display mDisplay;
    @Mock
    private UserManagerInternal mUserManagerInternal;

    private Context mContext;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        mContext = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));

        doReturn(mDisplayManager).when(mContext).getSystemService(DisplayManager.class);
        when(mDisplayManager.getDisplay(anyInt())).thenReturn(mDisplay);

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(AppInteractionAccessServiceInterface.class);
        mMockitoSession.close();
    }

    @Test
    public void create_contextDisplayNotVirtual_usesContextDisplay() {
        int displayId = 2;
        doReturn(displayId).when(mContext).getDisplayId();
        when(mDisplay.getType()).thenReturn(Display.TYPE_INTERNAL);
        Intent intent = new Intent("TEST_ACTION");

        PendingIntent mockPendingIntent = mock(PendingIntent.class);
        ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);

        ExtendedMockito.doReturn(mockPendingIntent).when(() ->
                PendingIntent.getActivityAsUser(
                        any(), anyInt(), any(), anyInt(), optionsCaptor.capture(), any()));

        ComputerControlPendingIntentFactory.DEFAULT.create(mContext, Process.myUid(), intent);

        ActivityOptions options = ActivityOptions.fromBundle(optionsCaptor.getValue());
        assertEquals(displayId, options.getLaunchDisplayId());
    }

    @Test
    public void create_contextDisplayVirtual_fallsBackToUserMainDisplay() {
        int displayId = 2;
        int fallbackDisplayId = 0;
        doReturn(displayId).when(mContext).getDisplayId();
        when(mDisplay.getType()).thenReturn(Display.TYPE_VIRTUAL);
        when(mUserManagerInternal.getMainDisplayAssignedToUser(
                eq(UserHandle.getUserId(Process.myUid())))).thenReturn(fallbackDisplayId);
        Intent intent = new Intent("TEST_ACTION");

        PendingIntent mockPendingIntent = mock(PendingIntent.class);
        ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);

        ExtendedMockito.doReturn(mockPendingIntent).when(() ->
                PendingIntent.getActivityAsUser(
                        any(), anyInt(), any(), anyInt(), optionsCaptor.capture(), any()));

        ComputerControlPendingIntentFactory.DEFAULT.create(mContext, Process.myUid(), intent);

        ActivityOptions options = ActivityOptions.fromBundle(optionsCaptor.getValue());
        assertEquals(fallbackDisplayId, options.getLaunchDisplayId());
    }

    @Test
    @EnableFlags({
        android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
        android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED
    })
    public void createConsentIntentSender_hasCrossDeviceAuthMessage_passesResolvedDisplayId()
            throws Exception {
        AppInteractionAccessServiceInterface mockService = mock(
                AppInteractionAccessServiceInterface.class);
        LocalServices.removeServiceForTest(AppInteractionAccessServiceInterface.class);
        LocalServices.addService(AppInteractionAccessServiceInterface.class, mockService);
        IntentSender mockIntentSender = mock(IntentSender.class);
        int displayId = 2;
        doReturn(displayId).when(mContext).getDisplayId();
        when(mDisplay.getType()).thenReturn(Display.TYPE_INTERNAL);
        when(mockService.createRequestAccessIntentSender(
                any(), any(), anyInt(), eq(displayId), any(), any()))
                .thenReturn(mockIntentSender);

        IntentSender result = ComputerControlPendingIntentFactory.DEFAULT.createConsentIntentSender(
                mContext, Process.myUid(), "com.agent.pkg", List.of("com.tgt.pkg"),
                0, /* hasCrossDeviceAuthMessage= */ true, Runnable::run, res -> {});

        assertEquals(mockIntentSender, result);
    }

    @Test
    @EnableFlags({
        android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
        android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED
    })
    public void createConsentIntentSender_noCrossDeviceAuthMessage_passesInvalidDisplayId()
            throws Exception {
        AppInteractionAccessServiceInterface mockService = mock(
                AppInteractionAccessServiceInterface.class);
        LocalServices.removeServiceForTest(AppInteractionAccessServiceInterface.class);
        LocalServices.addService(AppInteractionAccessServiceInterface.class, mockService);
        IntentSender mockIntentSender = mock(IntentSender.class);
        int displayId = 2;
        doReturn(displayId).when(mContext).getDisplayId();
        when(mDisplay.getType()).thenReturn(Display.TYPE_INTERNAL);
        when(mockService.createRequestAccessIntentSender(
                any(), any(), anyInt(), eq(Display.INVALID_DISPLAY), any(), any()))
                .thenReturn(mockIntentSender);

        IntentSender result = ComputerControlPendingIntentFactory.DEFAULT.createConsentIntentSender(
                mContext, Process.myUid(), "com.agent.pkg", List.of("com.tgt.pkg"),
                0, /* hasCrossDeviceAuthMessage= */ false, Runnable::run, res -> {});

        assertEquals(mockIntentSender, result);
    }
}
