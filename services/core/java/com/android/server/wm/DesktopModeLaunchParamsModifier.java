/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE_PER_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK;

import static com.android.server.wm.DesktopModeHelper.canEnterDesktopMode;
import static com.android.server.wm.LaunchParamsUtil.getPreferredLaunchTaskDisplayArea;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.app.WindowConfiguration;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.provider.Settings;
import android.util.Slog;
import android.view.Display;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.policy.DesktopModeCompatPolicy;
import com.android.internal.policy.WindowingExemptionsInfo;
import com.android.server.wm.LaunchParamsController.DefaultLaunchParamsModifier;
import com.android.window.flags.Flags;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The class that defines default launch params for tasks in desktop mode
 */
class DesktopModeLaunchParamsModifier extends DefaultLaunchParamsModifier {
    private static final String ACTION_DRAG_DROP_VIEW =
            "org.chromium.chrome.browser.dragdrop.action.VIEW";

    @NonNull
    private final Context mContext;
    @NonNull
    private final ActivityTaskManagerService mAtms;

    @NonNull
    private final DesktopModeCompatPolicy mDesktopModeCompatPolicy;

    private static final String TAG = "DesktopModeLaunchParamsModifier";

    DesktopModeLaunchParamsModifier(@NonNull Context context,
            @NonNull ActivityTaskManagerService atms,
            @NonNull DesktopModeCompatPolicy desktopCompatModePolicy) {
        mContext = context;
        mAtms = atms;
        mDesktopModeCompatPolicy = desktopCompatModePolicy;
    }

    @Override
    public int onCalculate(@Nullable Task task, @Nullable ActivityInfo.WindowLayout layout,
            @Nullable ActivityRecord activity, @Nullable ActivityRecord source,
            @Nullable ActivityOptions options, @Nullable ActivityStarter.Request request, int phase,
            @NonNull LaunchParamsController.LaunchParams currentParams,
            @NonNull LaunchParamsController.LaunchParams outParams) {

        initLogBuilder("DesktopModeLaunchParamsModifier", phase, task, activity);
        int result = calculate(task, layout, activity, source, options, request, phase,
                currentParams, outParams);
        if (outParams.mWindowingMode == WINDOWING_MODE_FULLSCREEN) {
            outParams.mIsTaskMoveDisallowed = true;
        }
        mResult = result;
        outputLog();
        return result;
    }

    private int calculate(@Nullable Task task, @Nullable ActivityInfo.WindowLayout layout,
            @Nullable ActivityRecord activity, @Nullable ActivityRecord source,
            @Nullable ActivityOptions options, @Nullable ActivityStarter.Request request, int phase,
            @NonNull LaunchParamsController.LaunchParams currentParams,
            @NonNull LaunchParamsController.LaunchParams outParams) {

        if (!canEnterDesktopMode(mContext)) {
            appendLog("desktop mode is not enabled, skipping");
            return RESULT_SKIP;
        }

        // Determine the suggested display area to launch the activity/task.
        TaskDisplayArea suggestedDisplayArea = getPreferredLaunchTaskDisplayArea(mAtms,
                task, options, source, currentParams, activity, request, this::appendLog);

        boolean isDisplayChangedByProjectedMode = false;
        // In projected mode, when launching an existing task, we apply the special display area
        // policy.
        if (Flags.projectedModeLaunchKeepSourceDisplayBugfix() && isInProjectedMode()
                && task != null && task.getTopMostActivity() != null) {
            final TaskDisplayArea projectedDisplayArea =
                    getPreferredDisplayAreaInProjectedMode(activity, options, source);
            if (projectedDisplayArea != null && projectedDisplayArea != suggestedDisplayArea) {
                isDisplayChangedByProjectedMode = true;
                suggestedDisplayArea = projectedDisplayArea;
                appendLog("projected-mode-display-override=" + suggestedDisplayArea.getDisplayId());
            }
        }

        outParams.mPreferredTaskDisplayArea = suggestedDisplayArea;
        final DisplayContent display = suggestedDisplayArea.mDisplayContent;
        appendLog("display-id=" + display.getDisplayId()
                + " task-display-area-windowing-mode=" + suggestedDisplayArea.getWindowingMode()
                + " suggested-display-area=" + suggestedDisplayArea);

        if (!isDesktopModeSupportedOnDisplay(display)) {
            appendLog("desktop mode is not supported on displayId=" + display.getDisplayId());
            // If the projected mode policy relocated an existing task to a non-desktop display,
            // return RESULT_DONE to prevent TaskLaunchParamsModifier from overriding the preferred
            // display.
            if (isDisplayChangedByProjectedMode) {
                outParams.mWindowingMode = WINDOWING_MODE_UNDEFINED;
                appendLog("projected-mode-finalize-non-desktop-display=" + display.getDisplayId());
                return RESULT_DONE;
            }
            return RESULT_SKIP;
        }

        if (Flags.respectDisplayPhaseInModifiers() && phase == PHASE_DISPLAY) {
            return RESULT_DONE;
        }

        final boolean inDesktopMode = suggestedDisplayArea.inFreeformWindowingMode()
                || suggestedDisplayArea.getTopMostVisibleNonAotFreeformActivity() != null;
        appendLog("inDesktopMode=" + inDesktopMode);
        if (task == null && (isRequestingFreeformWindowMode(null, options) || inDesktopMode)) {
            if (activity != null) {
                WindowingExemptionsInfo exemptionsInfo = new WindowingExemptionsInfo.Builder()
                        .setBaseActivity(activity.mActivityComponent)
                        .setTopActivity(activity.mActivityComponent)
                        .setIsTopActivityNoDisplay(activity.isNoDisplay())
                        .setIsActivityStackTransparent(!activity.occludesParent())
                        .setNumActivities(1)
                        .setUserId(activity.mUserId)
                        .setTopActivityInfo(activity.info)
                        .setTopActivityType(activity.getActivityType())
                        .build();
                if (mDesktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(
                        exemptionsInfo)) {
                    appendLog("activity exempt from desktop, launching in fullscreen");
                    outParams.mWindowingMode = WINDOWING_MODE_FULLSCREEN;
                    return RESULT_DONE;
                }
                if (mDesktopModeCompatPolicy.isPackageLaunchInFullscreen(activity.info)) {
                    appendLog("force-launch-in-fullscreen-by-allowlist");
                    outParams.mWindowingMode = WINDOWING_MODE_FULLSCREEN;
                    return RESULT_DONE;
                }
            }
            if (options != null) {
                final int windowingMode = options.getLaunchWindowingMode();
                if (windowingMode == WINDOWING_MODE_FREEFORM) {
                    // Launching freeform in desktop but not ready to resolve bounds since task is
                    // null, return RESULT_DONE to prevent other modifiers from setting bounds.
                    outParams.mWindowingMode = windowingMode;
                    appendLog("launch-freeform");
                    return RESULT_DONE;
                }
            }
        }

        boolean hasLaunchWindowingMode = false;
        final int desktopFirstOverrideWindowingMode = getWindowingModeForDesktopFirstPolicy(
                activity, task, source, options, suggestedDisplayArea);
        if (desktopFirstOverrideWindowingMode != WINDOWING_MODE_UNDEFINED) {
            outParams.mWindowingMode = desktopFirstOverrideWindowingMode;
            if (task == null) {
                // Windowing mode is resolved by desktop-first policy but not ready to resolve
                // bounds since task is null, return RESULT_DONE to prevent other modifiers from
                // overwriting the params.
                return RESULT_DONE;
            }
            if (outParams.mWindowingMode == WINDOWING_MODE_FULLSCREEN) {
                // The desktop-first policy decides to use WINDOWING_MODE_FULLSCREEN with intention,
                // return RESULT_DONE to prevent other modifiers from overwriting the params.
                return RESULT_DONE;
            }
            hasLaunchWindowingMode = true;
        }

        if (task == null || !task.isAttached()) {
            appendLog("task null, skipping");
            return RESULT_SKIP;
        }

        if (!isEnteringDesktopMode(activity, task, source, options, suggestedDisplayArea)
                && outParams.mWindowingMode != WINDOWING_MODE_FREEFORM) {
            appendLog("not entering desktop mode, skipping");
            if (currentParams.mWindowingMode == WINDOWING_MODE_FREEFORM) {
                appendLog("clearing freeform windowing mode from current params");
                outParams.mWindowingMode = WINDOWING_MODE_UNDEFINED;
                return RESULT_CONTINUE;
            }
            return RESULT_SKIP;
        }

        if (options != null && options.getLaunchWindowingMode() == WINDOWING_MODE_FULLSCREEN) {
            appendLog("respecting fullscreen activity option");
            outParams.mWindowingMode = WINDOWING_MODE_FULLSCREEN;
            return RESULT_DONE;
        }

        // If activity is null attempt to use task top activity if available.
        final ActivityRecord targetActivity = activity != null ? activity
                : task.getTopMostActivity();

        if (targetActivity != null) {
            final boolean isActivityStackTransparent = !task.forAllActivities(r ->
                    (r.occludesParent())) && !targetActivity.occludesParent();
            final AtomicInteger numActivities = new AtomicInteger(1);
            task.forAllActivities((r) -> {
                numActivities.incrementAndGet();
            });
            WindowingExemptionsInfo exemptionsInfo = new WindowingExemptionsInfo.Builder()
                    .setBaseActivity(targetActivity.mActivityComponent)
                    .setTopActivity(targetActivity.mActivityComponent)
                    .setIsTopActivityNoDisplay(targetActivity.isNoDisplay())
                    .setIsActivityStackTransparent(isActivityStackTransparent)
                    .setNumActivities(numActivities.get())
                    .setUserId(task.getUserId())
                    .setTopActivityInfo(targetActivity.info)
                    .setTopActivityType(targetActivity.getActivityType())
                    .build();
            if (mDesktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(
                    exemptionsInfo)) {
                preserveOptionLaunchBounds(options, display, task, targetActivity);
                appendLog("activity exempt from desktop, launching in fullscreen");
                outParams.mWindowingMode = WINDOWING_MODE_FULLSCREEN;
                return RESULT_DONE;
            }
            if (mDesktopModeCompatPolicy.isPackageLaunchInFullscreen(targetActivity.info)) {
                appendLog("force-launch-in-fullscreen-by-allowlist");
                outParams.mWindowingMode = WINDOWING_MODE_FULLSCREEN;
                return RESULT_DONE;
            }
        }

        final Task organizerTask = task.getCreatedByOrganizerTask();
        // If task is already launched, check if organizer task matches the target display.
        final boolean inDesktopFirstContainer =
                suggestedDisplayArea.inFreeformWindowingMode() || (
                        organizerTask != null
                                && organizerTask.inFreeformWindowingMode()
                                && organizerTask.getDisplayId() == display.getDisplayId());
        // In multiple desks, freeform tasks are always children of a root task controlled
        // by DesksOrganizer, so don't skip resolving freeform bounds.
        if (organizerTask != null && !inDesktopFirstContainer) {
            appendLog("has created-by-organizer-task, skipping");
            return RESULT_SKIP;
        }

        if (!task.isActivityTypeStandardOrUndefined()) {
            appendLog("not standard or undefined activity type, skipping");
            return RESULT_SKIP;
        }

        if (source != null && source.getTask() != null) {
            final Task sourceTask = source.getTask();
            // Don't explicitly set to freeform if task is launching in full-screen in desktop-first
            // container, as it should already inherit freeform by default if undefined.
            boolean isFullscreenInDeskTask = inDesktopFirstContainer && !hasLaunchWindowingMode
                    && task.getWindowingMode() == WINDOWING_MODE_FULLSCREEN;
            if (!isFullscreenInDeskTask) {
                // If trampoline source is not freeform but we are entering or in desktop mode,
                // ignore the source windowing mode and set the windowing mode to freeform.
                outParams.mWindowingMode = WINDOWING_MODE_FREEFORM;
                appendLog("freeform window mode applied to task trampoline");
                if (persisitSourceBoundsForTabTearingTrampoline(source, activity)) {
                    outParams.mBounds.set(sourceTask.getBounds());
                    return RESULT_DONE;
                }
            } else {
                // In Proto2, trampoline task launches of an existing background task can result in
                // the previous windowing mode to be restored even if the desktop mode state has
                // changed. Let task launches inherit the windowing mode from the source task if
                // available, which should have the desired windowing mode set by WM Shell.
                // See b/286929122.
                outParams.mWindowingMode = sourceTask.getWindowingMode();
                appendLog("inherit-from-source=" + outParams.mWindowingMode);
            }
            hasLaunchWindowingMode = true;
            if (isFullscreenInDeskTask) {
                // Return early to prevent freeform bounds always being set in multi-desk mode for
                // fullscreen tasks. Tasks should inherit from parent bounds.
                appendLog("launch-in-fullscreen");
                return RESULT_DONE;
            }
        }

        if (phase == PHASE_WINDOWING_MODE) {
            return RESULT_DONE;
        }

        final Rect validOptionBounds = DesktopModeBoundsCalculator.validateOptionBounds(
                options, display, task, targetActivity);
        if (validOptionBounds == null && task.hasOverrideBounds()) {
            final Rect requestedOverrideBounds = task.getRequestedOverrideBounds();
            final Rect overrideTaskBounds = new Rect(requestedOverrideBounds);
            if (Flags.enableAdjustRestoredBoundsInFallbackDisplay()
                    && currentParams.mPreferredDisplayNotFound) {
                final int layoutDirection = mAtms.mRootWindowContainer.getConfiguration()
                        .getLayoutDirection();
                LaunchParamsUtil.adjustBoundsToFitInDisplayArea(suggestedDisplayArea,
                        layoutDirection, layout, overrideTaskBounds);
            }
            if (areTaskBoundsValidForDisplay(overrideTaskBounds, display)) {
                // We are in desktop, return result done to prevent other modifiers from
                // modifying exiting task bounds or resolved windowing mode.
                outParams.mBounds.set(overrideTaskBounds);
                appendLog("task-has-override-bounds=" + requestedOverrideBounds);
                if (Flags.enableAdjustRestoredBoundsInFallbackDisplay()
                        && currentParams.mPreferredDisplayNotFound) {
                    appendLog("adjusted-bounds-on-suggested-display=" + outParams.mBounds);
                }
                return RESULT_DONE;
            }
        }

        ActivityRecord topVisibleFreeformActivity =
                task.getDisplayContent().getTopMostVisibleNonAotFreeformActivity();
        final Rect inheritedBounds = getInheritedExistingTaskBounds(source,
                topVisibleFreeformActivity, targetActivity, task);
        if (inheritedBounds != null) {
            appendLog("inheriting bounds from existing closing instance");
            outParams.mBounds.set(inheritedBounds);
            appendLog("final desktop mode task bounds set to " + outParams.mBounds);
            // Return result done to prevent other modifiers from changing or cascading bounds.
            return RESULT_DONE;
        }

        DesktopModeBoundsCalculator.updateInitialBounds(task, layout, targetActivity, options,
                display, outParams, this::appendLog);
        appendLog("final desktop mode task bounds set to " + outParams.mBounds);
        if (!Flags.enableDesktopWindowingModeModifierDone()) {
            if (options != null && options.getFlexibleLaunchSize()) {
                // Return result done to prevent other modifiers from respecting option bounds and
                // applying further cascading. Since other modifiers are being skipped in this case,
                // this modifier is now also responsible to respecting the options launch windowing
                // mode.
                outParams.mWindowingMode = options.getLaunchWindowingMode();
                appendLog("inherit-options=" + options.getLaunchWindowingMode());
                return RESULT_DONE;
            }
            if (hasLaunchWindowingMode) {
                return RESULT_DONE;
            }
            return RESULT_CONTINUE;
        }

        if (options != null && (options.getFlexibleLaunchSize()
                || options.getLaunchWindowingMode() == WINDOWING_MODE_FREEFORM)) {
            // Since this modifier returns RESULT_DONE, other modifiers are skipped. Therefore,
            // this modifier is responsible for explicitly respecting the options launch
            // windowing mode when requested.
            outParams.mWindowingMode = options.getLaunchWindowingMode();
            appendLog("inherit-options=" + options.getLaunchWindowingMode());
        }
        return RESULT_DONE;
    }

    /**
     * Returns true if a task is entering desktop mode, due to its windowing mode being freeform or
     * if there exists other freeform tasks on the display.
     */
    @VisibleForTesting
    boolean isEnteringDesktopMode(
            @Nullable ActivityRecord activity,
            @NonNull Task task,
            @Nullable ActivityRecord source,
            @Nullable ActivityOptions options,
            @NonNull TaskDisplayArea taskDisplayArea) {
        if (isRequestingFreeformWindowMode(task, options)) {
            // It's launching in freeform without any modifications.
            return true;
        }

        if (!checkSourceWindowModesCompatible(task, options)) {
            // It's launching in incompatible mode.
            return false;
        }

        if (taskDisplayArea.inFreeformWindowingMode()) {
            // The display is in desktop-first mode but non-freeform mode is requested.
            return false;
        }

        //  As freeform non-AoT tasks cannot exist outside of desktop mode, it is safe to assume if
        //  freeform tasks are visible we are in desktop mode and as a result any launching
        //  activity will also enter desktop mode. On this same relationship, we can also assume
        //  if there are not visible freeform tasks but a freeform activity is now launching, it
        //  will force the device into desktop mode. Always-on-Top freeform tasks are not considered
        //  because they can be visible without impacting the desktop mode.
        final Task visibleFreeformTask = task.getDisplayContent().getTask(
                t -> t.inFreeformWindowingMode() && t.isVisibleRequested() && !t.isAlwaysOnTop());
        return visibleFreeformTask != null;
    }

    /**
     * Return {@code true} if a given display can host a desktop mode session.
     */
    @VisibleForTesting
    boolean isDesktopModeSupportedOnDisplay(@NonNull DisplayContent display) {
        if (!DesktopModeHelper.shouldEnforceDeviceRestrictions()) return true;
        if (display.getDisplayInfo().type == Display.TYPE_INTERNAL) {
            return DesktopModeHelper.canInternalDisplayHostDesktops(mContext);
        }
        return display.isEligibleForDesktopMode();
    }

    /**
     * Return {@code true} if the device is in projected mode (the default display does not support
     * desktop mode while a connected display supports desktop mode).
     */
    private boolean isInProjectedMode() {
        final DisplayContent defaultDisplay = mAtms.mRootWindowContainer.getDefaultDisplay();
        if (defaultDisplay == null || isDesktopModeSupportedOnDisplay(defaultDisplay)) {
            return false;
        }
        final boolean[] hasDesktopDisplay = new boolean[1];
        mAtms.mRootWindowContainer.forAllDisplays(dc -> {
            if (dc != defaultDisplay) {
                hasDesktopDisplay[0] |= isDesktopModeSupportedOnDisplay(dc);
            }
        });
        return hasDesktopDisplay[0];
    }

    @Nullable
    private TaskDisplayArea getPreferredDisplayAreaInProjectedMode(
            @Nullable ActivityRecord activity,
            @Nullable ActivityOptions options,
            @Nullable ActivityRecord source) {
        // 1. Explicit options has the highest priority.
        TaskDisplayArea projectedDisplayArea =
                LaunchParamsUtil.getPreferredDisplayAreaFromOptions(
                        mAtms, options, log -> {});
        // 2. Caller display (e.g. SystemUI Quick Settings / Notification Shade)
        if (projectedDisplayArea == null) {
            projectedDisplayArea = LaunchParamsUtil.getDisplayFromCaller(mAtms, options);
        }
        // 3. Source activity's display (e.g. App-to-App launch like Chrome tapping YouTube link)
        if (projectedDisplayArea == null && source != null) {
            projectedDisplayArea = source.getDisplayArea();
        }
        if (projectedDisplayArea != null) {
            return LaunchParamsUtil.reRouteForCompatibilityIfNeeded(
                    mAtms, activity, projectedDisplayArea, log -> {});
        }
        return null;
    }

    /**
     * Preserves the requested launch bounds from {@link ActivityOptions} into the task's {@link
     * Task#mLastNonFullscreenBounds} when an activity is forced to launch in fullscreen due to
     * desktop mode exemption (e.g., trampoline activities).
     *
     * <p>This ensures that when a subsequent activity in the same task transitions out of
     * fullscreen and into freeform (or when the task's windowing mode changes to freeform), the
     * originally requested launch bounds are restored rather than falling back to default centered
     * bounds.
     */
    private void preserveOptionLaunchBounds(
            @Nullable ActivityOptions options,
            @NonNull DisplayContent display,
            @NonNull Task task,
            @Nullable ActivityRecord targetActivity) {
        if (!Flags.rememberedBoundsTrampolineCrossPackagesBugfix()) {
            return;
        }
        final Rect validOptionBounds =
                DesktopModeBoundsCalculator.validateOptionBounds(
                        options, display, task, targetActivity);
        if (validOptionBounds != null && !validOptionBounds.isEmpty()) {
            task.mLastNonFullscreenBounds = new Rect(validOptionBounds);
        }
    }

    private boolean isRequestingFreeformWindowMode(
            @Nullable Task task,
            @Nullable ActivityOptions options) {
        return (task != null && task.inFreeformWindowingMode())
                || (options != null && options.getLaunchWindowingMode() == WINDOWING_MODE_FREEFORM);
    }

    /**
     * Returns the override windowing mode according to the desktop-first policy. Returns
     * WINDOWING_MODE_UNDEFINED if the policy is not applied.
     */
    private int getWindowingModeForDesktopFirstPolicy(
            @Nullable ActivityRecord activity,
            @Nullable Task task,
            @Nullable ActivityRecord source,
            @Nullable ActivityOptions options,
            @NonNull TaskDisplayArea taskDisplayArea) {
        if (!taskDisplayArea.inFreeformWindowingMode()) {
            // The display is in touch-first mode.
            return WINDOWING_MODE_UNDEFINED;
        }

        if (!checkSourceWindowModesCompatible(task, options)) {
            // The task is launching in incompatible mode (e.g., PIP).
            appendLog("desktop-first-but-incompatible-mode");
            return WINDOWING_MODE_UNDEFINED;
        }

        final boolean hasLaunchWindowingModeOption = options != null
                && options.getLaunchWindowingMode() != WINDOWING_MODE_UNDEFINED;
        if (hasLaunchWindowingModeOption) {
            // ActivityOptions comes first.
            appendLog("desktop-first-but-has-launch-windowing-mode-options");
            return options.getLaunchWindowingMode();
        }

        if (Flags.enableDesktopFirstPolicyKeyguardLockedBugfix()
                && taskDisplayArea.getDisplayContent().isKeyguardLocked()
                && mAtms.mWindowManager.mPolicy.isKeyguardShowing()) {
            // The keyguard is locked so default to fullscreen.
            appendLog("desktop-first-but-keyguard-locked");
            return WINDOWING_MODE_FULLSCREEN;
        }

        final boolean isFullscreenRelaunch = source != null && source.getTask() != null
                && source.getTask().getWindowingMode() == WINDOWING_MODE_FULLSCREEN
                && source.getTask() == task
                && (!Flags.enableDesktopFirstPolicyRelaunchBugfix() || activity != source);
        if (isFullscreenRelaunch) {
            WindowingExemptionsInfo exemptionsInfo = new WindowingExemptionsInfo.Builder()
                    .setBaseActivity(source.mActivityComponent)
                    .setTopActivity(source.mActivityComponent)
                    .setIsTopActivityNoDisplay(source.isNoDisplay())
                    .setIsActivityStackTransparent(!source.occludesParent())
                    .setNumActivities(task.getNonFinishingActivityCount())
                    .setUserId(source.mUserId)
                    .setTopActivityInfo(source.info)
                    .setTopActivityType(source.getActivityType())
                    .build();
            final boolean isSourceExempt = mDesktopModeCompatPolicy
                    .isTopActivityExemptFromDesktopWindowing(exemptionsInfo);
            if (!isSourceExempt) {
                // Fullscreen relaunch is not a target of desktop-first policy.
                appendLog("desktop-first-but-fullscreen-relaunch");
                return WINDOWING_MODE_FULLSCREEN;
            }

            ActivityRecord rootActivity = task.getRootActivity();
            if (rootActivity != null
                    && mDesktopModeCompatPolicy.isPartOfDefaultHomePackageOrNoHomeAvailable(
                            rootActivity.mActivityComponent.getPackageName(),
                            rootActivity.mUserId,
                            rootActivity.mActivityComponent.getClassName())) {
                appendLog("desktop-first-but-fullscreen-relaunch-from-home");
                return WINDOWING_MODE_FULLSCREEN;
            }

            // Fullscreen relaunch but the source activity was exempted from desktop, so we
            // continue to evaluate the desktop-first policy.
        }

        if (Flags.enableDesktopFirstPolicyFullscreenRefocusBugfix()) {
            final boolean isFullscreenRefocus = task != null
                    && task.getRequestedOverrideWindowingMode() == WINDOWING_MODE_FULLSCREEN
                    && (source == null || source.getTask() != task)
                    // Ensure a task is not fresh but an existing one.
                    && task.getTopMostActivity() != null;
            if (isFullscreenRefocus) {
                appendLog("desktop-first-but-fullscreen-refocus");
                return WINDOWING_MODE_FULLSCREEN;
            }
        }

        final Task sourceTaskForLaunchRoot =
                source != null
                                && source.getTask() != null
                                && source.getTask().getTaskDisplayArea() == taskDisplayArea
                        ? source.getTask()
                        : null;

        final Task launchRootCandidateFreeform = taskDisplayArea.getLaunchRootTask(
                WINDOWING_MODE_FREEFORM, ACTIVITY_TYPE_STANDARD,
                /* options= */ null, sourceTaskForLaunchRoot, /* launchFlags= */ 0
        );

        final Task launchRootCandidateUndefined = taskDisplayArea.getLaunchRootTask(
                WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_STANDARD,
                /* options= */ null, sourceTaskForLaunchRoot, /* launchFlags= */ 0
        );
        if (launchRootCandidateFreeform != launchRootCandidateUndefined
                && launchRootCandidateUndefined != null
                && launchRootCandidateUndefined.mCreatedByOrganizer) {
            // If a different launch root for WINDOWING_MODE_UNDEFINED is available, use it.
            // This usually happens on CTS runs with TestTaskOrganizer.
            Slog.w(TAG, "Multiple launch root detected. Skip entering desktop for " + task
                    + ", launchRootCandidateUndefined=" + launchRootCandidateUndefined
                    + ", launchRootCandidateFreeform=" + launchRootCandidateFreeform);
            appendLog("desktop-first-but-undefined-launch-root-exists");
            return WINDOWING_MODE_UNDEFINED;
        }

        final boolean isAnyDeskActive = launchRootCandidateFreeform != null
                && launchRootCandidateFreeform.mCreatedByOrganizer
                && launchRootCandidateFreeform.getWindowingMode() == WINDOWING_MODE_FREEFORM;
        if (Flags.enableDesktopFirstPolicyNoActiveDeskBugfix()) {
            // The Setup Wizard is registered as the Home process during OOBE. But an app launched
            // from SUW should bypass the desktop-first policy.
            final boolean isDeviceProvisioned =
                    Settings.Global.getInt(mContext.getContentResolver(),
                            Settings.Global.DEVICE_PROVISIONED, 0) != 0;
            final boolean isHomeVisible = taskDisplayArea.getDisplayContent()
                    .getTask(t -> t.isActivityTypeHome() && t.isVisibleRequested()) != null
                    && isDeviceProvisioned;
            final boolean isLaunchSourceDesktopFirstEligible = activity != null
                    && (activity.mLaunchSourceType == ActivityRecord.LAUNCH_SOURCE_TYPE_HOME
                            && isDeviceProvisioned
                    || activity.mLaunchSourceType == ActivityRecord.LAUNCH_SOURCE_TYPE_SYSTEMUI
                    || activity.mLaunchSourceType == ActivityRecord.LAUNCH_SOURCE_TYPE_SYSTEM);
            if (!isAnyDeskActive && !isHomeVisible && !isLaunchSourceDesktopFirstEligible) {
                appendLog("desktop-first-but-fullscreen-cross-app-launch");
                return WINDOWING_MODE_FULLSCREEN;
            }
        } else {
            final boolean isHomeVisible = taskDisplayArea.getDisplayContent()
                    .getTask(t -> t.isActivityTypeHome() && t.isVisibleRequested()) != null;
            if (!isAnyDeskActive && !isHomeVisible) {
                appendLog("desktop-first-but-fullscreen-visible");
                return WINDOWING_MODE_FULLSCREEN;
            }
        }

        appendLog("forced-freeform-in-desktop-first");
        return WINDOWING_MODE_FREEFORM;
    }

    /**
     * Returns true is all possible source window modes are compatible with desktop mode.
     */
    private boolean checkSourceWindowModesCompatible(
            @Nullable Task task,
            @Nullable ActivityOptions options) {
        // 1. Check the task's own windowing mode.
        final boolean isTaskWindowModeCompatible = task == null
                || isCompatibleDesktopWindowingMode(task.getWindowingMode());
        // 2. Check the windowing mode from ActivityOptions, if they exist.
        // If options are null, we consider it compatible.
        final boolean isOptionsWindowModeCompatible = options == null
                || isCompatibleDesktopWindowingMode(options.getLaunchWindowingMode());
        // All checks must pass for the source window modes to be considered compatible.
        return isTaskWindowModeCompatible && isOptionsWindowModeCompatible;
    }

    /**
     * Returns true is the requesting window mode is one that can lead to the activity entering
     * desktop.
     */
    private boolean isCompatibleDesktopWindowingMode(
            @WindowConfiguration.WindowingMode int windowingMode) {
        return switch (windowingMode) {
            case WINDOWING_MODE_UNDEFINED,
                 WINDOWING_MODE_FULLSCREEN,
                 WINDOWING_MODE_FREEFORM -> true;
            default -> false;
        };
    }

    /**
     * Returns true if the given bounds are equal to or smaller than the stables bounds of a given
     * display.
     */
    private boolean areTaskBoundsValidForDisplay(@NonNull Rect taskBounds,
            @NonNull DisplayContent displayContent) {
        final Rect displayStableBounds = new Rect();
        displayContent.getStableRect(displayStableBounds);

        return taskBounds.width() <= displayStableBounds.width()
                && taskBounds.height() <= displayStableBounds.height();
    }

    /**
     * Return the bounds of an existing closing instance the launching task should inherit..
     */
    private Rect getInheritedExistingTaskBounds(
            @Nullable ActivityRecord sourceTaskActivity,
            @Nullable ActivityRecord existingVisibleTaskActivity,
            @Nullable ActivityRecord launchingActivity,
            @NonNull Task launchingTask) {
        if (launchingActivity == null) return null;
        if (sourceTaskActivity != null && sourceTaskActivity.inFreeformWindowingMode()
                && shouldInheritExistingTaskBounds(
                        sourceTaskActivity, launchingActivity, launchingTask)) {
            return sourceTaskActivity.getBounds();
        }
        if (existingVisibleTaskActivity != null && shouldInheritExistingTaskBounds(
                existingVisibleTaskActivity, launchingActivity, launchingTask)) {
            return existingVisibleTaskActivity.getBounds();
        }
        return null;
    }

    /**
     * Whether the launching task should inherit the task bounds of the given activity.
     */
    private boolean shouldInheritExistingTaskBounds(
            @NonNull ActivityRecord activityToCheck,
            @NonNull ActivityRecord launchingActivity,
            @NonNull Task launchingTask) {
        if (!Objects.equals(activityToCheck.getTask().getBasePackageName(),
                launchingTask.getBasePackageName())) {
            // Tasks belong to different packages so do not inherit.
            return false;
        }
        if (activityToCheck.mUserId != launchingTask.mUserId) {
            // Activities belong to different users so do not inherit.
            return false;
        }
        if (activityToCheck.getTask().mTaskId == launchingTask.mTaskId) {
            // Activities belong to the same task, no need to inherit.
            return false;
        }
        if (isLaunchingNewSingleTask(launchingActivity.launchMode)
                && isClosingExitingInstance(launchingTask.getBaseIntent().getFlags())) {
            // Single instance task where the existing activity is closing so safe to inherit as
            // there is no worry of content overlapping and being obscured.
            return true;
        }
        // Safe to inherit activity bounds if activity is no longer visible as there is no worry of
        // content overlapping and being obscured.
        return !activityToCheck.isVisible();
    }

    /**
     * Returns true if the bounds should be persisted from the source activity for
     * tab tearing trampoline launches.
     */
    private boolean persisitSourceBoundsForTabTearingTrampoline(
            @NonNull ActivityRecord source,
            @Nullable ActivityRecord activity) {
        return activity != null
                && source.isNoDisplay()
                && source.packageName.equals(activity.packageName)
                && isChromiumDragAndDropAction(activity);
    }

    /**
     * Returns true if the given activity action is a chromium drag and drop.
     */
    private boolean isChromiumDragAndDropAction(@NonNull ActivityRecord activity) {
        return ACTION_DRAG_DROP_VIEW.equals(activity.intent.getAction());
    }

    /**
     * Returns true if the launch mode will result in a single new task being created for the
     * activity.
     */
    private boolean isLaunchingNewSingleTask(int launchMode) {
        return launchMode == LAUNCH_SINGLE_TASK
                || launchMode == LAUNCH_SINGLE_INSTANCE
                || launchMode == LAUNCH_SINGLE_INSTANCE_PER_TASK;
    }

    /**
     * Returns true if the intent will result in an existing task instance being closed if a new
     * one appears.
     */
    private boolean isClosingExitingInstance(int intentFlags) {
        return (intentFlags & FLAG_ACTIVITY_CLEAR_TASK) != 0
                || (intentFlags & FLAG_ACTIVITY_MULTIPLE_TASK) == 0;
    }
}
