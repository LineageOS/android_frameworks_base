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

package android.service.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.provider.Settings;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class PersonalContextListenerTest {

    private static final String TEST_PACKAGE = "test.package";

    private Context mMockContext;
    private ContentResolver mMockContentResolver;
    private IPersonalContextManager mMockService;
    private PersonalContextManager mManager;
    private final Executor mExecutor = Runnable::run; // Synchronous executor

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockContentResolver = mock(ContentResolver.class);
        doReturn(mMockContentResolver).when(mMockContext).getContentResolver();
        doReturn(TEST_PACKAGE).when(mMockContext).getPackageName();
        doReturn(0).when(mMockContext).getUserId();

        mMockService = mock(IPersonalContextManager.class);
        mManager = new PersonalContextManager(mMockContext, mMockService);
    }

    @Test
    public void testRegisterOnPersonalContextEnabledChangedListener_registersObserver() {
        PersonalContextManager.OnPersonalContextEnabledChangedListener listener =
                mock(PersonalContextManager.OnPersonalContextEnabledChangedListener.class);

        mManager.registerOnPersonalContextEnabledChangedListener(mExecutor, listener);

        ArgumentCaptor<ContentObserver> observerCaptor =
                ArgumentCaptor.forClass(ContentObserver.class);
        verify(mMockContentResolver).registerContentObserver(
                eq(Settings.Secure.getUriFor(Settings.Secure.PERSONAL_CONTEXT_ENABLED)),
                eq(false),
                observerCaptor.capture(),
                eq(0));

        // Verify triggering the observer notifies the listener
        verify(listener, never()).onPersonalContextEnabledChanged();
        observerCaptor.getValue().onChange(false, null);
        verify(listener, times(1)).onPersonalContextEnabledChanged();
    }

    @Test
    public void testUnregisterOnPersonalContextEnabledChangedListener_unregistersObserver() {
        PersonalContextManager.OnPersonalContextEnabledChangedListener listener =
                mock(PersonalContextManager.OnPersonalContextEnabledChangedListener.class);

        mManager.registerOnPersonalContextEnabledChangedListener(mExecutor, listener);

        ArgumentCaptor<ContentObserver> observerCaptor =
                ArgumentCaptor.forClass(ContentObserver.class);
        verify(mMockContentResolver).registerContentObserver(
                any(Uri.class), anyBoolean(), observerCaptor.capture(), anyInt());

        mManager.unregisterOnPersonalContextEnabledChangedListener(listener);
        verify(mMockContentResolver).unregisterContentObserver(observerCaptor.getValue());
    }

    @Test
    public void testRegisterOnPersonalContextModeChangedListener_registersReceiver()
            throws Exception {
        PersonalContextManager.OnPersonalContextModeChangedListener listener =
                mock(PersonalContextManager.OnPersonalContextModeChangedListener.class);

        // Stub the check to return true (so it doesn't throw SecurityException)
        doReturn(true).when(mMockService).isPersonalContextModeEnabled(any(), eq(TEST_PACKAGE));

        mManager.registerOnPersonalContextModeChangedListener(mExecutor, listener);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        verify(mMockContext).registerReceiver(
                receiverCaptor.capture(),
                filterCaptor.capture(),
                eq(Context.RECEIVER_EXPORTED));

        assertThat(filterCaptor.getValue().hasAction(Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED))
                .isTrue();

        // Verify triggering the receiver notifies the listener
        verify(listener, never()).onPersonalContextModeChanged(any());

        Intent intent = new Intent(Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED);
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, TEST_PACKAGE);
        receiverCaptor.getValue().onReceive(mMockContext, intent);

        verify(listener, times(1)).onPersonalContextModeChanged(TEST_PACKAGE);
    }

    @Test
    public void testUnregisterOnPersonalContextModeChangedListener_unregistersReceiver()
            throws Exception {
        PersonalContextManager.OnPersonalContextModeChangedListener listener =
                mock(PersonalContextManager.OnPersonalContextModeChangedListener.class);

        doReturn(true).when(mMockService).isPersonalContextModeEnabled(any(), eq(TEST_PACKAGE));

        mManager.registerOnPersonalContextModeChangedListener(mExecutor, listener);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mMockContext).registerReceiver(
                receiverCaptor.capture(), any(IntentFilter.class), anyInt());

        mManager.unregisterOnPersonalContextModeChangedListener(listener);
        verify(mMockContext).unregisterReceiver(receiverCaptor.getValue());
    }
}
