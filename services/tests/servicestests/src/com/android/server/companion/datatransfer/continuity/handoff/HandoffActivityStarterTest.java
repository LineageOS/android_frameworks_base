/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.handoff;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.HandoffActivityData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.net.Uri;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;

import com.android.server.LocalServices;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffActivityDataMessage;
import com.android.server.wm.ActivityTaskManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.UUID;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class HandoffActivityStarterTest {

    private static final int USER_ID = 0;

    @Mock private Context mMockContext;
    @Mock private PackageManagerInternal mMockPackageManagerInternal;
    @Mock private ActivityTaskManagerInternal mMockActivityTaskManagerInternal;

    private HandoffActivityStarter mHandoffActivityStarter;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        when(mMockContext.getBasePackageName()).thenReturn("com.android.companion");
        when(mMockContext.getAttributionTag()).thenReturn("tag");
        LocalServices.addService(
                ActivityTaskManagerInternal.class, mMockActivityTaskManagerInternal);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManagerInternal);

        mHandoffActivityStarter = new HandoffActivityStarter(USER_ID, mMockContext);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
    }

    @Test
    public void start_success() throws Exception {
        // Create a HandoffActivityData mapped to an installed package.
        HandoffActivityDataMessage activityData = createTestHandoffActivity(true, false);

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_SUCCESS);

        // Start the activity.
        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify the activity was started.
        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(1);
        verifyActivityStartAttempted(attempts.get(0), activityData);
    }

    @Test
    public void start_notInstalled_fallsBackToWeb() throws Exception {
        // Create a test HandoffActivityData with an uninstalled package but a fallback URI.
        HandoffActivityDataMessage activityData = createTestHandoffActivity(false, true);

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_SUCCESS);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify only one launch attempt was made, and it is for the fallback URI.
        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(1);
        verifyActivityStartAttempted(attempts.get(0), activityData.activity().getFallbackUri());
    }

    @Test
    public void start_notInstalledNoFallback_returnsFalse() throws Exception {
        // Create a test HandoffActivityData with an uninstalled package and no fallback URI.
        HandoffActivityDataMessage activityData = createTestHandoffActivity(false, false);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify no launch attempts were made.
        assertThat(result).isFalse();
        verify(mMockActivityTaskManagerInternal, never())
                .startActivityWithConfig(any(), any(), any(), any(), anyInt());
    }

    @Test
    public void start_nativeFails_fallsBackToWeb() throws Exception {
        // Create a test HandoffActivityData with an installed package and a fallback URI.
        HandoffActivityDataMessage activityData = createTestHandoffActivity(true, true);

        // Native launch fails, but fallback succeeds.
        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_ABORTED, ActivityManager.START_SUCCESS);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify two launch attempts were made - one native and one web fallback.
        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(2);
        verifyActivityStartAttempted(attempts.get(0), activityData);
        verifyActivityStartAttempted(attempts.get(1), activityData.activity().getFallbackUri());
    }

    @Test
    public void start_nativeFailsNoFallback_returnsFalse() throws Exception {
        // Create a test HandoffActivityData with an installed package and no fallback URI.
        HandoffActivityDataMessage activityData = createTestHandoffActivity(true, false);

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_ABORTED);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify only one launch attempt was made.
        assertThat(result).isFalse();
        getActivityStartAttempts(1);
    }

    @Test
    public void start_webOnly_usesFallbackURI() throws Exception {
        Uri fallbackUri = Uri.parse("https://www.example.com");
        HandoffActivityData handoffActivityData = HandoffActivityData.createWebHandoff(fallbackUri);
        HandoffActivityDataMessage handoffActivityDataMessage =
                new HandoffActivityDataMessage(handoffActivityData, List.of());

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_SUCCESS);

        boolean result = mHandoffActivityStarter.start(handoffActivityDataMessage);

        // Verify only one launch attempt was made, and it is for the fallback URI.
        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(1);
        verifyActivityStartAttempted(attempts.get(0), fallbackUri);
    }

    @Test
    public void start_installedForDifferentUser_fallsBackToWeb() throws Exception {
        int otherUserId = USER_ID + 1;
        String packageName = "com.example." + UUID.randomUUID().toString();
        ComponentName componentName = new ComponentName(packageName, packageName + ".Activity");
        ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.exported = true;
        when(mMockPackageManagerInternal.getActivityInfo(
                        eq(componentName),
                        eq((long) (PackageManager.MATCH_DIRECT_BOOT_AWARE
                                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)),
                        anyInt(),
                        eq(otherUserId)))
                .thenReturn(activityInfo);
        when(mMockPackageManagerInternal.getActivityInfo(
                        eq(componentName),
                        eq((long) (PackageManager.MATCH_DIRECT_BOOT_AWARE
                                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)),
                        anyInt(),
                        eq(USER_ID)))
                .thenReturn(null);

        HandoffActivityData.Builder builder = new HandoffActivityData.Builder(componentName);
        builder.setFallbackUri(Uri.parse("https://www.example.com"));
        HandoffActivityDataMessage activityDataMessage =
                new HandoffActivityDataMessage(builder.build(), List.of());

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), eq(USER_ID)))
                .thenReturn(ActivityManager.START_SUCCESS);

        boolean result = mHandoffActivityStarter.start(activityDataMessage);

        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(1);
        verifyActivityStartAttempted(
                attempts.get(0), activityDataMessage.activity().getFallbackUri());
    }

    @Test
    public void start_notExported_fallsBackToWeb() throws Exception {
        // Create a test HandoffActivityData with an unexported package but a fallback URI.
        HandoffActivityDataMessage activityData =
                createTestHandoffActivity(true, /* exported= */ false, true);

        when(mMockActivityTaskManagerInternal.startActivityWithConfig(
                        any(), any(), any(), any(), anyInt()))
                .thenReturn(ActivityManager.START_SUCCESS);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify only one launch attempt was made, and it is for the fallback URI.
        assertThat(result).isTrue();
        List<Intent> attempts = getActivityStartAttempts(1);
        verifyActivityStartAttempted(attempts.get(0), activityData.activity().getFallbackUri());
    }

    @Test
    public void start_notExportedNoFallback_returnsFalse() throws Exception {
        // Create a test HandoffActivityData with an unexported package and no fallback URI.
        HandoffActivityDataMessage activityData =
                createTestHandoffActivity(true, /* exported= */ false, false);

        boolean result = mHandoffActivityStarter.start(activityData);

        // Verify no launch attempts were made.
        assertThat(result).isFalse();
        verify(mMockActivityTaskManagerInternal, never())
                .startActivityWithConfig(any(), any(), any(), any(), anyInt());
    }

    private static void verifyActivityStartAttempted(Intent actual, Uri expectedUri) {
        assertThat(actual.getAction()).isEqualTo(Intent.ACTION_VIEW);
        assertThat(actual.getData()).isEqualTo(expectedUri);
    }

    private static void verifyActivityStartAttempted(
            Intent actual, HandoffActivityDataMessage expected) {

        assertThat(actual.getComponent()).isEqualTo(expected.activity().getComponentName());
        assertThat(actual.getExtras().size()).isEqualTo(expected.activity().getExtras().size());
        for (String key : actual.getExtras().keySet()) {
            assertThat(actual.getExtras().getString(key))
                    .isEqualTo(expected.activity().getExtras().getString(key));
        }
    }

    private List<Intent> getActivityStartAttempts(int expectedCount) {
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mMockActivityTaskManagerInternal, times(expectedCount))
                .startActivityWithConfig(any(), any(), intentCaptor.capture(), any(), eq(USER_ID));
        return intentCaptor.getAllValues();
    }

    private HandoffActivityDataMessage createTestHandoffActivity(
            boolean installed, boolean hasFallbackUri) throws Exception {
        return createTestHandoffActivity(installed, /* exported= */ true, hasFallbackUri);
    }

    private HandoffActivityDataMessage createTestHandoffActivity(
            boolean installed, boolean exported, boolean hasFallbackUri) throws Exception {

        String packageName = "com.example." + UUID.randomUUID().toString();
        ComponentName componentName = new ComponentName(packageName, packageName + ".Activity");
        if (installed) {
            ActivityInfo activityInfo = new ActivityInfo();
            activityInfo.exported = exported;
            when(mMockPackageManagerInternal.getActivityInfo(
                            eq(componentName),
                            eq((long) (PackageManager.MATCH_DIRECT_BOOT_AWARE
                                    | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)),
                            anyInt(),
                            eq(USER_ID)))
                    .thenReturn(activityInfo);
        } else {
            when(mMockPackageManagerInternal.getActivityInfo(
                            eq(componentName),
                            eq((long) (PackageManager.MATCH_DIRECT_BOOT_AWARE
                                    | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)),
                            anyInt(),
                            eq(USER_ID)))
                    .thenReturn(null);
        }
        HandoffActivityData.Builder builder = new HandoffActivityData.Builder(componentName);
        PersistableBundle extras = new PersistableBundle();
        extras.putString("key", "value");
        builder.setExtras(extras);
        if (hasFallbackUri) {
            builder.setFallbackUri(Uri.parse("https://www.example.com"));
        }
        return new HandoffActivityDataMessage(builder.build(), List.of());
    }
}
