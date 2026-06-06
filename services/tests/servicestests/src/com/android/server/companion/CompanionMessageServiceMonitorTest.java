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

package com.android.server.companion;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class CompanionMessageServiceMonitorTest {

    private static final int TEST_UID = 10001;
    private static final String TEST_PACKAGE_NAME = "com.test.app";
    private static final String TEST_SERVICE_NAME = "com.test.app.MyService";

    private static final int PERMITTED_MESSAGE_TYPE =
            android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_PCC;
    private static final String PERMITTED_MESSAGE_TYPE_STR = "MESSAGE_ONEWAY_PCC";

    private Context mMockContext;
    private PackageManager mMockPackageManager;
    private CompanionMessageServiceCatalog mCatalog;
    private CompanionMessageServiceMonitor mMonitor;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockPackageManager = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);

        mCatalog = new CompanionMessageServiceCatalog(mMockContext);
        mMonitor = new CompanionMessageServiceMonitor(mCatalog, Runnable::run);

        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        PERMITTED_MESSAGE_TYPE_STR);
        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(Arrays.asList(resolveInfo));
    }

    @Test
    public void testPackageAdditionAndRemoval_updatesCatalogAccordingly() {
        mMonitor.onPackageAdded(TEST_PACKAGE_NAME, TEST_UID);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE))
                .containsExactly(new ComponentName(TEST_PACKAGE_NAME, TEST_SERVICE_NAME));

        mMonitor.onPackageRemoved(TEST_PACKAGE_NAME, TEST_UID);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).isEmpty();
    }

    @Test
    public void testOnPackageUpdateFinished_onServiceRemoved_doesNotReturnService() {
        mMonitor.onPackageAdded(TEST_PACKAGE_NAME, TEST_UID);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).hasSize(1);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(new ArrayList<>());

        mMonitor.onPackageUpdateFinished(TEST_PACKAGE_NAME, TEST_UID);

        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).isEmpty();
    }

    @Test
    public void testOnPackageChanged_onServiceRemoved_doesNotReturnService() {
        mMonitor.onPackageAdded(TEST_PACKAGE_NAME, TEST_UID);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).hasSize(1);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(new ArrayList<>());

        mMonitor.onPackageChanged(TEST_PACKAGE_NAME, TEST_UID, new String[] {TEST_SERVICE_NAME});

        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).isEmpty();
    }
}
