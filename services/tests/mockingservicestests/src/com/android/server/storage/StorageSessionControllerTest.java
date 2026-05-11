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

package com.android.server.storage;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import android.Manifest;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.IActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.quality.Strictness;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class StorageSessionControllerTest {
    private static final String TEST_PACKAGE_NAME = "com.android.providers.media.module";
    private static final int TEST_USER_ID = UserHandle.USER_SYSTEM;
    private static final int TEST_APP_ID = 10001;

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder()
            .mockStatic(ActivityManager.class)
            .setStrictness(Strictness.LENIENT)
            .build();

    @Mock private IActivityManager mAmMock;
    @Mock private Context mContextMock;
    @Mock private PackageManager mPmMock;

    private StorageSessionController mController;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);

        doReturn(mAmMock).when(ActivityManager::getService);

        doReturn(mPmMock).when(mContextMock).getPackageManager();
        doReturn(mock(UserManager.class)).when(mContextMock).getSystemService(UserManager.class);

        mController = new StorageSessionController(mContextMock);
        initStorageService();
    }

    private void initStorageService() throws Exception {
        // Mock MediaStore provider resolution
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.applicationInfo = new ApplicationInfo();
        providerInfo.applicationInfo.packageName = TEST_PACKAGE_NAME;
        providerInfo.applicationInfo.uid = UserHandle.getUid(TEST_USER_ID, TEST_APP_ID);
        doReturn(providerInfo).when(mPmMock)
                .resolveContentProvider(eq(MediaStore.AUTHORITY), anyInt());

        // Mock ExternalStorageService resolution
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "ExternalStorageService";
        serviceInfo.permission = Manifest.permission.BIND_EXTERNAL_STORAGE_SERVICE;
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = serviceInfo;
        doReturn(resolveInfo).when(mPmMock)
                .resolveServiceAsUser(any(Intent.class), anyInt(), eq(TEST_USER_ID));

        mController.onUnlockUser(TEST_USER_ID);
    }

    @Test
    public void testKillExternalStorageService_usesCorrectAppExitReason() throws Exception {
        mController.killExternalStorageService(TEST_USER_ID);

        verify(mAmMock).killApplication(eq(TEST_PACKAGE_NAME), eq(TEST_APP_ID), eq(TEST_USER_ID),
                anyString(),
                eq(ApplicationExitInfo.REASON_OTHER),
                eq(ApplicationExitInfo.SUBREASON_STORAGE_SESSION_RESET));
    }
}
