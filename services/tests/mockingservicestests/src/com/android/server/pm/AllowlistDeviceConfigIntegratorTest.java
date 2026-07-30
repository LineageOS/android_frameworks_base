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

package com.android.server.pm;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import android.multiuser.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.provider.DeviceConfig.OnPropertiesChangedListener;
import android.provider.DeviceConfig.Properties;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.Map;
import java.util.concurrent.Executor;

@EnableFlags(Flags.FLAG_HSU_ACTIVITIES_ALLOWLIST_DEVICE_CONFIG_INTEGRATION)
public final class AllowlistDeviceConfigIntegratorTest {

    private static final String NAMESPACE = "The Last Frontier";
    private static final String KEY = "In the songs of Springfield";
    private static final String OTHER_KEY = "In the songs of X";

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    // TODO(b/459539168): Refactor to use TestableDeviceConfig instead of
    // mockStatic(DeviceConfig.class) once TestableDeviceConfig supports retrieving
    // registered listeners (e.g. by exposing them via a getter).
    @Rule
    public final ExtendedMockitoRule extendedMockito =
            new ExtendedMockitoRule.Builder(this)
                    .mockStatic(DeviceConfig.class)
                    .build();

    private final Executor mExecutor = Runnable::run;
    private final TestAllowlist mAllowlist = new TestAllowlist();
    private final AllowlistDeviceConfigIntegrator<String> mIntegrator =
            new AllowlistDeviceConfigIntegrator<>(NAMESPACE, KEY, ";", mExecutor, mAllowlist);

    // NOTE: will be indirectly set when mIntegrator.init() is called
    private OnPropertiesChangedListener mListener;

    @Before
    public void setDefaultExpectations() {
        doAnswer(invocation -> {
            mListener = invocation.getArgument(2);
            return null;
        }).when(() -> DeviceConfig.addOnPropertiesChangedListener(
                eq(NAMESPACE), eq(mExecutor), any(OnPropertiesChangedListener.class)));
    }

    @Test
    public void testInit_twice() {
        mockDeviceConfigGetString("a");
        mIntegrator.init();

        assertThrows(IllegalStateException.class, mIntegrator::init);
    }

    @Test
    public void testInit_nullValue() {
        mockDeviceConfigGetString(null);

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isNull();
    }

    @Test
    public void testInit_emptyValue() {
        mockDeviceConfigGetString("");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isEmpty();
    }

    @Test
    public void testInit_blankValue() {
        mockDeviceConfigGetString(" ");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isEmpty();
    }

    @Test
    public void testInit_validValue() {
        mockDeviceConfigGetString("a;b;c");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("a", "b", "c");
    }

    @Test
    public void testInit_withInvalidAndEmptyElements() {
        mockDeviceConfigGetString("a; ;b;" + TestAllowlist.INVALID_NORMALIZED_NAME);

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("a", "b");
    }

    @Test
    public void testOnPropertiesChanged_updatesAllowlist() {
        mockDeviceConfigGetString("z");
        mIntegrator.init();

        Properties properties = new Properties(NAMESPACE, Map.of(KEY, "d;e"));
        mListener.onPropertiesChanged(properties);

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("d", "e");
    }

    @Test
    public void testOnPropertiesChanged_ignoresUnrelatedKeys() {
        mockDeviceConfigGetString("z");
        mIntegrator.init();

        Properties properties = new Properties(NAMESPACE, Map.of(OTHER_KEY, "d;e"));
        mListener.onPropertiesChanged(properties);

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("z");
    }

    private void mockDeviceConfigGetString(String value) {
        doReturn(value)
                .when(() -> DeviceConfig.getString(NAMESPACE, KEY, /* defaultValue= */ null));
    }

    private static final class TestAllowlist extends GenericAllowlist<String> {
        private static final String INVALID_NORMALIZED_NAME =
                "To be normal or not, that's the question!";

        TestAllowlist() {
            super(ALLOWLIST_MODE_ENABLED, "element", "elements", new String[0]);
        }

        @Override
        protected String fromNormalizedName(String name) {
            return INVALID_NORMALIZED_NAME.equals(name) ? null : name;
        }

        @Override
        protected String toNormalizedName(String element) {
            return element;
        }

        @Override
        protected boolean isOverridingDisallowedStatus(int status) {
            return false;
        }
    }
}
