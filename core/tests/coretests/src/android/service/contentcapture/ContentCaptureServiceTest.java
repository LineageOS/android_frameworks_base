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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.os.IBinder;
import android.view.contentcapture.ContentCaptureSession;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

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

    private void setMockCallback() throws Exception {
        Intent intent = new Intent(ContentCaptureService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        IContentCaptureService serviceInterface = IContentCaptureService.Stub.asInterface(binder);

        IBinder mockCallbackBinder = mock(IBinder.class);
        when(mockCallbackBinder.queryLocalInterface(anyString())).thenReturn(mMockCallback);

        serviceInterface.onConnected(mockCallbackBinder, false, false);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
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
}
