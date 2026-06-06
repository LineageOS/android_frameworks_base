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

package com.android.server.security.advancedprotection.features;

import static android.security.advancedprotection.AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManager;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.content.Context;
import android.os.UserManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class DisallowDebuggingFeaturesAdvancedProtectionHookTest {

    @Mock
    private Context mContext;

    @Mock
    private DevicePolicyManager mDevicePolicyManager;

    private DisallowDebuggingFeaturesAdvancedProtectionHook mHook;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getSystemService(DevicePolicyManager.class)).thenReturn(mDevicePolicyManager);
    }

    @Test
    public void testGetFeatureId_returnsDisallowDebuggingFeatures() {
        mHook = new DisallowDebuggingFeaturesAdvancedProtectionHook(mContext, false);
        assertThat(mHook.getFeatureId())
                .isEqualTo(AdvancedProtectionManager.FEATURE_ID_DISALLOW_DEBUGGING_FEATURES);
    }

    @Test
    public void testIsAvailable_returnsTrue() {
        mHook = new DisallowDebuggingFeaturesAdvancedProtectionHook(mContext, false);
        assertThat(mHook.isAvailable()).isTrue();
    }

    @Test
    public void testEnable_addsRestriction() {
        mHook = new DisallowDebuggingFeaturesAdvancedProtectionHook(mContext, true);

        verify(mDevicePolicyManager).addUserRestrictionGlobally(
                ADVANCED_PROTECTION_SYSTEM_ENTITY, UserManager.DISALLOW_DEBUGGING_FEATURES);
    }

    @Test
    public void testDisable_clearsRestriction() {
        mHook = new DisallowDebuggingFeaturesAdvancedProtectionHook(mContext, false);

        verify(mDevicePolicyManager).clearUserRestrictionGlobally(
                ADVANCED_PROTECTION_SYSTEM_ENTITY, UserManager.DISALLOW_DEBUGGING_FEATURES);
    }

    @Test
    public void testToggle_updatesRestriction() {
        mHook = new DisallowDebuggingFeaturesAdvancedProtectionHook(mContext, true);
        verify(mDevicePolicyManager).addUserRestrictionGlobally(
                ADVANCED_PROTECTION_SYSTEM_ENTITY, UserManager.DISALLOW_DEBUGGING_FEATURES);

        mHook.onAdvancedProtectionChanged(false);
        verify(mDevicePolicyManager).clearUserRestrictionGlobally(
                ADVANCED_PROTECTION_SYSTEM_ENTITY, UserManager.DISALLOW_DEBUGGING_FEATURES);

        mHook.onAdvancedProtectionChanged(true);
        verify(mDevicePolicyManager).addUserRestrictionGlobally(
                ADVANCED_PROTECTION_SYSTEM_ENTITY, UserManager.DISALLOW_DEBUGGING_FEATURES);
    }
}
