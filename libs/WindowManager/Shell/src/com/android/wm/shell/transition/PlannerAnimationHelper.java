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
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.window.TransitionInfo.FLAG_FILLS_TASK;
import static android.window.TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY;
import static android.window.TransitionInfo.FLAG_IS_WALLPAPER;
import static android.window.TransitionInfo.FLAG_SHOW_WALLPAPER;

import android.annotation.NonNull;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.view.SurfaceControl;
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
     * Sets up common animation constraints and builds WindowAnimation adding to the existing start
     * transaction.
     */
    public static WindowAnimation setupWindowAnimation(
            @NonNull Animation a,
            @NonNull TransitionInfo.Change change,
            @NonNull TransitionInfo plannableInfo,
            @NonNull DisplayController displayController,
            @NonNull CounterRotatorHelper rotator,
            @NonNull TransactionPool transactionPool,
            @NonNull ShellExecutor mainExecutor,
            @NonNull TransitionAnimationHelper.RoundedContentTracker roundedContentBounds,
            @NonNull SurfaceControl.Transaction startTransaction) {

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
        final Rect boundsForOffset = isClosingType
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

        if (a.getExtensionEdges() != 0x0
                && (change.hasFlags(FLAG_FILLS_TASK | FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY))) {
            startTransaction.setEdgeExtensionEffect(change.getLeash(), a.getExtensionEdges());
        }

        return WindowAnimation.Builder
                .withAnimation(change, a, transactionPool, change.getLeash())
                .setEndBounds(animRelOffset, clipRect)
                .setCornerRadius(cornerRadius)
                .setRoundedBounds(roundedContentBounds.forDisplay(change.getEndDisplayId()))
                .build();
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

    /**
     * Does `info` only contain translucent visibility changes (CHANGEs are ignored). We select
     * different animations and z-orders for these
     */
    public static boolean isOnlyTranslucent(@NonNull TransitionInfo info) {
        int translucentOpen = 0;
        int translucentClose = 0;
        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if (change.getMode() == TRANSIT_CHANGE) continue;
            if (change.hasFlags(android.window.TransitionInfo.FLAG_TRANSLUCENT)) {
                if (TransitionUtil.isOpeningType(change.getMode())) {
                    translucentOpen += 1;
                } else {
                    translucentClose += 1;
                }
            } else {
                return false;
            }
        }
        return (translucentOpen + translucentClose) > 0;
    }

    /**
     * Determines if there is a wallpaper transition or not.
     */
    public static boolean hasWallpaper(TransitionInfo info) {
        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if ((change.getFlags() & FLAG_SHOW_WALLPAPER) != 0
                    || (change.getFlags() & FLAG_IS_WALLPAPER) != 0) {
                return true;
            }
        }
        return false;
    }
}
