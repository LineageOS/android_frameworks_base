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

package com.android.server.servicewatcher;

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.app.ActivityManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class CurrentUserServiceSupplierTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String ACTION = "test.action";
    private static final String CALLER_PERMISSION = "android.permission.TEST_CALLER_PERMISSION";
    private static final String SERVICE_PERMISSION = "android.permission.TEST_SERVICE_PERMISSION";
    private static final String PACKAGE_NAME = "com.test.service";
    private static final String CLASS_NAME = "com.test.service.TestService";

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private ActivityManagerInternal mActivityManagerInternal;

    private ActivityManagerInternal mPreviousActivityManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mPreviousActivityManager = LocalServices.getService(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);

        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mActivityManagerInternal.getCurrentUserId()).thenReturn(0);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        if (mPreviousActivityManager != null) {
            LocalServices.addService(ActivityManagerInternal.class, mPreviousActivityManager);
        }
    }

    @Test
    public void testGetServiceInfo_missingServicePermission_disqualified() {
        ResolveInfo resolveInfo = createResolveInfo(CALLER_PERMISSION);
        when(mPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(resolveInfo));
        when(mContext.checkPermission(eq(SERVICE_PERMISSION), anyInt(), anyInt()))
                .thenReturn(PERMISSION_DENIED);

        CurrentUserServiceSupplier supplier = CurrentUserServiceSupplier.create(
                mContext, ACTION, /* explicitPackage= */ null, CALLER_PERMISSION,
                SERVICE_PERMISSION);

        assertThat(supplier.getServiceInfo()).isNull();
    }

    @Test
    public void testGetServiceInfo_missingCallerPermission_disqualified() {
        ResolveInfo resolveInfo = createResolveInfo(/* declaredPermission= */ null);
        when(mPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(resolveInfo));
        when(mContext.checkPermission(eq(SERVICE_PERMISSION), anyInt(), anyInt()))
                .thenReturn(PERMISSION_GRANTED);

        CurrentUserServiceSupplier supplier = CurrentUserServiceSupplier.create(
                mContext, ACTION, /* explicitPackage= */ null, CALLER_PERMISSION,
                SERVICE_PERMISSION);

        assertThat(supplier.getServiceInfo()).isNull();
    }

    @Test
    public void testGetServiceInfo_allPermissionsSatisfied_returnsService() {
        ResolveInfo resolveInfo = createResolveInfo(CALLER_PERMISSION);
        when(mPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(resolveInfo));
        when(mContext.checkPermission(eq(SERVICE_PERMISSION), anyInt(), anyInt()))
                .thenReturn(PERMISSION_GRANTED);

        CurrentUserServiceSupplier supplier = CurrentUserServiceSupplier.create(
                mContext, ACTION, /* explicitPackage= */ null, CALLER_PERMISSION,
                SERVICE_PERMISSION);

        CurrentUserServiceSupplier.BoundServiceInfo boundServiceInfo = supplier.getServiceInfo();
        assertThat(boundServiceInfo).isNotNull();
        assertThat(boundServiceInfo.getComponentName())
                .isEqualTo(new ComponentName(PACKAGE_NAME, CLASS_NAME));
    }

    private ResolveInfo createResolveInfo(String declaredPermission) {
        ResolveInfo resolveInfo = new ResolveInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = PACKAGE_NAME;
        serviceInfo.name = CLASS_NAME;
        serviceInfo.permission = declaredPermission;
        serviceInfo.applicationInfo = new android.content.pm.ApplicationInfo();
        serviceInfo.applicationInfo.packageName = PACKAGE_NAME;
        resolveInfo.serviceInfo = serviceInfo;
        return resolveInfo;
    }
}
