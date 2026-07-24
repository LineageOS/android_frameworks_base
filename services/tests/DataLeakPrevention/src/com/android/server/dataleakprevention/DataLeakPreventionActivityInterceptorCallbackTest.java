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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictBlock;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.wm.ActivityInterceptorCallback.ActivityInterceptResult;
import com.android.server.wm.ActivityInterceptorCallback.ActivityInterceptorInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/** Tests for {@link DataLeakPreventionActivityInterceptorCallback}. */
@RunWith(AndroidJUnit4.class)
public class DataLeakPreventionActivityInterceptorCallbackTest {

    @Mock private DataLeakPreventionManagerInternal mDataLeakPreventionManagerInternal;
    private DataLeakPreventionActivityInterceptorCallback mInterceptor;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mInterceptor =
                new DataLeakPreventionActivityInterceptorCallback(
                        mDataLeakPreventionManagerInternal);
    }

    @Test
    public void testOnInterceptActivityLaunch_verdictAllow_returnsNull() {
        when(mDataLeakPreventionManagerInternal.checkIntentSharingAction(
                        anyInt(), any(), anyInt(), any(), any()))
                .thenReturn(new DataLeakPreventionVerdictAllow());
        Intent intent = new Intent("android.intent.action.VIEW");
        ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.packageName = "com.target.pkg";
        activityInfo.applicationInfo = new android.content.pm.ApplicationInfo();
        activityInfo.applicationInfo.uid = 2000;
        ActivityInterceptorInfo info =
                new ActivityInterceptorInfo.Builder(
                                /* callingUid= */ 1000,
                                /* callingPid= */ 2000,
                                /* realCallingUid= */ 1000,
                                /* realCallingPid= */ 2000,
                                /* userId= */ 0,
                                intent,
                                new ResolveInfo(),
                                activityInfo)
                        .setCallingPackage("com.source.pkg")
                        .build();

        ActivityInterceptResult result = mInterceptor.onInterceptActivityLaunch(info);

        verify(mDataLeakPreventionManagerInternal)
                .checkIntentSharingAction(
                        eq(0), eq("com.source.pkg"), eq(0), eq("com.target.pkg"), eq(intent));
        assertThat(result).isNull();
    }

    @Test
    public void testOnInterceptActivityLaunch_verdictBlock_returnsInterceptResult() {
        when(mDataLeakPreventionManagerInternal.checkIntentSharingAction(
                        anyInt(), any(), anyInt(), any(), any()))
                .thenReturn(new DataLeakPreventionVerdictBlock());
        ActivityInterceptorInfo info =
                new ActivityInterceptorInfo.Builder(
                                /* callingUid= */ 1000,
                                /* callingPid= */ 2000,
                                /* realCallingUid= */ 1000,
                                /* realCallingPid= */ 2000,
                                /* userId= */ 0,
                                new Intent("android.intent.action.VIEW"),
                                new ResolveInfo(),
                                new ActivityInfo())
                        .build();

        ActivityInterceptResult result = mInterceptor.onInterceptActivityLaunch(info);

        assertThat(result).isNotNull();
        assertThat(result.getIntent()).isNotNull();
        assertThat(result.getActivityOptions()).isNotNull();
    }
}
