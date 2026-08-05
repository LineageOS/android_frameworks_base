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

package android.service.contentcapture;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.content.LocusId;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;
import android.view.contentcapture.ContentCaptureContext;
import android.view.contentcapture.ContentCaptureSession;
import android.view.contentcapture.ContentCaptureSessionId;
import android.view.contentcapture.IContentCaptureDirectManager;
import android.view.contentcapture.SharedContentCaptureFrame;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.os.IResultReceiver;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class ContentCaptureServiceTest {

    private ContentCaptureService mService;
    private IContentCaptureServiceCallback mMockCallback;

    @Before
    public void setUp() {
        mService = new ContentCaptureService() {};
        mService.onCreate();
        mMockCallback = mock(IContentCaptureServiceCallback.class);
    }

    private IContentCaptureService setMockCallback() throws Exception {
        Intent intent = new Intent(ContentCaptureService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        IContentCaptureService serviceInterface = IContentCaptureService.Stub.asInterface(binder);

        IBinder mockCallbackBinder = mock(IBinder.class);
        when(mockCallbackBinder.queryLocalInterface(anyString())).thenReturn(mMockCallback);

        serviceInterface.onConnected(mockCallbackBinder, false, false);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return serviceInterface;
    }

    @Test
    public void testSetContentCaptureVersions_beforeConnected() {
        assertThrows(IllegalStateException.class, () ->
                mService.setContentCaptureVersions(Map.of(), Map.of()));
    }

    @Test
    public void testSetContentCaptureVersions_delegatesToCallback() throws Exception {
        setMockCallback();
        Map<String, Integer> packages = Map.of("p1", ContentCaptureSession.VERSION_2);
        Map<android.content.ComponentName, Integer> activities = Map.of();

        mService.setContentCaptureVersions(packages, activities);

        verify(mMockCallback).setContentCaptureVersions(packages, activities);
    }

    private IContentCaptureDirectManager startSessionAndGetDirectManager(
            IContentCaptureService serviceInterface, int sessionId, int uid) throws Exception {
        final IBinder[] directBinder = new IBinder[1];
        IResultReceiver receiver = new IResultReceiver.Stub() {
            @Override
            public void send(int resultCode, Bundle resultData) {
                if (resultData != null) {
                    directBinder[0] = resultData.getBinder(ContentCaptureSession.EXTRA_BINDER);
                }
            }
        };
        ContentCaptureContext context =
                new ContentCaptureContext.Builder(new LocusId("test")).build();
        serviceInterface.onSessionStarted(context, sessionId, uid, receiver, 0);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return IContentCaptureDirectManager.Stub.asInterface(directBinder[0]);
    }

    @Test
    public void testHandleSendSharedMemory_subMinimumSize_ignoredWithoutCrashing()
            throws Exception {
        IContentCaptureService serviceInterface = setMockCallback();
        int sessionId = 12345;
        int uid = Binder.getCallingUid();
        IContentCaptureDirectManager directManager =
                startSessionAndGetDirectManager(serviceInterface, sessionId, uid);
        assertNotNull(directManager);

        try (SharedMemory sm = SharedMemory.create("test_small", 16)) {
            ParcelFileDescriptor fd = sm.getFdDup();
            directManager.sendSharedMemory(fd, 16, sessionId);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        directManager.onContentCaptureFrameCommit(sessionId);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    public void testHandleSendSharedMemory_malformedBuffer_caughtWithoutCrashing()
            throws Exception {
        IContentCaptureService serviceInterface = setMockCallback();
        int sessionId = 12346;
        int uid = Binder.getCallingUid();
        IContentCaptureDirectManager directManager =
                startSessionAndGetDirectManager(serviceInterface, sessionId, uid);
        assertNotNull(directManager);

        try (SharedMemory sm = SharedMemory.create("test_malformed", 32)) {
            ParcelFileDescriptor fd = sm.getFdDup();
            directManager.sendSharedMemory(fd, 32, sessionId);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        directManager.onContentCaptureFrameCommit(sessionId);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    public void testOnContentCaptureFrameCommit_callbackThrows_ignoresFrameWithoutCrashing()
            throws Exception {
        int sessionId = 54322;
        int uid = Binder.getCallingUid();
        final int[] callCount = new int[1];
        ContentCaptureService service = new ContentCaptureService() {
            @Override
            public void onContentCaptureFrameAvailable(
                    ContentCaptureSessionId id, SharedContentCaptureFrame frame) {
                callCount[0]++;
                throw new IndexOutOfBoundsException("Untrusted offset out of bounds");
            }
        };
        service.onCreate();
        Intent intent = new Intent(ContentCaptureService.SERVICE_INTERFACE);
        IBinder binder = service.onBind(intent);
        IContentCaptureService serviceInterface = IContentCaptureService.Stub.asInterface(binder);
        IBinder mockCallbackBinder = mock(IBinder.class);
        when(mockCallbackBinder.queryLocalInterface(anyString())).thenReturn(mMockCallback);
        serviceInterface.onConnected(mockCallbackBinder, false, false);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        IContentCaptureDirectManager directManager =
                startSessionAndGetDirectManager(serviceInterface, sessionId, uid);
        try (SharedMemory sm = SharedMemory.create("test_valid", 1024)) {
            ParcelFileDescriptor fd = sm.getFdDup();
            directManager.sendSharedMemory(fd, 1024, sessionId);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        directManager.onContentCaptureFrameCommit(sessionId);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Second commit attempt should still work without crashing since session is not dropped
        directManager.onContentCaptureFrameCommit(sessionId);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertTrue(callCount[0] >= 1);
    }
}
