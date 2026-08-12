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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.DataLeakPreventionRules;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdict;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintJobInfo;

import java.util.List;

/** Local system service interface for {@link DataLeakPreventionService}. */
public abstract class DataLeakPreventionManagerInternal {

    /** Mode flags for content URI access. */
    public static final String EXTRA_CONTENT_URI_MODE_FLAGS =
            "android.app.admin.dataleakprevention.EXTRA_CONTENT_URI_MODE_FLAGS";

    /** Target package name for content URI access. */
    public static final String EXTRA_CONTENT_URI_TARGET_PACKAGE_NAME =
            "android.app.admin.dataleakprevention.EXTRA_CONTENT_URI_TARGET_PACKAGE_NAME";

    /**
     * Called when the Data Leak Prevention policy changes for a user.
     *
     * @param userId the ID of the user whose policy changed
     * @param policy the new Data Leak Prevention policy, or {@code null} to clear the rules
     */
    public abstract void onDataLeakPreventionRulesPolicyChanged(
            @UserIdInt int userId, @Nullable DataLeakPreventionRules policy);

    /**
     * Checks drag and drop action against Data Leak Prevention policies. Returns true if the action
     * is allowed.
     *
     * @param sourceUid the UID of the calling application that started the drag and drop operation
     * @param targetUid the UID of the package that the operation is targeting to drop onto
     * @param clipData the ClipData being transferred in the drag and drop operation
     * @return true if the drag and drop operation is allowed, false otherwise
     */
    public abstract boolean checkDragAndDropAction(
            int sourceUid, int targetUid, @Nullable ClipData clipData);

    /**
     * Returns whether screen capture data leak prevention is enabled for at least one of the
     * specified users.
     *
     * <p>This is used by the system to decide whether the user owning a window is under DLP policy
     * control. A list of user IDs is used to support multiple window scenarios (e.g., capturing a
     * display).
     *
     * @param userIds the list of user IDs representing the owners of the windows to check
     * @return {@code true} if DLP is enabled for at least one user in the list, {@code false}
     *     otherwise
     */
    public abstract boolean isScreenCaptureDataLeakPreventionEnabled(
            @NonNull List<Integer> userIds);

    /**
     * Returns whether screen capture is allowed between the source (captured) and target
     * (capturing) apps.
     *
     * <p>This is a new API backed only by the DLP policy.
     *
     * @param sourceUids the list of UIDs of the source (captured) apps whose windows are being
     *     captured
     * @param targetUid the UID of the target (capturing) app attempting to capture the screen
     * @return the {@link DataLeakPreventionVerdict} indicating if it is allowed
     */
    public abstract DataLeakPreventionVerdict checkScreenCaptureAction(
            @NonNull List<Integer> sourceUids, int targetUid);

    /**
     * Returns whether screen capture is disallowed for the source application regardless of the
     * target application.
     *
     * <p>This method should be called by system services (such as {@code WindowManagerService})
     * when deciding whether to treat windows owned by the application as secure (e.g., applying
     * {@code FLAG_SECURE}).
     *
     * <p>The result is determined with the following precedence:
     *
     * <ol>
     *   <li>If Data Leak Prevention (DLP) policy is active for the user, checks whether any DLP
     *       rule for the application package yields {@code VERDICT_BLOCKED} or {@code
     *       VERDICT_REDACTED} for screen capture of this source application regardless of the
     *       target application.
     *   <li>If DLP policy is not active for the user, falls back to checking the Android Enterprise
     *       (AE) screen capture policy set via {@link #setScreenCaptureDisallowedUser}.
     * </ol>
     *
     * @param sourceAppUid the UID of the source application owning the content/windows
     * @return {@code true} if screen capture is disallowed for the source application regardless of
     *     the target application, {@code false} otherwise
     */
    public abstract boolean isScreenCaptureDisallowed(int sourceAppUid);

    /**
     * Sets whether screen capture is disallowed for a user.
     *
     * <p>This allows the Device Policy Manager Service (DPMS) to set the Android Enterprise (AE)
     * policy (in place of {@link android.app.admin.DevicePolicyCache#isScreenCaptureAllowed}) on
     * screen capture for migration purposes.
     *
     * @param userId the ID of the user
     * @param disallowed {@code true} to disallow screen capture, {@code false} to allow it
     */
    public abstract void setScreenCaptureDisallowedUser(@UserIdInt int userId, boolean disallowed);

    /**
     * Returns the {@link DataLeakPreventionVerdict} indicating whether the screen recording session
     * is allowed by the Data Leak Prevention policy.
     *
     * <p>This is the same as {@link #checkScreenCaptureAction(List, int)} with additional
     * information of the recording session state.
     *
     * @param sourceUids the list of UIDs of the applications whose windows are currently visible in
     *     the recording
     * @param targetUid the UID of the application performing the recording
     * @param sessionState the current state of the recording session (START, UPDATE, STOP)
     * @return the {@link DataLeakPreventionVerdict}
     */
    public abstract DataLeakPreventionVerdict checkScreenRecordingAction(
            @NonNull List<Integer> sourceUids,
            int targetUid,
            @ScreenRecordingSessionState int sessionState);

    /**
     * Checks if data transfer action is managed by Data Leak Prevention policies for the given
     * user.
     *
     * @param userId the ID of the user
     * @return true if data transfer is managed by Data Leak Prevention policies, false otherwise
     */
    public abstract boolean isDataTransferDataLeakPreventionEnabled(@UserIdInt int userId);

    /**
     * Checks if the clip data requires a read check against Data Leak Prevention policies.
     *
     * <p>This method must be called before {@link #precheckClipboardReadAction(String, int,
     * String)} or {@link #checkClipboardReadAction(String, int, String, boolean)}.
     *
     * @param userId the ID of the user
     * @param sourcePackage the package name of the application the data is being copied from
     * @param deviceId the ID of the device the data is being copied from
     * @param clipData the ClipData being copied
     * @return true if read of the clipboard should be checked against Data Leak Prevention
     *     policies, false otherwise
     */
    public abstract boolean isCheckOnClipboardReadRequired(
            @UserIdInt int userId,
            @NonNull String sourcePackage,
            int deviceId,
            @NonNull ClipData clipData);

    /**
     * Pre-checks Data Leak Prevention policy for a clipboard read operation.
     *
     * <p>This method should be called after {@link #isCheckOnClipboardReadRequired(int, String)}.
     *
     * <p>This check would not result in DLP event being generated or reported. Nor would it result
     * in any UX being shown to the user.
     *
     * @param sourcePackage the package name of the application the data is being copied from
     * @param targetUserId the ID of the user reading the clipboard
     * @param targetPackage the package name of the application reading the clipboard
     * @param deviceId the ID of the device the data is being read from
     * @return true if the clipboard read operation should be allowed or warned due to Data Leak
     *     Prevention policies, false otherwise
     */
    public abstract boolean precheckClipboardReadAction(
            @NonNull String sourcePackage,
            @UserIdInt int targetUserId,
            @NonNull String targetPackage,
            int deviceId);

    /**
     * Checks if the clipboard read operation is allowed by Data Leak Prevention policies.
     *
     * <p>This method should be called after {@link #isCheckOnClipboardReadRequired(int, String)}.
     *
     * <p>A DLP event may be generated and reported based on the enforcement action in the policy.
     * In addition, users may see a UX indicating that the clipboard read is blocked or warned.
     *
     * @param sourcePackage the package name of the application the data is being copied from
     * @param targetUserId the ID of the user reading the clipboard
     * @param targetPackage the package name of the application reading the clipboard
     * @param deviceId the ID of the device the data is being read from
     * @return true if the clipboard read operation should be allowed due to Data Leak Prevention
     *     policies, false otherwise
     */
    public abstract boolean checkClipboardReadAction(
            @NonNull String sourcePackage,
            @UserIdInt int targetUserId,
            @NonNull String targetPackage,
            int deviceId);

    /**
     * Evaluates whether a specific app (UID) can be granted access to the given content URI.
     *
     * <p>This method is invoked during the URI permission grant flow to further evaluate whether
     * Data Leak Prevention allows the target UID to be granted access to the URI.
     *
     * @param uri the content URI to check
     * @param targetUid the UID of the application checking for access to the content URI
     * @param extras a bundle containing additional information about the content URI access
     * @return the {@link DataLeakPreventionVerdict} indicating if the content URI access is allowed
     */
    public abstract DataLeakPreventionVerdict checkContentUriPermissionGrant(
            @NonNull Uri uri, int targetUid, @Nullable Bundle extras);

    /**
     * Evaluates whether a specific app (UID) can access the given content URI.
     *
     * <p>This method is invoked during the URI permission check flow to further evaluate whether
     * Data Leak Prevention allows the target UID to access the URI.
     *
     * @param uri the content URI to check
     * @param targetUid the UID of the application checking for access to the content URI
     * @param extras a bundle containing additional information about the content URI access
     * @return the {@link DataLeakPreventionVerdict} indicating if the content URI access is allowed
     */
    public abstract DataLeakPreventionVerdict checkContentUriPermissionCheck(
            @NonNull Uri uri, int targetUid, @Nullable Bundle extras);

    /**
     * Evaluates whether an intent sharing action (such as an activity launch or a result Intent) is
     * allowed under Data Leak Prevention policies.
     *
     * @param sourceUserId the ID of the user owning the application launching the activity or
     *     returning the result
     * @param sourcePackage the package name of the source application providing the intent
     * @param targetUserId the ID of the user profile where the target application will run or
     *     receive the result
     * @param targetPackage the package name of the target application receiving the intent
     * @param intent the {@link Intent} being tested for potential data transfer
     * @return the {@link DataLeakPreventionVerdict} indicating if the intent sharing is allowed
     */
    public abstract DataLeakPreventionVerdict checkIntentSharingAction(
            @UserIdInt int sourceUserId,
            @Nullable String sourcePackage,
            @UserIdInt int targetUserId,
            @Nullable String targetPackage,
            @NonNull Intent intent);

    /**
     * Checks whether a printing action is allowed by Data Leak Prevention policy.
     *
     * @param userId the ID of the user performing the print action
     * @param info the {@link PrintJobInfo} containing details about the print job
     * @return the {@link DataLeakPreventionVerdict} indicating if the print action is allowed
     */
    public abstract DataLeakPreventionVerdict checkPrintingAction(
            @UserIdInt int userId, @NonNull PrintJobInfo info);
}
