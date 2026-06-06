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

import java.util.Arrays;
import java.util.List;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class CompanionMessageServiceCatalogTest {

    private static final String TEST_PACKAGE_NAME = "com.test.app";
    private static final String TEST_SERVICE_NAME = "com.test.app.MyService";

    private static final int PERMITTED_MESSAGE_TYPE =
            android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_PCC;
    private static final String PERMITTED_MESSAGE_TYPE_STR = "MESSAGE_ONEWAY_PCC";

    private static final int FORBIDDEN_MESSAGE_TYPE =
            android.companion.CompanionDeviceManager.MESSAGE_REQUEST_PING;
    private static final String FORBIDDEN_MESSAGE_TYPE_STR = "MESSAGE_REQUEST_PING";

    private Context mMockContext;
    private PackageManager mMockPackageManager;
    private CompanionMessageServiceCatalog mCatalog;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockPackageManager = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockPackageManager.checkPermission(any(String.class), any(String.class)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mCatalog = new CompanionMessageServiceCatalog(mMockContext);
    }

    @Test
    public void testRegisterComponentsForPackage_validService_addsToMap() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        PERMITTED_MESSAGE_TYPE_STR);

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        Set<ComponentName> services = mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE);
        assertThat(services)
                .containsExactly(new ComponentName(TEST_PACKAGE_NAME, TEST_SERVICE_NAME));
    }

    @Test
    public void testRegisterComponentsForPackage_forbiddenMessageType_doesNotAdd() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        FORBIDDEN_MESSAGE_TYPE_STR);

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        Set<ComponentName> services = mCatalog.getServicesForMessageType(FORBIDDEN_MESSAGE_TYPE);
        assertThat(services).isEmpty();
    }

    @Test
    public void testRegisterComponentsForPackage_missingPermission_doesNotAdd() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        /* permission= */ null,
                        PERMITTED_MESSAGE_TYPE_STR);

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        Set<ComponentName> services = mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE);
        assertThat(services).isEmpty();
    }

    @Test
    public void testRegisterComponentsForPackage_missingMetadata_doesNotAdd() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        /* messageTypeStr= */ null);

        resolveInfo.serviceInfo.metaData = null;

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).isEmpty();
    }

    @Test
    public void testRegisterComponentsForPackage_missingReceiverPermission_doesNotAdd() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        PERMITTED_MESSAGE_TYPE_STR);

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        when(mMockPackageManager.checkPermission(
                        Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC, TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        Set<ComponentName> services = mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE);
        assertThat(services).isEmpty();
    }

    @Test
    public void testUnregisterComponentsForPackage() {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        PERMITTED_MESSAGE_TYPE_STR);

        List<ResolveInfo> resolveInfos = Arrays.asList(resolveInfo);

        when(mMockPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(resolveInfos);

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).hasSize(1);

        mCatalog.unregisterComponentsForPackage(TEST_PACKAGE_NAME);
        assertThat(mCatalog.getServicesForMessageType(PERMITTED_MESSAGE_TYPE)).isEmpty();
    }
}
