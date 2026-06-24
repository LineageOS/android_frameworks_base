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

package com.android.server.wm;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;

import static com.google.common.truth.Truth.assertThat;

import android.content.pm.ActivityInfo;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.Display;

import androidx.test.filters.MediumTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the {@link DisplayLaunchPermissionChecker} class.
 *
 * Build/Install/Run:
 * atest WmTests:DisplayLaunchPermissionCheckerTests
 */
@MediumTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class DisplayLaunchPermissionCheckerTests extends WindowTestsBase {

    /**
     * Ensures that a trusted display can launch arbitrary activity and an untrusted display can't.
     */
    @Test
    public void testDisplayCanLaunchActivities_trustedDisplay() {
        final Display display = mDisplayContent.mDisplay;
        // An empty info without FLAG_ALLOW_EMBEDDED.
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        spyOn(display);

        doReturn(true).when(display).isTrusted();
        final boolean allowedOnTrusted = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), activityInfo);
        final boolean allowedOnTrustedNullAinfo = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), null);

        assertThat(allowedOnTrusted).isTrue();
        assertThat(allowedOnTrustedNullAinfo).isTrue();

        doReturn(false).when(display).isTrusted();
        final boolean allowedOnUntrusted = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), activityInfo);
        final boolean allowedOnUntrustedNullAinfo = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), null);

        assertThat(allowedOnUntrusted).isFalse();
        assertThat(allowedOnUntrustedNullAinfo).isFalse();
    }

    /**
     * Ensures that an arbitrary activity can be launched on a display the can host tasks, and
     * cannot be launched on a display that cannot host tasks.
     */
    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testDisplayCanLaunchActivities_canHostTasksDisplay() {
        final Display display = mDisplayContent.mDisplay;
        // An empty info without FLAG_ALLOW_EMBEDDED.
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        spyOn(display);

        doReturn(true).when(display).canHostTasks();
        final boolean allowedOnCanHostTasks = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedOnCanHostTasks).isTrue();

        doReturn(false).when(display).canHostTasks();
        final boolean allowedOnCannotHostTasks = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedOnCannotHostTasks).isFalse();
    }
}
