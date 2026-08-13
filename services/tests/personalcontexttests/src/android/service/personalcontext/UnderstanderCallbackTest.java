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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public class UnderstanderCallbackTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String SETTING_KEY =
            Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS;

    private Context mContext;
    private IPersonalContextManager mMockService;
    private PersonalContextManager mManager;
    private FakeSettingsProvider mFakeSettingsProvider;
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

        mFakeSettingsProvider = new FakeSettingsProvider();
        mManager.setSettingsProviderForTesting(mFakeSettingsProvider);

        mMockListener = mock(TestCallbackListener.class);

        // Clear setting
        putStringSecureSettingAndWait(SETTING_KEY, "");

        mCallback = mMockListener::onEnabledUnderstandersChanged;
    }

    @After
    public void tearDown() {
        if (mCallback != null) {
            mManager.unregisterUnderstanderCallback(mCallback);
        }
        // Restore default settings provider
        mManager.setSettingsProviderForTesting(null);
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
    public void testSettingsChanged_triggersCallback() {
        mManager.registerUnderstanderCallback(mExecutor, mCallback);

        // Verify no initial call was made
        verify(mMockListener, never()).onEnabledUnderstandersChanged();

        final ComponentName comp = new ComponentName("test.pkg", "TestService");

        // Write setting
        putStringSecureSettingAndWait(SETTING_KEY, comp.flattenToString() + "#1");

        verify(mMockListener, times(1)).onEnabledUnderstandersChanged();
    }

    @Test
    public void testStopObserving_stopsCallback() {
        mManager.registerUnderstanderCallback(mExecutor, mCallback);
        mManager.unregisterUnderstanderCallback(mCallback);

        final ComponentName comp = new ComponentName("test.pkg", "TestService");
        putStringSecureSettingAndWait(SETTING_KEY, comp.flattenToString() + "#1");

        // Verify that callback was NOT called (was unregistered before the change)
        verify(mMockListener, never()).onEnabledUnderstandersChanged();
    }

    private void putStringSecureSettingAndWait(String key, String value) {
        mFakeSettingsProvider.putStringAndNotify(value);
    }

    private static class FakeSettingsProvider implements PersonalContextManager.SettingsProvider {
        private String mValue = "";
        private ContentObserver mObserver;

        @Override
        public String getString(String name) {
            return mValue;
        }

        @Override
        public void registerContentObserver(Uri uri, ContentObserver observer) {
            mObserver = observer;
        }

        @Override
        public void unregisterContentObserver(ContentObserver observer) {
            if (mObserver == observer) {
                mObserver = null;
            }
        }

        void putStringAndNotify(String value) {
            mValue = value;
            if (mObserver != null) {
                mObserver.onChange(false, Settings.Secure.getUriFor(SETTING_KEY));
            }
        }
    }
}
