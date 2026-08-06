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

package com.android.server.content;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.content.ContentResolver;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;

import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentMatcher;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * atest FrameworksServicesTests:com.android.server.content.ContentObserverCollectorTest
 */
@RunWith(AndroidJUnit4.class)
public class ContentObserverCollectorTest {
    private static final Uri TEST_URI_1 = Uri.parse("content://authority/1");
    private static final Uri TEST_URI_2 = Uri.parse("content://authority/2");
    private static final int TEST_UID = 1001;
    private static final long TEST_BACKGROUND_DELAY_MS = 100;
    private static final long WAIT_TIMEOUT_SECONDS = 5;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private int mMyUserHandle;
    private IContentObserver mObserver;

    @Before
    public void setUp() throws Exception {
        mMyUserHandle = UserHandle.myUserId();

        ContentObserverCollector.clearPendingForTesting();
        ContentObserverCollector.setBackgroundObserverDelayForTesting(TEST_BACKGROUND_DELAY_MS);

        // Set background process state
        final ActivityManagerInternal ami = mock(ActivityManagerInternal.class);
        when(ami.getUidProcessState(anyInt()))
                .thenReturn(ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, ami);

        mObserver = mock(IContentObserver.class);
        when(mObserver.asBinder()).thenReturn(new Binder());
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        ContentObserverCollector.clearPendingForTesting();
        ContentObserverCollector.resetBackgroundObserverDelayForTesting();
    }

    private void waitForHandler() throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        BackgroundThread.getHandler().postDelayed(latch::countDown, TEST_BACKGROUND_DELAY_MS + 50);
        assertThat(latch.await(WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    public void testImmediateDispatch_foregroundProcessState() throws Exception {
        final ActivityManagerInternal ami = mock(ActivityManagerInternal.class);
        when(ami.getUidProcessState(anyInt()))
                .thenReturn(ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, ami);

        final ContentObserverCollector collector = new ContentObserverCollector();
        collector.collect(mObserver, TEST_UID, false, TEST_URI_1, 0, mMyUserHandle);
        collector.dispatch();

        // Verify onChangeEtc is called immediately on the calling thread without handler delay
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(TEST_URI_1)),
                eq(0), anyInt());
    }

    @Test
    public void testImmediateDispatch_notifyNoDelayFlag() throws Exception {
        final ContentObserverCollector collector = new ContentObserverCollector();
        collector.collect(mObserver, TEST_UID, false, TEST_URI_1,
                ContentResolver.NOTIFY_NO_DELAY, mMyUserHandle);
        collector.dispatch();

        // Verify onChangeEtc is called immediately on the calling thread without handler delay
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(TEST_URI_1)),
                eq(ContentResolver.NOTIFY_NO_DELAY), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_COALESCE_CONTENT_OBSERVER_NOTIFS)
    public void testBackgroundObserverCoalescing() throws Exception {
        final ContentObserverCollector collector1 = new ContentObserverCollector();
        collector1.collect(mObserver, TEST_UID, false, TEST_URI_1, 0, mMyUserHandle);
        collector1.dispatch();

        final ContentObserverCollector collector2 = new ContentObserverCollector();
        collector2.collect(mObserver, TEST_UID, false, TEST_URI_2, 0, mMyUserHandle);
        collector2.dispatch();

        waitForHandler();

        // Verify that mObserver.onChangeEtc was called ONCE with both URIs coalesced
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(
                        TEST_URI_1, TEST_URI_2)),
                eq(0), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_COALESCE_CONTENT_OBSERVER_NOTIFS)
    public void testBackgroundObserverCoalescing_aggregatesFlags() throws Exception {
        final ContentObserverCollector collector1 = new ContentObserverCollector();
        collector1.collect(mObserver, TEST_UID, false,
                TEST_URI_1, ContentResolver.NOTIFY_INSERT, mMyUserHandle);
        collector1.dispatch();

        final ContentObserverCollector collector2 = new ContentObserverCollector();
        collector2.collect(mObserver, TEST_UID, false,
                TEST_URI_2, ContentResolver.NOTIFY_UPDATE, mMyUserHandle);
        collector2.dispatch();

        waitForHandler();

        // Verify that mObserver.onChangeEtc was called ONCE with
        // flags=(NOTIFY_INSERT|NOTIFY_UPDATE)
        verify(mObserver, times(1)).onChangeEtc(
                eq(false),
                argThat(new UriSetMatcher(TEST_URI_1, TEST_URI_2)),
                eq(ContentResolver.NOTIFY_INSERT | ContentResolver.NOTIFY_UPDATE),
                anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_COALESCE_CONTENT_OBSERVER_NOTIFS)
    public void testBackgroundObserverCoalescing_differentSelfChangeNotCoalesced()
            throws Exception {
        final ContentObserverCollector collector1 = new ContentObserverCollector();
        collector1.collect(mObserver, TEST_UID, false, TEST_URI_1, 0, mMyUserHandle);
        collector1.dispatch();

        final ContentObserverCollector collector2 = new ContentObserverCollector();
        collector2.collect(mObserver, TEST_UID, true, TEST_URI_2, 0, mMyUserHandle);
        collector2.dispatch();

        waitForHandler();

        // Verify separate dispatches for selfChange=false and selfChange=true
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(TEST_URI_1)),
                eq(0), anyInt());
        verify(mObserver, times(1)).onChangeEtc(eq(true), argThat(new UriSetMatcher(TEST_URI_2)),
                eq(0), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_COALESCE_CONTENT_OBSERVER_NOTIFS)
    public void testBackgroundObserverCoalescing_multipleObservers() throws Exception {
        final IContentObserver observer2 = mock(IContentObserver.class);
        when(observer2.asBinder()).thenReturn(new Binder());

        final ContentObserverCollector collector1 = new ContentObserverCollector();
        collector1.collect(mObserver, TEST_UID, false, TEST_URI_1, 0, mMyUserHandle);
        collector1.collect(observer2, TEST_UID, false, TEST_URI_2, 0, mMyUserHandle);
        collector1.dispatch();

        final ContentObserverCollector collector2 = new ContentObserverCollector();
        collector2.collect(mObserver, TEST_UID, false, TEST_URI_2, 0, mMyUserHandle);
        collector2.dispatch();

        waitForHandler();

        // Verify mObserver receives both URIs coalesced into 1 call
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(
                        TEST_URI_1, TEST_URI_2)),
                eq(0), anyInt());

        // Verify observer2 receives its URI in 1 call
        verify(observer2, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(
                        TEST_URI_2)),
                eq(0), anyInt());
    }

    @Test
    @DisableFlags(Flags.FLAG_COALESCE_CONTENT_OBSERVER_NOTIFS)
    public void testBackgroundObserverCoalescing_flagDisabled() throws Exception {
        final ContentObserverCollector collector1 = new ContentObserverCollector();
        collector1.collect(mObserver, TEST_UID, false, TEST_URI_1, 0, mMyUserHandle);
        collector1.dispatch();

        final ContentObserverCollector collector2 = new ContentObserverCollector();
        collector2.collect(mObserver, TEST_UID, false, TEST_URI_2, 0, mMyUserHandle);
        collector2.dispatch();

        waitForHandler();

        // Verify that mObserver.onChangeEtc was called TWICE separately when flag is disabled
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(TEST_URI_1)),
                eq(0), anyInt());
        verify(mObserver, times(1)).onChangeEtc(eq(false), argThat(new UriSetMatcher(TEST_URI_2)),
                eq(0), anyInt());
    }

    private static final class UriSetMatcher implements ArgumentMatcher<Uri[]> {
        private final ArraySet<Uri> mUris;

        UriSetMatcher(Uri... uris) {
            mUris = new ArraySet<>(Arrays.asList(uris));
        }

        @Override
        public boolean matches(Uri[] argument) {
            if (argument == null || argument.length != mUris.size()) {
                return false;
            }
            final ArraySet<Uri> argSet = new ArraySet<>(Arrays.asList(argument));
            return argSet.equals(mUris);
        }
    }
}
