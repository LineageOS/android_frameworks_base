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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.multiuser.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;

import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.modules.utils.testing.TestableDeviceConfig;

import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.Executor;

@EnableFlags(Flags.FLAG_HSU_ACTIVITIES_ALLOWLIST_DEVICE_CONFIG_INTEGRATION)
public final class AllowlistDeviceConfigIntegratorTest {

    private static final String NAMESPACE = "The Last Frontier";
    private static final String KEY = "In the songs of Springfield";
    private static final String OTHER_KEY = "In the songs of X";

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule extendedMockito = new ExtendedMockitoRule.Builder(this)
            .addStaticMockFixtures(() -> new TestableDeviceConfig().doNotLowerCaseKeyNames())
            .build();

    private final Executor mExecutor = Runnable::run;
    private final TestAllowlist mAllowlist = new TestAllowlist();
    private final AllowlistDeviceConfigIntegrator<String> mIntegrator =
            new AllowlistDeviceConfigIntegrator<>(NAMESPACE, KEY, ";", mExecutor, mAllowlist);

    @Test
    public void testInit_twice() {
        setDeviceConfigProperty(KEY, "a");
        mIntegrator.init();

        assertThrows(IllegalStateException.class, mIntegrator::init);
    }

    @Test
    public void testInit_nullValue() {
        deleteDeviceConfigProperty(KEY);

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isNull();
    }

    @Test
    public void testInit_emptyValue() {
        setDeviceConfigProperty(KEY, "");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isEmpty();
    }

    @Test
    public void testInit_blankValue() {
        setDeviceConfigProperty(KEY, " ");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).isEmpty();
    }

    @Test
    public void testInit_validValue() {
        setDeviceConfigProperty(KEY, "a;b;c");

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("a", "b", "c");
    }

    @Test
    public void testInit_withInvalidAndEmptyElements() {
        setDeviceConfigProperty(KEY, "a; ;b;" + TestAllowlist.INVALID_NORMALIZED_NAME);

        mIntegrator.init();

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("a", "b");
    }

    @Test
    public void testOnPropertiesChanged_updatesAllowlist() {
        setDeviceConfigProperty(KEY, "z");
        mIntegrator.init();

        setDeviceConfigProperty(KEY, "d;e");

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("d", "e");
    }

    @Test
    public void testOnPropertiesChanged_ignoresUnrelatedKeys() {
        setDeviceConfigProperty(KEY, "z");
        mIntegrator.init();

        setDeviceConfigProperty(OTHER_KEY, "d;e");

        assertThat(mAllowlist.getWritableAllowlist()).containsExactly("z");
    }



    private static void setDeviceConfigProperty(String key, String value) {
        DeviceConfig.setProperty(NAMESPACE, key, value, /* makeDefault= */ false);
    }

    private static void deleteDeviceConfigProperty(String key) {
        DeviceConfig.deleteProperty(NAMESPACE, key);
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
