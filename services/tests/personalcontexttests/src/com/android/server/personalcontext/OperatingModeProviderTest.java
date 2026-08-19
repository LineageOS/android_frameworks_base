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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests covering the functionality of {@link OperatingModeProvider}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class OperatingModeProviderTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @EnableFlags({
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    @Test
    public void testFilterAccessFlags_default_keepsAllowlistsWhenEnforced() {
        OperatingModeProvider provider = new OperatingModeProvider();

        int allFlags = AccessController.ACCESS_ALL_ALLOWLISTS
                | AccessController.ACCESS_ALL_PERMISSIONS
                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION;

        int filtered = provider.filterAccessFlags(allFlags);
        assertThat(filtered).isEqualTo(allFlags);
    }

    @EnableFlags({
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    @Test
    public void testFilterAccessFlags_nonInstrumented_keepsAllowlists() {
        OperatingModeProvider provider = new OperatingModeProvider();

        int allFlags = AccessController.ACCESS_ALL_ALLOWLISTS
                | AccessController.ACCESS_ALL_PERMISSIONS;

        int filtered = provider.filterAccessFlags(allFlags, /* isTestInstrumented= */ false);
        assertThat(filtered).isEqualTo(allFlags);
    }

    @EnableFlags({
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    @Test
    public void testFilterAccessFlags_instrumented_removesAllowlists() {
        OperatingModeProvider provider = new OperatingModeProvider();

        int allFlags = AccessController.ACCESS_ALL_ALLOWLISTS
                | AccessController.ACCESS_ALL_PERMISSIONS;

        int filtered = provider.filterAccessFlags(allFlags, /* isTestInstrumented= */ true);
        assertThat(filtered).isEqualTo(AccessController.ACCESS_ALL_PERMISSIONS);
    }

    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    @Test
    public void testFilterAccessFlags_allowlistFlagDisabled_removesAllowlists() {
        OperatingModeProvider provider = new OperatingModeProvider();

        int allFlags = AccessController.ACCESS_ALL_ALLOWLISTS
                | AccessController.ACCESS_ALL_PERMISSIONS;

        int filtered = provider.filterAccessFlags(allFlags, /* isTestInstrumented= */ false);
        assertThat(filtered).isEqualTo(AccessController.ACCESS_ALL_PERMISSIONS);
    }

    @Test
    public void testDefaultMode_properties() {
        OperatingModeProvider provider = new OperatingModeProvider();

        assertThat(provider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_BYPASS_ALLOWLIST_FOR_TEST_INSTRUMENTED))
                .isTrue();
    }

    @Test
    public void testTestMode_onlyTestPackagesPropertyEnabled() {
        OperatingModeProvider provider = new OperatingModeProvider();
        provider.setMode(PersonalContextManager.OPERATING_MODE_TEST);

        assertThat(provider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_TEST_PACKAGES_ONLY))
                .isTrue();
        assertThat(provider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_ALLOW_LIST))
                .isFalse();
        assertThat(provider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS))
                .isFalse();
        assertThat(provider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_BYPASS_ALLOWLIST_FOR_TEST_INSTRUMENTED))
                .isFalse();
    }
}
