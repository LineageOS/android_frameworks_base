/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.content.res.Configuration.UI_MODE_TYPE_DESK;
import static android.content.res.Configuration.UI_MODE_TYPE_MASK;
import static android.content.res.Configuration.UI_MODE_TYPE_VR_HEADSET;

import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.DesktopModeHelper.canEnterDesktopMode;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppCompatTaskInfo;
import android.app.TaskInfo;
import android.app.WindowConfiguration.WindowingMode;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.InsetsSource;
import android.view.InsetsState;
import android.view.WindowInsets;
import android.window.AppCompatTransitionInfo;

import com.android.internal.R;
import com.android.window.flags.Flags;

import java.util.function.BooleanSupplier;

/**
 * Utilities for App Compat policies and overrides.
 */
final class AppCompatUtils {

    /**
     * Lazy version of a {@link BooleanSupplier} which access an existing BooleanSupplier and
     * caches the value.
     *
     * @param supplier The BooleanSupplier to decorate.
     * @return A lazy implementation of a BooleanSupplier
     */
    @NonNull
    static BooleanSupplier asLazy(@NonNull BooleanSupplier supplier) {
        return new BooleanSupplier() {
            private boolean mRead;
            private boolean mValue;

            @Override
            public boolean getAsBoolean() {
                if (!mRead) {
                    mRead = true;
                    mValue = supplier.getAsBoolean();
                }
                return mValue;
            }
        };
    }

    /**
     * Returns the aspect ratio of the given {@code rect}.
     */
    static float computeAspectRatio(@NonNull Rect rect) {
        final int width = rect.width();
        final int height = rect.height();
        if (width == 0 || height == 0) {
            return 0;
        }
        return Math.max(width, height) / (float) Math.min(width, height);
    }

    /**
     * @param config The current {@link Configuration}
     * @return {@code true} if using a VR headset.
     */
    static boolean isInVrUiMode(Configuration config) {
        return (config.uiMode & UI_MODE_TYPE_MASK) == UI_MODE_TYPE_VR_HEADSET;
    }

    /**
     * @param config The current {@link Configuration}
     * @return {@code true} if in desk UI mode.
     */
    static boolean isInDeskUiMode(Configuration config) {
        return (config.uiMode & UI_MODE_TYPE_MASK) == UI_MODE_TYPE_DESK;
    }

    /**
     * @param activityRecord The {@link ActivityRecord} for the app package.
     * @param overrideChangeId The per-app override identifier.
     * @return {@code true} if the per-app override is enabled for the given activity and the
     * display does not ignore fixed orientation, aspect ratio and resizability of activity.
     */
    static boolean isChangeEnabled(@NonNull ActivityRecord activityRecord, long overrideChangeId) {
        return activityRecord.info.isChangeEnabled(overrideChangeId)
                && !isDisplayIgnoreActivitySizeRestrictions(activityRecord);
    }

    /**
     * Whether the display ignores fixed orientation, aspect ratio and resizability of activities.
     */
    static boolean isDisplayIgnoreActivitySizeRestrictions(
            @NonNull ActivityRecord activityRecord) {
        final DisplayContent dc = activityRecord.mDisplayContent;
        return dc != null && dc.isDisplayIgnoreActivitySizeRestrictions();
    }

    /**
     * Attempts to return the app bounds (bounds without insets) of the top most opaque activity. If
     * these are not available, it defaults to the bounds of the activity which include insets. In
     * the event the activity is in Size Compat Mode, the Size Compat bounds are returned instead.
     */
    @NonNull
    static Rect getAppBounds(@NonNull ActivityRecord activityRecord) {
        // TODO(b/268458693): Refactor configuration inheritance in case of translucent activities
        final Rect appBounds = activityRecord.getConfiguration().windowConfiguration.getAppBounds();
        if (appBounds == null) {
            return activityRecord.getBounds();
        }
        return activityRecord.mAppCompatController.getTransparentPolicy()
                .findOpaqueNotFinishingActivityBelow()
                .map(AppCompatUtils::getAppBounds)
                .orElseGet(() -> {
                    if (activityRecord.hasSizeCompatBounds()) {
                        return activityRecord.getScreenResolvedBounds();
                    }
                    return appBounds;
                });
    }

    static void fillAppCompatTaskInfo(@NonNull Task task, @NonNull TaskInfo info,
            @Nullable ActivityRecord top) {
        final AppCompatTaskInfo appCompatTaskInfo = info.appCompatTaskInfo;
        clearAppCompatTaskInfo(appCompatTaskInfo);
        appCompatTaskInfo.setIsLeafTask(task.isLeafTask());
        if (top == null) {
            return;
        }
        final AppCompatReachabilityOverrides reachabilityOverrides = top.mAppCompatController
                .getReachabilityOverrides();
        final boolean isTopActivityResumed = top.getOrganizedTask() == task && top.isState(RESUMED);
        final boolean isTopActivityVisible = top.getOrganizedTask() == task && top.isVisible();
        // Whether the direct top activity is in size compat mode.
        appCompatTaskInfo.setTopActivityInSizeCompat(
                isTopActivityVisible && top.inSizeCompatMode());
        if (appCompatTaskInfo.isTopActivityInSizeCompat()) {
            // We hide the restart button in case of transparent activities with an opaque
            // activity below.
            appCompatTaskInfo.setTopActivityInSizeCompat(
                    !top.mAppCompatController.getTransparentPolicy().isRunning());
        }
        // Whether the direct top activity is eligible for letterbox education.
        appCompatTaskInfo.setEligibleForLetterboxEducation(isTopActivityResumed
                && top.mAppCompatController.getLetterboxPolicy()
                    .isEligibleForLetterboxEducation());
        appCompatTaskInfo.setLetterboxEducationEnabled(
                top.mAppCompatController.getLetterboxOverrides()
                        .isLetterboxEducationEnabled());

        appCompatTaskInfo.setRestartMenuEnabledForDisplayMove(top.mAppCompatController
                .getDisplayCompatPolicy().isRestartMenuEnabledForDisplayMove());

        appCompatTaskInfo.setIsUniversalResizeable(top.isUniversalResizeable());

        // Whether the activity is using safe region letterboxing bounds. This happens when the
        // activity is in compat mode and is being sandboxed within the safe region bounds or if
        // the safe region bounds are applied directly on the activity.
        appCompatTaskInfo.setTopActivitySafeRegionLetterboxed(top.areSafeRegionBoundsApplied()
                || top.mAppCompatController.getSafeRegionPolicy()
                    .isLetterboxedForSafeRegionOnlyAllowed());

        final AppCompatAspectRatioOverrides aspectRatioOverrides =
                top.mAppCompatController.getAspectRatioOverrides();
        appCompatTaskInfo.setUserFullscreenOverrideEnabled(
                aspectRatioOverrides.shouldApplyUserFullscreenOverride());
        appCompatTaskInfo.setSystemFullscreenOverrideEnabled(
                aspectRatioOverrides.isSystemOverrideToFullscreenEnabled());

        appCompatTaskInfo.setIsFromLetterboxDoubleTap(reachabilityOverrides.isFromDoubleTap());

        appCompatTaskInfo.topActivityAppBounds.set(getAppBounds(top));
        final float aspectRatio = task.getCompatAspectRatio();
        appCompatTaskInfo.topNonResizableActivityAspectRatio = aspectRatio >= 0
                ? aspectRatio : TaskInfo.PROPERTY_VALUE_UNSET;
        appCompatTaskInfo.idealTaskOrientation = computeIdealTaskOrientation(task);
        final AppCompatLetterboxPolicy letterboxPolicy =
                top.mAppCompatController.getLetterboxPolicy();
        final boolean isLetterboxRunning = letterboxPolicy.isRunning();
        appCompatTaskInfo.setTopActivityLetterboxed(top.areBoundsLetterboxed());
        appCompatTaskInfo.setHasMainWindowRoundedCorners(
                letterboxPolicy.hasMainWindowRoundedCorners());
        appCompatTaskInfo.setTopActivityLetterboxRunning(isLetterboxRunning);
        if (isLetterboxRunning) {
            // TODO(b/379824541) Remove duplicate information.
            appCompatTaskInfo.topActivityLetterboxBounds = new Rect();
            letterboxPolicy.getLetterboxInnerBounds(appCompatTaskInfo.topActivityLetterboxBounds);
            appCompatTaskInfo.topActivityLetterboxWidth =
                    appCompatTaskInfo.topActivityLetterboxBounds.width();
            appCompatTaskInfo.topActivityLetterboxHeight =
                    appCompatTaskInfo.topActivityLetterboxBounds.height();
            // We need to consider if letterboxed or pillarboxed.
            // TODO(b/336807329) Encapsulate reachability logic
            appCompatTaskInfo.setLetterboxDoubleTapEnabled(reachabilityOverrides
                    .isLetterboxDoubleTapEducationEnabled());
            if (appCompatTaskInfo.isLetterboxDoubleTapEnabled()) {
                if (appCompatTaskInfo.isTopActivityPillarboxShaped()) {
                    if (reachabilityOverrides.allowHorizontalReachabilityForThinLetterbox()) {
                        // Pillarboxed.
                        appCompatTaskInfo.topActivityLetterboxHorizontalPosition =
                                reachabilityOverrides
                                        .getLetterboxPositionForHorizontalReachability();
                    } else {
                        appCompatTaskInfo.setLetterboxDoubleTapEnabled(false);
                    }
                } else {
                    if (reachabilityOverrides.allowVerticalReachabilityForThinLetterbox()) {
                        // Letterboxed.
                        appCompatTaskInfo.topActivityLetterboxVerticalPosition =
                                reachabilityOverrides.getLetterboxPositionForVerticalReachability();
                    } else {
                        appCompatTaskInfo.setLetterboxDoubleTapEnabled(false);
                    }
                }
            }
        }

        final boolean eligibleForAspectRatioButton =
                !info.isTopActivityTransparent && !appCompatTaskInfo.isTopActivityInSizeCompat()
                        && aspectRatioOverrides.shouldEnableUserAspectRatioSettings();
        appCompatTaskInfo.setEligibleForUserAspectRatioButton(eligibleForAspectRatioButton);
        appCompatTaskInfo.setHasMinAspectRatioOverride(top.mAppCompatController
                .getDesktopAspectRatioPolicy().hasMinAspectRatioOverride(task));
        appCompatTaskInfo.setOptOutEdgeToEdge(top.mOptOutEdgeToEdge);
        appCompatTaskInfo.setIsExcludeCaptionInsets(task.getIsCaptionInsetsExcluded());
    }

    /**
     * Returns a string representing the reason for letterboxing. This method assumes the activity
     * is letterboxed.
     * @param activityRecord The {@link ActivityRecord} for the letterboxed activity.
     * @param mainWin   The {@link WindowState} used to letterboxing.
     */
    @NonNull
    static String getLetterboxReasonString(@NonNull ActivityRecord activityRecord,
            @NonNull WindowState mainWin) {
        if (activityRecord.inSizeCompatMode()) {
            return "SIZE_COMPAT_MODE";
        }
        final AppCompatAspectRatioPolicy aspectRatioPolicy = activityRecord.mAppCompatController
                .getAspectRatioPolicy();
        if (aspectRatioPolicy.isLetterboxedForFixedOrientationAndAspectRatio()) {
            return "FIXED_ORIENTATION";
        }
        if (mainWin.isLetterboxedForDisplayCutout()) {
            return "DISPLAY_CUTOUT";
        }
        if (aspectRatioPolicy.isLetterboxedForAspectRatioOnly()) {
            return "ASPECT_RATIO";
        }
        if (activityRecord.mAppCompatController.getSafeRegionPolicy()
                .isLetterboxedForSafeRegionOnlyAllowed()) {
            return "SAFE_REGION";
        }
        return "UNKNOWN_REASON";
    }

    /**
     * Returns the taskbar in case it is visible and expanded in height, otherwise returns null.
     */
    @Nullable
    static InsetsSource getExpandedTaskbarOrNull(@NonNull final WindowState mainWindow) {
        final InsetsState state = mainWindow.getInsetsState();
        for (int i = state.sourceSize() - 1; i >= 0; i--) {
            final InsetsSource source = state.sourceAt(i);
            if (source.getType() == WindowInsets.Type.navigationBars()
                    && source.hasFlags(InsetsSource.FLAG_INSETS_ROUNDED_CORNER)
                    && source.isVisible()) {
                return source;
            }
        }
        return null;
    }

    static void adjustBoundsForTaskbar(@NonNull final WindowState mainWindow,
            @NonNull final Rect bounds) {
        // Rounded corners should be displayed above the taskbar. When taskbar is hidden,
        // an insets frame is equal to a navigation bar which shouldn't affect position of
        // rounded corners since apps are expected to handle navigation bar inset.
        // This condition checks whether the taskbar is visible.
        // Do not crop the taskbar inset if the window is in immersive mode - the user can
        // swipe to show/hide the taskbar as an overlay.
        // Adjust the bounds only in case there is an expanded taskbar,
        // otherwise the rounded corners will be shown behind the navbar.
        final InsetsSource expandedTaskbarOrNull = getExpandedTaskbarOrNull(mainWindow);
        if (expandedTaskbarOrNull != null) {
            // Rounded corners should be displayed above the expanded taskbar.
            bounds.bottom = Math.min(bounds.bottom, expandedTaskbarOrNull.getFrame().top);
        }
    }

    static void offsetBounds(@NonNull Configuration inOutConfig, int offsetX, int offsetY) {
        inOutConfig.windowConfiguration.getBounds().offset(offsetX, offsetY);
        inOutConfig.windowConfiguration.getAppBounds().offset(offsetX, offsetY);
    }

    static void adjustCropBoundsForSurfaceInsets(@NonNull Rect cropBounds,
            @NonNull WindowState mainWindow) {
        // Surface insets are usually set for dialog style window for shadow effect to expand
        // the surface. If dialog inherits letterboxed bounds, this could lead to cropped dialog
        // as surface is offset due to insets. Account for insets in the window crop.
        cropBounds.right +=
                mainWindow.mAttrs.surfaceInsets.left + mainWindow.mAttrs.surfaceInsets.right;
        cropBounds.bottom +=
                mainWindow.mAttrs.surfaceInsets.top + mainWindow.mAttrs.surfaceInsets.bottom;
    }

    /**
     * Return {@code true} if window is currently in desktop mode.
     */
    static boolean isInDesktopMode(@NonNull Context context,
            @WindowingMode int parentWindowingMode) {
        return parentWindowingMode == WINDOWING_MODE_FREEFORM && canEnterDesktopMode(context);
    }

    /**
     * Return {@code true} if the given display area is desktop-first.
     */
    static boolean isDesktopFirst(@Nullable TaskDisplayArea taskDisplayArea) {
        return taskDisplayArea != null
                && taskDisplayArea.getWindowingMode() == WINDOWING_MODE_FREEFORM;
    }

    /**
     * Creates a {@link AppCompatTransitionInfo} which encapsulate the letterbox
     * information if needed.
     *
     * @param activityRecord The {@link ActivityRecord} for the current activity.
     * @return The {@link AppCompatTransitionInfo} encapsulating AppCompat related
     * information if the activity is letterboxed or {@code null} otherwise.
     */
    @Nullable
    static AppCompatTransitionInfo createAppCompatTransitionInfo(
            @NonNull ActivityRecord activityRecord) {
        final AppCompatLetterboxPolicy letterboxPolicy =
                activityRecord.mAppCompatController.getLetterboxPolicy();
        if (letterboxPolicy.isRunning()) {
            final Rect letterboxBounds = new Rect();
            letterboxPolicy.getLetterboxInnerBounds(letterboxBounds);
            return new AppCompatTransitionInfo(letterboxBounds,
                    letterboxPolicy.hasMainWindowRoundedCorners());
        }
        return null;
    }

    private static void clearAppCompatTaskInfo(@NonNull AppCompatTaskInfo info) {
        info.topActivityLetterboxVerticalPosition = TaskInfo.PROPERTY_VALUE_UNSET;
        info.topActivityLetterboxHorizontalPosition = TaskInfo.PROPERTY_VALUE_UNSET;
        info.topActivityLetterboxWidth = TaskInfo.PROPERTY_VALUE_UNSET;
        info.topActivityLetterboxHeight = TaskInfo.PROPERTY_VALUE_UNSET;
        info.topActivityAppBounds.setEmpty();
        info.topActivityLetterboxBounds = null;
        info.topNonResizableActivityAspectRatio = TaskInfo.PROPERTY_VALUE_UNSET;
        info.idealTaskOrientation =
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        info.clearTopActivityFlags();
    }

    /**
     * Calculates the aspect ratio of the available display area when an app enters split-screen on
     * a given device, taking into account any dividers and insets.
     */
    static float computeSplitScreenAspectRatio(@NonNull DisplayArea displayArea,
            @NonNull Context context) {
        final int dividerWindowWidth =
                context.getResources().getDimensionPixelSize(
                        R.dimen.docked_stack_divider_thickness);
        final int dividerInsets =
                context.getResources().getDimensionPixelSize(
                        R.dimen.docked_stack_divider_insets);
        final int dividerSize = dividerWindowWidth - dividerInsets * 2;
        final Rect bounds = new Rect(displayArea.getWindowConfiguration().getAppBounds());
        if (Flags.fixSplitScreenAspectRatioDivider()) {
            // Calculate exact primary pane dimensions directly rather than using independent
            // left/right insets. This avoids geometric off-by-one rounding errors when the
            // scaled divider thickness evaluates to an odd pixel integer.
            if (bounds.width() >= bounds.height()) {
                final int splitWidth = (bounds.width() - dividerSize) / 2;
                bounds.right = bounds.left + splitWidth;
            } else {
                final int splitHeight = (bounds.height() - dividerSize) / 2;
                bounds.bottom = bounds.top + splitHeight;
            }
        } else {
            if (bounds.width() >= bounds.height()) {
                bounds.inset(/* dx */ dividerSize / 2, /* dy */ 0);
                bounds.right = bounds.centerX();
            } else {
                bounds.inset(/* dx */ 0, /* dy */ dividerSize / 2);
                bounds.bottom = bounds.centerY();
            }
        }
        return computeAspectRatio(bounds);
    }

    /**
     * Computes the ideal orientation for the task by finding the top-most activity with a valid
     * requested orientation, bypassing visibility checks.
     */
    @ActivityInfo.ScreenOrientation
    private static int computeIdealTaskOrientation(@NonNull Task task) {
        final ActivityRecord activityWithOrientation = task.getActivity(ar -> {
            if (ar.finishing || ar.shouldIgnoreOrientationRequests()) {
                return false;
            }
            final int overrideOrientation = ar.getOverrideOrientation();
            return overrideOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSET
                    && overrideOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    && overrideOrientation != ActivityInfo.SCREEN_ORIENTATION_BEHIND;
        });

        if (activityWithOrientation != null) {
            return activityWithOrientation.getOverrideOrientation();
        }
        return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    }
}
