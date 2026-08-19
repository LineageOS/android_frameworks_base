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

import static android.Manifest.permission.ACTIVITY_EMBEDDING;
import static android.Manifest.permission.INTERNAL_SYSTEM_WINDOW;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_TASKS;

import android.annotation.Nullable;
import android.content.pm.ActivityInfo;
import android.os.Process;
import android.os.UserHandle;
import android.util.Slog;
import android.view.Display;
import android.window.DesktopExperienceFlags;

import com.android.internal.protolog.ProtoLog;

import java.util.ArrayList;

/**
 * Helper class to check if placing task or activity on specified display is allowed.
 */
class DisplayLaunchPermissionChecker {
    private static final String TAG = "DisplayLaunchPermissionChecker";

    private final ActivityTaskManagerService mService;

    DisplayLaunchPermissionChecker(ActivityTaskManagerService service) {
        mService = service;
    }

    /** Check if placing task or activity on specified display is allowed. */
    boolean canPlaceEntityOnDisplay(int displayId, int callingPid, int callingUid,
            int initiatorUid, ActivityInfo activityInfo) {
        return canPlaceEntityOnDisplay(displayId, callingPid, callingUid, initiatorUid,
                null /* task */, activityInfo);
    }

    boolean canPlaceEntityOnDisplay(int displayId, int callingPid, int callingUid,
            int initiatorUid, Task task) {
        return canPlaceEntityOnDisplay(displayId, callingPid, callingUid, initiatorUid, task,
                null /* activityInfo */);
    }

    private boolean canPlaceEntityOnDisplay(int displayId, int callingPid, int callingUid,
            int initiatorUid, @Nullable Task task, @Nullable ActivityInfo activityInfo) {
        final DisplayContent displayContent =
                mService.mRootWindowContainer.getDisplayContentOrCreate(displayId);
        if (displayContent == null) {
            return false;
        }

        // Checks with the DWPC of the Display to ensure the activities are allowed.
        final ArrayList<ActivityInfo> activities = new ArrayList<>();
        if (activityInfo != null) {
            activities.add(activityInfo);
        }
        if (task != null) {
            task.forAllActivities((r) -> {
                activities.add(r.info);
            });
        }
        if (!displayContent.mDwpcHelper.canContainActivities(activities,
                displayContent.getWindowingMode())) {
            return false;
        }

        if (displayId == DEFAULT_DISPLAY) {
            // No restrictions for the default display.
            return true;
        }
        if (!mService.mSupportsMultiDisplay) {
            // Can't launch on secondary displays if feature is not supported.
            return false;
        }

        if (!isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid, displayId,
                activityInfo)) {
            // Can't place activities to a display that has restricted launch rules.
            // In this case the request should be made by explicitly adding target display id and
            // by caller with corresponding permissions. See #isCallerAllowedToLaunchOnDisplay().
            return false;
        }

        return true;
    }

    /** Check if caller is allowed to launch activities on specified task display area. */
    boolean isCallerAllowedToLaunchOnTaskDisplayArea(int callingPid, int callingUid,
            int initiatorUid, TaskDisplayArea taskDisplayArea, ActivityInfo aInfo) {
        return isCallerAllowedToLaunchOnDisplay(callingPid, callingUid, initiatorUid,
                taskDisplayArea != null ? taskDisplayArea.getDisplayId() : DEFAULT_DISPLAY, aInfo);
    }

    /** Check if caller is allowed to launch activities on specified display. */
    boolean isCallerAllowedToLaunchOnDisplay(int callingPid, int callingUid, int initiatorUid,
            int launchDisplayId, @Nullable ActivityInfo aInfo) {
        ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: displayId=%d callingPid=%d "
                + "callingUid=%d initiatorUid=%d", launchDisplayId, callingPid, callingUid,
                initiatorUid);

        if (callingPid == -1 && callingUid == -1) {
            ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: no caller info, skip check");
            return true;
        }

        final DisplayContent displayContent =
                mService.mRootWindowContainer.getDisplayContentOrCreate(launchDisplayId);
        if (displayContent == null || displayContent.isRemovedOrInvalid()) {
            Slog.w(TAG, "Launch on display check: display not found");
            return false;
        }

        if ((displayContent.mDisplay.getFlags() & Display.FLAG_REAR) != 0) {
            Slog.w(TAG, "Launch on display check: activity launch is not allowed on rear display");
            return false;
        }

        if (DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()) {
            if (!displayContent.mDisplay.canHostTasks()) {
                Slog.w(TAG, "Launch on display check: activity launch is not allowed on a "
                        + "display that cannot host tasks");
                return false;
            }
        }

        // Check if the caller has enough privileges to embed activities and launch to private
        // displays.
        final int startAnyPerm = mService.checkPermission(INTERNAL_SYSTEM_WINDOW, callingPid,
                callingUid);
        if (startAnyPerm == PERMISSION_GRANTED) {
            ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: allow launch any on display");
            return true;
        }

        // Check if caller is already present on display
        final boolean uidPresentOnDisplay = displayContent.isUidPresent(callingUid);

        final Display display = displayContent.mDisplay;
        if (!display.isTrusted()) {
            // Limit launching on untrusted displays because their contents can be read from Surface
            // by apps that created them.
            if (aInfo == null || (aInfo.flags & ActivityInfo.FLAG_ALLOW_EMBEDDED) == 0) {
                ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: disallow launch on "
                        + "virtual display for not-embedded activity.");
                return false;
            }
            if (com.android.window.flags.Flags.deprecateActivityEmbeddingPermission()) {
                ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: disallow activity "
                        + "embedding on untrusted display (permission deprecated).");
                return false;
            }
            // Check if the caller is allowed to embed activities from other apps.
            if (mService.checkPermission(ACTIVITY_EMBEDDING, callingPid, callingUid)
                    == PERMISSION_DENIED && !uidPresentOnDisplay) {
                ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: disallow activity "
                        + "embedding without permission.");
                return false;
            }
        }

        if (!displayContent.isPrivate()) {
            // Checks if the caller can be shown in the given public display.
            int userId = UserHandle.getUserId(callingUid);
            int displayId = display.getDisplayId();
            boolean allowed = userId == UserHandle.USER_SYSTEM
                    || mService.mWindowManager.mUmInternal.isUserVisible(userId, displayId);
            ProtoLog.d(WM_DEBUG_TASKS,
                    "Launch on display check: %s launch for userId=%d on displayId=%d",
                    (allowed ? "allow" : "disallow"), userId, displayId);
            return allowed;
        }

        // Check if the caller or the real caller is the owner of the display.
        final int ownerUid = display.getOwnerUid();
        if (ownerUid != android.os.Process.INVALID_UID) {
            if (ownerUid == callingUid
                    || (android.companion.virtualdevice.flags.Flags.computerControlStartShortcut()
                            && initiatorUid != android.os.Process.INVALID_UID
                            && ownerUid == initiatorUid)) {
                ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: allow launch for owner"
                        + " of the display");
                return true;
            }
        }

        final int ccSessionOwnerUid =
                mService.mTaskSupervisor.getVirtualDeviceManagerInternal() != null
                        ? mService.mTaskSupervisor.getVirtualDeviceManagerInternal()
                                .getComputerControlSessionOwnerForDisplay(launchDisplayId)
                        : Process.INVALID_UID;
        if (ccSessionOwnerUid != Process.INVALID_UID) {
            if (ccSessionOwnerUid == callingUid
                    || (android.companion.virtualdevice.flags.Flags
                            .computerControlStartShortcut()
                            && ccSessionOwnerUid == initiatorUid)) {
                ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: allow launch for "
                        + "computer control session owner of the display");
                return true;
            }
        }

        if (uidPresentOnDisplay
                || (android.companion.virtualdevice.flags.Flags.computerControlStartShortcut()
                        && displayContent.isUidPresent(initiatorUid))) {
            ProtoLog.d(WM_DEBUG_TASKS, "Launch on display check: allow launch for caller "
                    + "or initiator present on the display");
            return true;
        }

        Slog.w(TAG, "Launch on display check: denied");
        return false;
    }
}
