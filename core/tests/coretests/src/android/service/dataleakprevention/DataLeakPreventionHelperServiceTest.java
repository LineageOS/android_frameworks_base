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

package android.service.dataleakprevention;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import android.annotation.NonNull;
import android.app.dataleakprevention.flags.Flags;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.os.Looper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unit tests for {@link DataLeakPreventionHelperService}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class DataLeakPreventionHelperServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private IFileContextForLoggingCallback mMockAidlCallback;

    private TestDataLeakPreventionHelperService mService;

    private static final class TestDataLeakPreventionHelperService
            extends DataLeakPreventionHelperService {
        private final AtomicReference<Uri> mReceivedUri = new AtomicReference<>();
        private final AtomicReference<FileContextForLoggingCallback> mReceivedCallback =
                new AtomicReference<>();
        private final CountDownLatch mLatch = new CountDownLatch(1);

        @Override
        public void onComputeContentUriContextForLogging(
                @NonNull Uri uri, @NonNull FileContextForLoggingCallback callback) {
            mReceivedUri.set(uri);
            mReceivedCallback.set(callback);
            mLatch.countDown();
        }
    }

    @Before
    public void setUp() {
        mMockAidlCallback = mock(IFileContextForLoggingCallback.class);
        mService = new TestDataLeakPreventionHelperService();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnBind_validAction_returnsBinder() {
        Intent intent = new Intent(DataLeakPreventionHelperService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        assertNotNull(binder);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnBind_nullIntent_returnsNull() {
        IBinder binder = mService.onBind(null);
        assertNull(binder);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnBind_invalidAction_returnsNull() {
        Intent intent = new Intent("android.intent.action.VIEW");
        IBinder binder = mService.onBind(intent);
        assertNull(binder);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testComputeContentUriContextForLogging_dispatchesToService() throws Exception {
        Intent intent = new Intent(DataLeakPreventionHelperService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        assertNotNull(binder);

        IDataLeakPreventionHelperService helperService =
                IDataLeakPreventionHelperService.Stub.asInterface(binder);
        Uri targetUri = Uri.parse("content://com.example.provider/data/1");

        helperService.computeContentUriContextForLogging(targetUri, mMockAidlCallback);

        if (Looper.myLooper() != Looper.getMainLooper()) {
            mService.mLatch.await(2, TimeUnit.SECONDS);
        }

        assertEquals(targetUri, mService.mReceivedUri.get());
        assertNotNull(mService.mReceivedCallback.get());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testComputeContentUriContextForLogging_nullUri_doesNotDispatch() throws Exception {
        Intent intent = new Intent(DataLeakPreventionHelperService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        IDataLeakPreventionHelperService helperService =
                IDataLeakPreventionHelperService.Stub.asInterface(binder);

        helperService.computeContentUriContextForLogging(null, mMockAidlCallback);

        assertNull(mService.mReceivedUri.get());
        verifyNoMoreInteractions(mMockAidlCallback);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testComputeContentUriContextForLogging_nullCallback_doesNotDispatch()
            throws Exception {
        Intent intent = new Intent(DataLeakPreventionHelperService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        IDataLeakPreventionHelperService helperService =
                IDataLeakPreventionHelperService.Stub.asInterface(binder);
        Uri targetUri = Uri.parse("content://com.example.provider/data/1");

        helperService.computeContentUriContextForLogging(targetUri, null);

        assertNull(mService.mReceivedUri.get());
    }
}
