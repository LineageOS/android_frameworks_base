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

import static android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;
import static com.android.window.flags.Flags.FLAG_DEPRECATE_ACTIVITY_EMBEDDING_PERMISSION;

import static com.google.common.truth.Truth.assertThat;

import android.content.pm.ActivityInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.Display;

import androidx.test.filters.MediumTest;

import com.android.server.companion.virtual.VirtualDeviceManagerInternal;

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
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), activityInfo);
        final boolean allowedOnTrustedNullAinfo = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), null);

        assertThat(allowedOnTrusted).isTrue();
        assertThat(allowedOnTrustedNullAinfo).isTrue();

        doReturn(false).when(display).isTrusted();
        final boolean allowedOnUntrusted = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), activityInfo);
        final boolean allowedOnUntrustedNullAinfo = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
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
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedOnCanHostTasks).isTrue();

        doReturn(false).when(display).canHostTasks();
        final boolean allowedOnCannotHostTasks = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedOnCannotHostTasks).isFalse();
    }

    /**
     * Ensures that when the computerControlStartShortcut flag is enabled, an activity launch is
     * allowed on a private display if the initiator UID is the owner of the display, even if the
     * calling UID is not.
     */
    @Test
    @EnableFlags(FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void testDisplayCanLaunchActivities_allowLaunchForInitiatorDisplayOwner() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        final int initiatorUid = 67890;
        spyOn(display);
        spyOn(mDisplayContent);

        // Make it a private display
        doReturn(true).when(mDisplayContent).isPrivate();
        // Set display owner to initiatorUid
        doReturn(initiatorUid).when(display).getOwnerUid();
        // Calling UID is not present on display
        doReturn(false).when(mDisplayContent).isUidPresent(callingUid);
        // Initiator UID is not present on display (only testing owner bypass)
        doReturn(false).when(mDisplayContent).isUidPresent(initiatorUid);

        // Verify that passing initiatorUid as the 3rd argument allows the launch
        final boolean allowedWithOwnerAsInitiator = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedWithOwnerAsInitiator).isTrue();

        // Verify that if initiatorUid is NOT the owner (e.g. some other UID), launch is denied
        final boolean deniedWithOtherInitiator = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, 99999,
                        display.getDisplayId(), activityInfo);
        assertThat(deniedWithOtherInitiator).isFalse();
    }

    /**
     * Ensures that when the computerControlStartShortcut flag is disabled, an activity launch is
     * denied on a private display even if the initiator UID is the owner of the display.
     */
    @Test
    @DisableFlags(FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void testDisplayCanLaunchActivities_flagDisabled_denyLaunchForInitiatorDisplayOwner() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        final int initiatorUid = 67890;
        spyOn(display);
        spyOn(mDisplayContent);

        // Make it a private display
        doReturn(true).when(mDisplayContent).isPrivate();
        // Set display owner to initiatorUid
        doReturn(initiatorUid).when(display).getOwnerUid();
        // Calling UID is not present on display
        doReturn(false).when(mDisplayContent).isUidPresent(callingUid);
        // Initiator UID is not present on display
        doReturn(false).when(mDisplayContent).isUidPresent(initiatorUid);

        // Verify that even with initiatorUid as the owner, launch is denied because flag is off
        final boolean allowedWithOwnerAsInitiator = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedWithOwnerAsInitiator).isFalse();
    }

    /**
     * Ensures that when the computerControlStartShortcut flag is enabled, an activity launch is
     * allowed on a private display if the initiator UID is present on the display, even if the
     * calling UID is not.
     */
    @Test
    @EnableFlags(FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void testDisplayCanLaunchActivities_allowLaunchForInitiatorPresentOnDisplay() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        final int initiatorUid = 67890;
        spyOn(display);
        spyOn(mDisplayContent);

        // Make it a private display
        doReturn(true).when(mDisplayContent).isPrivate();
        // Display owner is some other UID
        doReturn(99999).when(display).getOwnerUid();
        // Calling UID is not present on display
        doReturn(false).when(mDisplayContent).isUidPresent(callingUid);
        // Set initiatorUid to be present on display
        doReturn(true).when(mDisplayContent).isUidPresent(initiatorUid);

        // Verify that passing initiatorUid as the 3rd argument allows the launch
        final boolean allowedWithInitiatorPresent = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                        display.getDisplayId(), activityInfo);
        assertThat(allowedWithInitiatorPresent).isTrue();

        // Verify that if initiatorUid is NOT present, launch is denied
        doReturn(false).when(mDisplayContent).isUidPresent(initiatorUid);
        final boolean deniedWithInitiatorNotPresent = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                        display.getDisplayId(), activityInfo);
        assertThat(deniedWithInitiatorNotPresent).isFalse();
    }

    @Test
    public void testDisplayCanLaunchActivities_allowLaunchForComputerControlSessionOwner() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;
        final VirtualDeviceManagerInternal vdm =
                org.mockito.Mockito.mock(VirtualDeviceManagerInternal.class);
        spyOn(display);
        spyOn(mDisplayContent);
        spyOn(mSupervisor);

        final int displayId = display.getDisplayId();
        doReturn(vdm).when(mSupervisor).getVirtualDeviceManagerInternal();
        doReturn(true).when(mDisplayContent).isPrivate();
        doReturn(1000).when(display).getOwnerUid();
        doReturn(false).when(mDisplayContent).isUidPresent(callingUid);
        doReturn(callingUid).when(vdm).getComputerControlSessionOwnerForDisplay(displayId);

        final boolean allowed = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        displayId, activityInfo);
        assertThat(allowed).isTrue();
    }

    @Test
    @EnableFlags(FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void testDisplayCanLaunchActivities_allowLaunchForCcOwner_asInitiator() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 10050; // Shortcut publisher UID
        final int initiatorUid = 10123; // Agent app UID
        final VirtualDeviceManagerInternal vdm =
                org.mockito.Mockito.mock(VirtualDeviceManagerInternal.class);
        spyOn(display);
        spyOn(mDisplayContent);
        spyOn(mSupervisor);

        final int displayId = display.getDisplayId();
        doReturn(vdm).when(mSupervisor).getVirtualDeviceManagerInternal();
        doReturn(true).when(mDisplayContent).isPrivate();
        doReturn(1000).when(display).getOwnerUid();
        doReturn(false).when(mDisplayContent).isUidPresent(callingUid);
        doReturn(initiatorUid).when(vdm).getComputerControlSessionOwnerForDisplay(displayId);

        final boolean allowed = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                        displayId, activityInfo);
        assertThat(allowed).isTrue();
    }

    /**
     * Ensures that an activity with requiredDisplayCategory is not allowed on the default display
     * when the default display has no matching category.
     */
    @Test
    public void testCanPlaceEntityOnDisplay_defaultDisplay_withRequiredDisplayCategory() {
        final ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.requiredDisplayCategory = "glasses";
        final int callingPid = 12345;
        final int callingUid = 12345;

        final boolean allowed = mAtm.mDisplayLaunchPermissionChecker.canPlaceEntityOnDisplay(
                Display.DEFAULT_DISPLAY, callingPid, callingUid, callingUid, activityInfo);
        assertThat(allowed).isFalse();
    }

    /**
     * Ensures that standard activities without requiredDisplayCategory are allowed on the
     * default display.
     */
    @Test
    public void testCanPlaceEntityOnDisplay_defaultDisplay_withoutRequiredDisplayCategory() {
        final ActivityInfo activityInfo = new ActivityInfo();
        final int callingPid = 12345;
        final int callingUid = 12345;

        final boolean allowed = mAtm.mDisplayLaunchPermissionChecker.canPlaceEntityOnDisplay(
                Display.DEFAULT_DISPLAY, callingPid, callingUid, callingUid, activityInfo);
        assertThat(allowed).isTrue();
    }

    @Test
    @EnableFlags(FLAG_DEPRECATE_ACTIVITY_EMBEDDING_PERMISSION)
    public void testDisplayCanLaunchActivities_disallowUntrusted() {
        final Display display = mDisplayContent.mDisplay;
        final ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.flags |= ActivityInfo.FLAG_ALLOW_EMBEDDED;
        final int callingPid = 12345;
        final int callingUid = 12345;
        spyOn(display);

        doReturn(false).when(display).isTrusted();
        final boolean allowedOnUntrusted = mAtm.mDisplayLaunchPermissionChecker
                .isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, callingUid,
                        display.getDisplayId(), activityInfo);

        assertThat(allowedOnUntrusted).isFalse();
    }
}
