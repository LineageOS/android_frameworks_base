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

package com.android.wm.shell.transition;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;

import android.annotation.NonNull;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.view.animation.Animation;
import android.window.TransitionInfo;

import com.android.internal.policy.ScreenDecorationsUtils;
import com.android.internal.policy.TransitionAnimation;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.TransitionUtil;

/**
 * Helper class for shared animation setup in planners.
 */
public class PlannerAnimationHelper {

    /**
     * Sets up common animation constraints and builds WindowAnimation.
     */
    public static WindowAnimation setupWindowAnimation(
            @NonNull Animation a,
            @NonNull TransitionInfo.Change change,
            @NonNull TransitionInfo plannableInfo,
            @NonNull DisplayController displayController,
            @NonNull CounterRotatorHelper rotator,
            @NonNull TransactionPool transactionPool,
            @NonNull ShellExecutor mainExecutor,
            @NonNull TransitionAnimationHelper.RoundedContentTracker roundedContentBounds) {

        final boolean isClosingType = TransitionUtil.isClosingType(change.getMode());

        final int displayId = change.getEndDisplayId();
        final Context displayContext = displayController.getDisplayContext(displayId);

        if (displayContext != null
                && displayContext.getResources().getConfiguration().isScreenRound()) {
            a.setHasRoundedCorners(true);
        }

        final float cornerRadius = a.hasRoundedCorners() && displayContext != null
                ? ScreenDecorationsUtils.getWindowCornerRadius(displayContext)
                : 0f;

        final Rect clipRect = isClosingType
                ? new Rect(rotator.getEndBoundsInStartRotation(change))
                : new Rect(change.getEndAbsBounds());
        clipRect.offsetTo(0, 0);

        final TransitionInfo.Root animRoot = plannableInfo.getRoot(
                TransitionUtil.rootIndexFor(change, plannableInfo));
        final Rect boundsForOffset =
                com.android.window.flags.Flags.refineAncestorSearchAndBounds()
                        && isClosingType
                        ? change.getStartAbsBounds() : change.getEndAbsBounds();

        final Point animRelOffset = new Point(
                boundsForOffset.left - animRoot.getOffset().x,
                boundsForOffset.top - animRoot.getOffset().y);

        if (!a.isInitialized()) {
            final Rect animationRange = isClosingType
                    ? change.getStartAbsBounds() : change.getEndAbsBounds();
            a.initialize(animationRange.width(), animationRange.height(),
                    change.getEndAbsBounds().width(), change.getEndAbsBounds().height());
        }
        a.restrictDuration(TransitionAnimation.MAX_ANIMATION_DURATION);

        return DefaultSurfaceAnimator.buildWindowAnimation(
                a, change, change.getLeash(),
                (anim) -> { /* Hook managed natively by Mixpatcher start() override */ },
                transactionPool, mainExecutor,
                animRelOffset, cornerRadius, clipRect,
                roundedContentBounds.forDisplay(change.getEndDisplayId()));
    }

    /**
     * Finds the index of the top-most opaque fullscreen window in the TransitionInfo.
     * Front-to-back ordering implies index 0 is the top-most window.
     *
     * @param info The TransitionInfo to analyze.
     * @return The index of the opaque fullscreen window, or -1 if none found.
     */
    public static int findTopFullscreenOccluderIdx(@NonNull TransitionInfo info) {
        for (int i = 0; i < info.getChanges().size(); ++i) {
            TransitionInfo.Change change = info.getChanges().get(i);
            if ((change.getFlags() & TransitionInfo.FLAG_TRANSLUCENT) == 0
                    && change.getTaskInfo() != null
                    && change.getTaskInfo().getWindowingMode() == WINDOWING_MODE_FULLSCREEN) {
                return i;
            }
        }
        return -1;
    }
}
