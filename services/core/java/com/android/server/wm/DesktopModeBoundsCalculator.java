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

import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED;
import static android.content.pm.ActivityInfo.isFixedOrientation;
import static android.content.pm.ActivityInfo.isFixedOrientationLandscape;
import static android.content.pm.ActivityInfo.isFixedOrientationPortrait;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;

import static com.android.internal.policy.DesktopModeCompatUtils.shouldExcludeCaptionFromAppBounds;
import static com.android.internal.policy.DesktopModeLaunchBoundsUtils.DESKTOP_MODE_INITIAL_BOUNDS_SCALE;
import static com.android.internal.policy.DesktopModeLaunchBoundsUtils.DESKTOP_MODE_LANDSCAPE_APP_PADDING;
import static com.android.internal.policy.DesktopModeLaunchBoundsUtils.centerInScreen;
import static com.android.internal.policy.SystemBarUtils.getDesktopViewAppHeaderHeightPx;
import static com.android.server.wm.LaunchParamsUtil.applyLayoutGravity;
import static com.android.server.wm.LaunchParamsUtil.calculateLayoutBounds;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.app.WindowConfiguration;
import android.content.Context;
import android.content.pm.ActivityInfo.WindowLayout;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.util.Size;
import android.view.Gravity;

import com.android.internal.policy.DesktopModeCompatUtils;
import com.android.internal.policy.DesktopModeLaunchBoundsUtils;
import com.android.window.flags.Flags;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Calculates the value of the {@link LaunchParamsController.LaunchParams} bounds for the
 * {@link DesktopModeLaunchParamsModifier}.
 */
public final class DesktopModeBoundsCalculator {

    /**
     * Updates launch bounds for an activity with respect to its activity options, window layout,
     * android manifest and task configuration.
     */
    static void updateInitialBounds(@NonNull Task task, @Nullable WindowLayout layout,
            @Nullable ActivityRecord activity, @Nullable ActivityOptions options,
            @NonNull DisplayContent displayContent,
            @NonNull LaunchParamsController.LaunchParams outParams,
            @NonNull Consumer<String> logger) {
        // Use stable frame instead of raw frame to avoid launching freeform windows on top of
        // stable insets, which usually are system widgets such as sysbar & navbar.
        final Rect stableBounds = new Rect();
        displayContent.getStableRect(stableBounds);

        final boolean isUniversalResizeable = Flags.usePreferredDisplayForAppCompatOnLaunchBugfix()
                && activity != null && activity.isUniversalResizeable();
        final boolean hasFullscreenOverride = activity != null
                && activity.mAppCompatController.getAspectRatioOverrides().hasFullscreenOverride();
        // If the options bounds size is flexible and no fullscreen override has been applied,
        // update size with calculated desired size.
        final boolean updateOptionBoundsSize = options != null
                && options.getFlexibleLaunchSize() && !hasFullscreenOverride
                && !isUniversalResizeable;
        // If cascading is also enabled, the position of the options bounds must be respected
        // during the size update.
        final boolean shouldRespectOptionPosition = updateOptionBoundsSize;
        // Calculate caption height for target display if needed.
        final Context displayContext = displayContent.getDisplayPolicy().getContext();
        final int captionHeight = activity != null && shouldExcludeCaptionFromAppBounds(
                activity.info, task.isResizeable(), activity.mOptOutEdgeToEdge,
                activity.mAppCompatController.getSandboxOverrides()
                        .isOverrideExcludeCaptionInsetsAllowed())
                        ? getDesktopViewAppHeaderHeightPx(displayContext) : 0;
        // Calculate activity's expected orientation and aspect ratio.
        final int stableBoundsOrientation = DesktopModeCompatUtils
                .computeConfigOrientation(stableBounds);
        boolean isResizeable = task.isResizeable();
        float appAspectRatio = 0f;
        int activityOrientation = Configuration.ORIENTATION_UNDEFINED;
        boolean hasOrientationMismatch = false;
        if (activity != null) {
            final DesktopAppCompatAspectRatioPolicy policy =
                    activity.mAppCompatController.getDesktopAspectRatioPolicy();
            isResizeable = canChangeAspectRatio(policy, task);
            activityOrientation = getActivityConfigurationOrientation(
                    activity, task, stableBoundsOrientation);
            hasOrientationMismatch = stableBoundsOrientation != activityOrientation;
            appAspectRatio = policy.calculateAspectRatio(task, hasOrientationMismatch);
        }

        final Rect validOptionBounds = validateOptionBounds(options, stableBounds,
                isResizeable, appAspectRatio, activityOrientation);
        if (validOptionBounds != null && !updateOptionBoundsSize) {
            outParams.mBoundsSetFromOptions = true;
            outParams.mBounds.set(validOptionBounds);
            logger.accept("inherit-from-options=" + outParams.mBounds);
            return;
        }

        if (layout != null) {
            final int verticalGravity = layout.gravity & Gravity.VERTICAL_GRAVITY_MASK;
            final int horizontalGravity = layout.gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
            if (layout.hasSpecifiedSize()) {
                calculateLayoutBounds(stableBounds, layout, outParams.mBounds,
                        calculateIdealSize(stableBounds, DESKTOP_MODE_INITIAL_BOUNDS_SCALE),
                        displayContent.getDisplayMetrics());
                applyLayoutGravity(verticalGravity, horizontalGravity, outParams.mBounds,
                        stableBounds);
                logger.accept("layout specifies sizes, inheriting size and applying gravity");
                return;
            } else if (verticalGravity > 0 || horizontalGravity > 0) {
                outParams.mBounds.set(calculateInitialBounds(task, activity, stableBounds, options,
                        displayContent, shouldRespectOptionPosition, captionHeight, isResizeable,
                        appAspectRatio, activityOrientation, hasOrientationMismatch, logger));
                applyLayoutGravity(verticalGravity, horizontalGravity, outParams.mBounds,
                        stableBounds);
                logger.accept("layout specifies gravity, applying desired bounds and gravity");
                logger.accept("respecting option bounds cascaded position="
                        + shouldRespectOptionPosition);
                return;
            }
        }

        outParams.mBounds.set(calculateInitialBounds(task, activity, stableBounds, options,
                displayContent, shouldRespectOptionPosition, captionHeight, isResizeable,
                appAspectRatio, activityOrientation, hasOrientationMismatch, logger));
        logger.accept("layout not specified, applying desired bounds");
        logger.accept("respecting option bounds cascaded position="
                + shouldRespectOptionPosition);
    }

    /**
     * Calculates the initial bounds required for an application to fill a scale of the display
     * bounds without any letterboxing. This is done by taking into account the applications
     * fullscreen size, aspect ratio, orientation and resizability to calculate an area that is
     * compatible with the applications previous configuration. These bounds are then cascaded to
     * either the center or to a cascading position supplied by Shell via the option bounds.
     */
    @NonNull
    private static Rect calculateInitialBounds(@NonNull Task task,
            @Nullable ActivityRecord activity, @NonNull Rect stableBounds,
            @Nullable ActivityOptions options, @NonNull DisplayContent displayContent,
            boolean shouldRespectOptionPosition, int captionHeight, boolean isResizeable,
            float appAspectRatio, int activityOrientation, boolean hasOrientationMismatch,
            @NonNull Consumer<String> logger) {
        // Display bounds not taking into account insets.
        final Rect screenBounds = displayContent.getBounds();
        final Size idealSize = calculateIdealSize(screenBounds, DESKTOP_MODE_INITIAL_BOUNDS_SCALE);
        if (activity == null) {
            return DesktopModeLaunchBoundsUtils.centerInScreen(idealSize, screenBounds);
        }
        final boolean isUniversalResizeable = Flags.usePreferredDisplayForAppCompatOnLaunchBugfix()
                && activity.isUniversalResizeable();
        if (activity.mAppCompatController.getAspectRatioOverrides()
                .hasFullscreenOverride() || isUniversalResizeable) {
            // If the activity has a fullscreen override applied, it should be treated as
            // resizeable and match the device orientation. Thus the ideal size can be
            // applied.
            if (Flags.usePreferredDisplayForAppCompatOnLaunchBugfix()) {
                return applyCascadingIfNeeded(idealSize, stableBounds, options, task,
                        shouldRespectOptionPosition, isResizeable, appAspectRatio,
                        activityOrientation, logger);
            } else {
                return DesktopModeLaunchBoundsUtils.centerInScreen(idealSize, screenBounds);
            }
        }
        final int stableBoundsOrientation =
                DesktopModeCompatUtils.computeConfigOrientation(stableBounds);
        final float tdaWidth = stableBounds.width();
        final float tdaHeight = stableBounds.height();
        final Size initialSize = switch (stableBoundsOrientation) {
            case ORIENTATION_LANDSCAPE -> {
                // Device in landscape orientation.
                if (appAspectRatio == 0) {
                    appAspectRatio = 1;
                }
                if (isResizeable) {
                    if (hasOrientationMismatch) {
                        // For portrait resizeable activities, respect apps fullscreen width but
                        // apply ideal size height.
                        yield new Size((int) ((tdaHeight / appAspectRatio) + 0.5f),
                                idealSize.getHeight());
                    }
                    // For landscape resizeable activities, simply apply ideal size.
                    yield idealSize;
                }
                // If activity is unresizeable, regardless of orientation, calculate maximum size
                // (within the ideal size) maintaining original aspect ratio.
                yield maximizeSizeGivenAspectRatio(activityOrientation, idealSize, appAspectRatio,
                        captionHeight);
            }
            case ORIENTATION_PORTRAIT -> {
                // Device in portrait orientation.
                final int customPortraitWidthForLandscapeApp = screenBounds.width()
                        - (DESKTOP_MODE_LANDSCAPE_APP_PADDING * 2);
                if (isResizeable) {
                    if (hasOrientationMismatch) {
                        if (appAspectRatio == 0) {
                            appAspectRatio = tdaWidth / (tdaWidth - 1);
                        }
                        // For landscape resizeable activities, respect apps fullscreen height and
                        // apply custom app width.
                        yield new Size(customPortraitWidthForLandscapeApp,
                                (int) ((tdaWidth / appAspectRatio) + 0.5f));
                    }
                    // For portrait resizeable activities, simply apply ideal size.
                    yield idealSize;
                }
                if (appAspectRatio == 0) {
                    appAspectRatio = 1;
                }
                if (hasOrientationMismatch) {
                    // For landscape unresizeable activities, apply custom app width to ideal size
                    // and calculate maximum size with this area while maintaining original aspect
                    // ratio.
                    yield maximizeSizeGivenAspectRatio(activityOrientation,
                            new Size(customPortraitWidthForLandscapeApp, idealSize.getHeight()),
                            appAspectRatio, captionHeight);
                }
                // For portrait unresizeable activities, calculate maximum size (within the ideal
                // size) maintaining original aspect ratio.
                yield maximizeSizeGivenAspectRatio(activityOrientation, idealSize, appAspectRatio,
                        captionHeight);
            }
            default -> idealSize;
        };

        return applyCascadingIfNeeded(initialSize, stableBounds, options, task,
                shouldRespectOptionPosition, isResizeable, appAspectRatio, activityOrientation,
                logger);
    }

    /**
     * Whether the activity's aspect ratio can be changed or if it should be maintained as if it was
     * unresizeable.
     */
    private static boolean canChangeAspectRatio(
            @NonNull DesktopAppCompatAspectRatioPolicy desktopAppCompatAspectRatioPolicy,
            @NonNull Task task) {
        return task.isResizeable()
                && !desktopAppCompatAspectRatioPolicy.hasMinAspectRatioOverride(task);
    }

    private static @Configuration.Orientation int getActivityConfigurationOrientation(
            @NonNull ActivityRecord activity, @NonNull Task task,
            @Configuration.Orientation int stableBoundsOrientation) {
        if (task.inRecents && task.topRunningActivity() != null) {
            // If task in resents with running activity, inherit existing activity orientation.
            final WindowConfiguration windowConfiguration =
                    task.topRunningActivity().getWindowConfiguration();
            final Rect existingBounds = windowConfiguration.getAppBounds() != null
                    ? windowConfiguration.getAppBounds() : windowConfiguration.getBounds();
            return DesktopModeCompatUtils.computeConfigOrientation(existingBounds);
        }
        final int activityOrientation = activity.getOverrideOrientation();
        final DesktopAppCompatAspectRatioPolicy desktopAppCompatAspectRatioPolicy =
                activity.mAppCompatController.getDesktopAspectRatioPolicy();
        if ((desktopAppCompatAspectRatioPolicy.shouldApplyUserMinAspectRatioOverride(task)
                && (!isFixedOrientation(activityOrientation)
                    || activityOrientation == SCREEN_ORIENTATION_LOCKED))
                || isFixedOrientationPortrait(activityOrientation)) {
            // If a user aspect ratio override should be applied, treat the activity as portrait if
            // it has not specified a fix orientation.
            return ORIENTATION_PORTRAIT;
        }
        // If activity orientation is undefined inherit task orientation.
        return isFixedOrientationLandscape(activityOrientation)
                ?  ORIENTATION_LANDSCAPE : stableBoundsOrientation;
    }

    /**
     * Calculates the largest size that can fit in a given area while maintaining a specific aspect
     * ratio.
     */
    // TODO(b/400617906): Merge duplicate initial bounds calculations to shared class.
    @NonNull
    private static Size maximizeSizeGivenAspectRatio(
            @Configuration.Orientation int orientation,
            @NonNull Size targetArea,
            float aspectRatio,
            int captionHeight
    ) {
        final int targetHeight = targetArea.getHeight() - captionHeight;
        final int targetWidth = targetArea.getWidth();
        final int finalHeight;
        final int finalWidth;
        if (orientation == ORIENTATION_PORTRAIT) {
            // Portrait activity.
            // Calculate required width given ideal height and aspect ratio.
            int tempWidth = (int) ((targetHeight / aspectRatio) + 0.5f);
            if (tempWidth <= targetWidth) {
                // If the calculated width does not exceed the ideal width, overall size is within
                // ideal size and can be applied.
                finalHeight = targetHeight;
                finalWidth = tempWidth;
            } else {
                // Applying target height cause overall size to exceed ideal size when maintain
                // aspect ratio. Instead apply ideal width and calculate required height to respect
                // aspect ratio.
                finalWidth = targetWidth;
                finalHeight = (int) (finalWidth * aspectRatio);
            }
        } else {
            // Landscape activity.
            // Calculate required width given ideal height and aspect ratio.
            int tempWidth = (int) (targetHeight * aspectRatio);
            if (tempWidth <= targetWidth) {
                // If the calculated width does not exceed the ideal width, overall size is within
                // ideal size and can be applied.
                finalHeight = targetHeight;
                finalWidth = tempWidth;
            } else {
                // Applying target height cause overall size to exceed ideal size when maintain
                // aspect ratio. Instead apply ideal width and calculate required height to respect
                // aspect ratio.
                finalWidth = targetWidth;
                finalHeight = (int) ((finalWidth / aspectRatio) + 0.5f);
            }
        }
        return new Size(finalWidth, finalHeight + captionHeight);
    }

    /**
     * Calculates the desired initial bounds for applications in desktop windowing. This is done as
     * a scale of the screen bounds.
     */
    @NonNull
    private static Size calculateIdealSize(@NonNull Rect screenBounds, float scale) {
        final int width = (int) (screenBounds.width() * scale);
        final int height = (int) (screenBounds.height() * scale);
        return new Size(width, height);
    }

    /**
     * Checks if the available option launch bounds are compatible with the display and target
     * activity constraints like orientation and aspect ratio. Returns the option bounds if they are
     * valid, otherwise returns null.
     */
    @Nullable
    static Rect validateOptionBounds(@Nullable ActivityOptions options,
            @NonNull DisplayContent displayContent, @NonNull Task task,
            @Nullable ActivityRecord activity) {
        final Rect stableBounds = new Rect();
        displayContent.getStableRect(stableBounds);
        boolean isResizeable = task.isResizeable();
        float appAspectRatio = 0f;
        if (activity != null) {
            final DesktopAppCompatAspectRatioPolicy policy =
                    activity.mAppCompatController.getDesktopAspectRatioPolicy();
            isResizeable = canChangeAspectRatio(policy, task);
            final int stableBoundsOrientation = DesktopModeCompatUtils
                    .computeConfigOrientation(stableBounds);
            final int activityOrientation = getActivityConfigurationOrientation(
                    activity, task, stableBoundsOrientation);
            appAspectRatio = policy.calculateAspectRatio(task,
                    stableBoundsOrientation != activityOrientation);
            return validateOptionBounds(options, stableBounds, isResizeable, appAspectRatio,
                    activityOrientation);
        }
        return validateOptionBounds(options, stableBounds, isResizeable, appAspectRatio,
                Configuration.ORIENTATION_UNDEFINED);
    }

    @Nullable
    static Rect validateOptionBounds(@Nullable ActivityOptions options,
            @NonNull Rect stableBounds, boolean isResizeable, float appAspectRatio,
            int activityOrientation) {
        if (options == null || options.getLaunchBounds() == null) {
            return null;
        }
        final Rect launchBounds = options.getLaunchBounds();
        if (launchBounds.width() > stableBounds.width()
                || launchBounds.height() > stableBounds.height()) {
            return null;
        }
        if (!isResizeable) {
            final float boundsAspectRatio = (float) Math.max(launchBounds.width(),
                    launchBounds.height()) / Math.min(launchBounds.width(), launchBounds.height());
            if (appAspectRatio > 0) {
                if (Math.abs(boundsAspectRatio - appAspectRatio) > 0.05f) {
                    return null;
                }
            }
            if (activityOrientation != Configuration.ORIENTATION_UNDEFINED) {
                final int launchBoundsOrientation = DesktopModeCompatUtils
                        .computeConfigOrientation(launchBounds);
                if (launchBoundsOrientation != activityOrientation) {
                    return null;
                }
            }
        }
        return launchBounds;
    }

    private static Rect applyCascadingIfNeeded(@NonNull Size desiredSize,
            @NonNull Rect stableBounds, @Nullable ActivityOptions options, @NonNull Task task,
            boolean shouldRespectOptionPosition, boolean isResizeable, float appAspectRatio,
            int activityOrientation, @NonNull Consumer<String> logger) {
        final Rect optionBounds = options != null ? options.getLaunchBounds() : null;
        final Rect validOptionBounds = validateOptionBounds(options, stableBounds,
                isResizeable, appAspectRatio, activityOrientation);
        final Rect desizedSizeBounds = centerInScreen(desiredSize, stableBounds);
        if (!Flags.enableSteppedCascading()) {
            if (!shouldRespectOptionPosition) {
                return desizedSizeBounds;
            }
            return respectShellCascading(desiredSize, stableBounds, optionBounds);
        }

        final boolean isSizeAdjusted = validOptionBounds != null
                && (validOptionBounds.width() != desiredSize.getWidth()
                || validOptionBounds.height() != desiredSize.getHeight());
        final Transition transition = task.mTransitionController.getCollectingTransition();
        // If a Core-initiated transition has been requested already, this task launch has no chance
        // to be cascaded in Shell, so cascading needs to be done in Core as an exception.
        final boolean noHandleRequestInShell = transition != null
                && transition.mLogger.mRequest != null
                && transition.mLogger.mRequest.getDebugId() == transition.getSyncId();
        final DisplayContent display = task.getDisplayContent();
        final Task topLeafTask = display != null ? display.getTask(Task::isLeafTask) : null;
        if (!isSizeAdjusted && !noHandleRequestInShell
                && !isTopActivityResolverOrDelegate(topLeafTask)) {
            // Shell is responsible for cascading this task.
            Rect ret = validOptionBounds != null ? validOptionBounds : desizedSizeBounds;
            return ret;
        }

        if (shouldRespectOptionPosition && optionBounds != null && !isSizeAdjusted) {
            // Shell already applied cascading and we should respect it.
            desizedSizeBounds.offsetTo(optionBounds.left, optionBounds.top);
        }

        cascadeWindowStepped(task, desizedSizeBounds, stableBounds);
        logger.accept("stepped-cascade=" + desizedSizeBounds);
        return desizedSizeBounds;
    }

    static void cascadeWindowStepped(@NonNull Task task, @NonNull Rect desiredBoundsToCascade,
            @NonNull Rect stableBounds) {
        final Task deskTask = task.getRootTask();
        if (deskTask == null) {
            return;
        }

        final List<Rect> prevTaskBounds = new ArrayList<>();
        deskTask.forAllLeafTasks(leaf -> {
            final ActivityRecord topActivity = leaf.getTopNonFinishingActivity();
            if (task != leaf && leaf.inFreeformWindowingMode() && leaf.isVisibleRequested()
                    && topActivity != null && !topActivity.isNoDisplay()) {
                prevTaskBounds.add(leaf.getBounds());
            }
        }, /* traverseTopToBottom */ true);
        DesktopModeLaunchBoundsUtils.cascadeWindowStepped(stableBounds, desiredBoundsToCascade,
                prevTaskBounds, task.mWmService.mContext.getResources());
    }

    /**
     * Calculates final initial bounds based on the task's desired size and the cascading anchor
     * point extracted from the option bounds. Cascading behaviour should be kept in sync with
     * logic in {@link com.android.wm.shell.desktopmode.DesktopTaskPosition}.
     */
    @NonNull
    private static Rect respectShellCascading(@NonNull Size desiredSize, @NonNull Rect stableBounds,
            @NonNull Rect optionBounds) {
        final boolean leftAligned = stableBounds.left == optionBounds.left;
        final boolean rightAligned = stableBounds.right == optionBounds.right;
        final boolean topAligned = stableBounds.top == optionBounds.top;
        final boolean bottomAligned = stableBounds.bottom == optionBounds.bottom;
        if (leftAligned && topAligned) {
            // Bounds cascaded to top left, respect top left position anchor point.
            return new Rect(
                    optionBounds.left,
                    optionBounds.top,
                    optionBounds.left + desiredSize.getWidth(),
                    optionBounds.top + desiredSize.getHeight()
            );
        }
        if (leftAligned && bottomAligned) {
            // Bounds cascaded to bottom left, respect bottom left position anchor point.
            return new Rect(
                    optionBounds.left,
                    optionBounds.bottom - desiredSize.getHeight(),
                    optionBounds.left + desiredSize.getWidth(),
                    optionBounds.bottom
            );
        }
        if (rightAligned && topAligned) {
            // Bounds cascaded to top right, respect top right position anchor point.
            return new Rect(
                    optionBounds.right - desiredSize.getWidth(),
                    optionBounds.top,
                    optionBounds.right,
                    optionBounds.top + desiredSize.getHeight()
            );
        }
        if (rightAligned && bottomAligned) {
            // Bounds cascaded to bottom right, respect bottom right position anchor point.
            return new Rect(
                    optionBounds.right - desiredSize.getWidth(),
                    optionBounds.bottom - desiredSize.getHeight(),
                    optionBounds.right,
                    optionBounds.bottom);
        }
        // Bounds not cascaded to any corner, default to center position.
        return DesktopModeLaunchBoundsUtils.centerInScreen(desiredSize, stableBounds);
    }

    private static boolean isTopActivityResolverOrDelegate(@Nullable Task task) {
        if (task == null) {
            return false;
        }
        final ActivityRecord topActivity = task.getTopNonFinishingActivity();
        return topActivity != null && topActivity.isResolverOrDelegateActivity();
    }
}
