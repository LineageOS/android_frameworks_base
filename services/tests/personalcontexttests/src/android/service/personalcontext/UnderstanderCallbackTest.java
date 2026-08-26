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

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.personalcontext.IUnderstanderCallback;
import android.content.ComponentName;
import android.content.Context;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public class UnderstanderCallbackTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private IPersonalContextManager mMockService;
    private PersonalContextManager mManager;
    private TestCallbackListener mMockListener;
    private Runnable mCallback;
    private final Executor mExecutor = Runnable::run; // Synchronous executor

    /** Listener interface for testing callback triggers. */
    public interface TestCallbackListener {
        /** Called when enabled understanders change. */
        void onEnabledUnderstandersChanged();
    }

    @Before
    public void setUp() {
        mContext = getInstrumentation().getContext();
        mMockService = mock(IPersonalContextManager.class);
        mManager = new PersonalContextManager(mContext, mMockService);

        mMockListener = mock(TestCallbackListener.class);
        mCallback = mMockListener::onEnabledUnderstandersChanged;
    }

    @After
    public void tearDown() {
        if (mCallback != null) {
            mManager.unregisterUnderstanderCallback(mCallback);
        }
    }

    @Test
    public void testGetEnabledUnderstanders() throws Exception {
        final ComponentName comp = new ComponentName("test.pkg", "TestService");
        when(mMockService.getEnabledUnderstanders(any())).thenReturn(List.of(comp));

        List<ComponentName> enabled = mManager.getEnabledUnderstanders();
        assertThat(enabled).containsExactly(comp);
        verify(mMockService).getEnabledUnderstanders(any());
    }

    @Test
    public void testRegisterCallback_registersWithServiceAndTriggers() throws Exception {
        mManager.registerUnderstanderCallback(mExecutor, mCallback);

        ArgumentCaptor<IUnderstanderCallback> captor =
                ArgumentCaptor.forClass(IUnderstanderCallback.class);
        verify(mMockService).registerUnderstanderCallback(any(), captor.capture());

        verify(mMockListener, never()).onEnabledUnderstandersChanged();

        // Trigger remote callback
        captor.getValue().onEnabledUnderstandersChanged();

        verify(mMockListener, times(1)).onEnabledUnderstandersChanged();
    }

    @Test
    public void testUnregisterCallback_unregistersFromService() throws Exception {
        mManager.registerUnderstanderCallback(mExecutor, mCallback);

        ArgumentCaptor<IUnderstanderCallback> captor =
                ArgumentCaptor.forClass(IUnderstanderCallback.class);
        verify(mMockService).registerUnderstanderCallback(any(), captor.capture());

        mManager.unregisterUnderstanderCallback(mCallback);

        verify(mMockService).unregisterUnderstanderCallback(any(), eq(captor.getValue()));
    }
}
