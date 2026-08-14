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

import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_CROSSFADE;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_ROTATE;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.window.TransitionInfo.FLAGS_IS_NON_APP_WINDOW;
import static android.window.TransitionInfo.FLAG_FILLS_TASK;
import static android.window.TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY;
import static android.window.TransitionInfo.FLAG_IS_DISPLAY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Point;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.TransitionUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public class RotationPlanner implements ITransitionPlanner {

    private final Context mContext;
    private final TransactionPool mTransactionPool;
    private final DisplayController mDisplayController;
    private final ShellExecutor mMainExecutor;
    private final ShellExecutor mAnimExecutor;
    private final CounterRotatorHelper mRotator;

    public RotationPlanner(Context context, TransactionPool pool,
            DisplayController displayController,
            ShellExecutor mainExecutor, ShellExecutor animExecutor) {
        mContext = context;
        mTransactionPool = pool;
        mDisplayController = displayController;
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mRotator = new CounterRotatorHelper();
    }

    private boolean isDisplayAreaOrIndependentRotation(TransitionInfo.Change change) {
        return change.hasFlags(FLAG_IS_DISPLAY)
                || (change.getParent() == null
                && (change.getStartRotation() != change.getEndRotation()
                        || (com.android.window.flags.Flags.animateNonTopRotationChange()
                        && change.getEndFixedRotation() >= 0)));
    }

    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            @NonNull IBinder transition, @NonNull TransitionInfo plannableInfo,
            @NonNull SurfaceControl.Transaction startTransaction) {

        TransitionInfo.Change rootRotationChange = null;
        List<TransitionInfo.Change> childChanges = null;

        // Iterate backwards so that root is processed before its children.
        for (int i = plannableInfo.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = plannableInfo.getChanges().get(i);

            if (change.getMode() == TRANSIT_CHANGE && isDisplayAreaOrIndependentRotation(change)) {
                rootRotationChange = change;
            } else if (rootRotationChange != null && rootRotationChange.getContainer() != null
                    && isDescendantOf(rootRotationChange.getContainer(), change, plannableInfo)) {
                if (childChanges == null) childChanges = new ArrayList<>();
                childChanges.add(change);
            }
        }

        if (rootRotationChange == null) {
            return;
        }

        final TransitionWindowAnimation transitionWindowAnimation =
                new TransitionWindowAnimation(mMainExecutor, mAnimExecutor, mTransactionPool);
        boolean isSeamlessDisplayChange = false;

        if (rootRotationChange.hasFlags(FLAG_IS_DISPLAY)) {
            final boolean isOnlyTranslucent = PlannerAnimationHelper.isOnlyTranslucent(
                    plannableInfo);
            final boolean wallpaperTransit = PlannerAnimationHelper.hasWallpaper(plannableInfo);
            // If the transition is an app OPEN/CLOSE, we use the counter-rotator instead of
            // a full rotation animation.
            if (plannableInfo.getType() != TRANSIT_CHANGE && !isOnlyTranslucent) {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                        "RotationPlanner: Using CounterRotatorHelper for closing changes");
                // Opening/closing an app into a new orientation.
                mRotator.handleClosingChanges(plannableInfo, startTransaction, rootRotationChange);

                final SurfaceControl.Transaction finishT =
                        transitionWindowAnimation.getOrCreateFinishTransaction();
                mRotator.cleanUp(finishT);
                plan.setAnimation(rootRotationChange.getContainer(), transitionWindowAnimation);
            } else {
                final int animHint = DefaultTransitionHandler.getRotationAnimationHint(
                        rootRotationChange, plannableInfo, mDisplayController);
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                        "RotationPlanner: animHint=%d", animHint);
                isSeamlessDisplayChange = animHint == ROTATION_ANIMATION_SEAMLESS;

                if (isSeamlessDisplayChange || animHint == ROTATION_ANIMATION_JUMPCUT) {
                    ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                            "RotationPlanner: skipping seamless or jumpcut rotation");
                    snapToTargetGeometry(startTransaction, rootRotationChange,
                            plannableInfo, isSeamlessDisplayChange);
                    plan.setAnimation(rootRotationChange.getContainer(), transitionWindowAnimation);
                } else {
                    final int flags =
                            wallpaperTransit ? ScreenRotationAnimation.FLAG_HAS_WALLPAPER : 0;
                    WindowAnimation anim = planRotationAnimation(startTransaction,
                            rootRotationChange,
                            plannableInfo, animHint, flags);
                    if (anim != null) {
                        snapToTargetGeometry(startTransaction, rootRotationChange,
                                plannableInfo, false /* skipCrop */);
                        transitionWindowAnimation.addWindowAnimation(anim);
                        plan.setAnimation(rootRotationChange.getContainer(),
                                transitionWindowAnimation);
                    }
                }
            }
        } else {
            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "RotationPlanner: processing independent non-display rotation=%s",
                    rootRotationChange.getLeash());
            final int animHint = com.android.window.flags.Flags.animateNonTopRotationChange()
                    && rootRotationChange.getEndFixedRotation() >= 0
                    ? ROTATION_ANIMATION_CROSSFADE
                    : ROTATION_ANIMATION_ROTATE;
            // Rotation change of independent non display window container.
            WindowAnimation anim = planRotationAnimation(startTransaction, rootRotationChange,
                    plannableInfo, animHint, 0);
            if (anim != null) {
                snapToTargetGeometry(startTransaction, rootRotationChange,
                        plannableInfo, false /* skipCrop */);
                transitionWindowAnimation.addWindowAnimation(anim);
                plan.setAnimation(rootRotationChange.getContainer(), transitionWindowAnimation);
            }
        }

        // Process inner stuff if any (children of the rotating display)
        if (childChanges != null) {
            for (int i = 0; i < childChanges.size(); ++i) {
                final TransitionInfo.Change change = childChanges.get(i);

                if (change.getMode() == TRANSIT_CHANGE) {
                    snapToTargetGeometry(startTransaction, change,
                            plannableInfo, isSeamlessDisplayChange);
                } else if (TransitionUtil.isClosingType(change.getMode())) {
                    ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                            "RotationPlanner: Hiding closing change=%s", change.getLeash());
                    startTransaction.hide(change.getLeash());
                }

                if (!change.hasFlags(FLAGS_IS_NON_APP_WINDOW)) {
                    plan.setAnimation(change.getContainer(), transitionWindowAnimation);
                }
            }
        }
    }

    @VisibleForTesting
    ScreenRotationAnimation createScreenRotationAnimation(Context context,
            TransactionPool pool, SurfaceControl.Transaction t, TransitionInfo.Change change,
            SurfaceControl rootLeash, int animHint, int flags) {
        return new ScreenRotationAnimation(context, pool, t, change, rootLeash, animHint, flags);
    }

    @Nullable
    WindowAnimation planRotationAnimation(SurfaceControl.Transaction startTransaction,
            TransitionInfo.Change change, TransitionInfo info, int animHint, int flags) {
        final int rootIdx = TransitionUtil.rootIndexFor(change, info);
        final ScreenRotationAnimation anim = createScreenRotationAnimation(mContext,
                mTransactionPool, startTransaction, change, info.getRoot(rootIdx).getLeash(),
                animHint, flags);

        Consumer<WindowAnimation> wrappedCallback = (winAnim) -> {
            anim.kill();
        };

        final WindowAnimation rotationAnimation = anim.buildAnimation(wrappedCallback,
                1.0f, mMainExecutor);
        if (rotationAnimation == null) {
            anim.kill();
            return null;
        }
        return rotationAnimation;
    }

    @NonNull
    @Override
    public String getDebugName() {
        return "RotationPlanner";
    }

    /**
     * Snap a window's surface to its final target position and crop.
     *
     * @param t             The transaction to apply the changes to.
     * @param change        The change object for the window.
     * @param plannableInfo The full transition information.
     * @param skipCrop      Whether to skip applying the window crop (useful for seamless
     *                      rotations).
     */
    public static void snapToTargetGeometry(@NonNull SurfaceControl.Transaction t,
            @NonNull TransitionInfo.Change change, @NonNull TransitionInfo plannableInfo,
            boolean skipCrop) {
        final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
        final boolean isTask = taskInfo != null;
        final WindowContainerToken parent = change.getParent();
        final boolean isChildTask = isTask && parent != null
                && plannableInfo.getChange(parent) != null
                && plannableInfo.getChange(parent).getTaskInfo() != null;

        // If task is child task, only set position in parent and update crop when needed,
        // unless the task is changing displays.
        if (isChildTask) {
            final Point positionInParent = taskInfo.positionInParent;
            t.setPosition(change.getLeash(), positionInParent.x, positionInParent.y);

            if (!change.getEndAbsBounds().equals(
                    plannableInfo.getChange(parent).getEndAbsBounds())) {
                t.setWindowCrop(change.getLeash(),
                        change.getEndAbsBounds().width(),
                        change.getEndAbsBounds().height());
            }
            return;
        }

        // Handle remaining window types (Root Tasks, Activities, etc.)
        if (parent == null) {
            // For independent change without a parent, we have reparented it to the root
            // leash in Transitions#setupAnimHierarchy.
            final int rootIdx = TransitionUtil.rootIndexFor(change, plannableInfo);
            t.setPosition(change.getLeash(),
                    change.getEndAbsBounds().left - plannableInfo.getRoot(rootIdx).getOffset().x,
                    change.getEndAbsBounds().top - plannableInfo.getRoot(rootIdx).getOffset().y);
        } else {
            t.setPosition(change.getLeash(),
                    change.getEndRelOffset().x, change.getEndRelOffset().y);
        }

        if (skipCrop) return;

        // Update Task and embedded split window crop bounds, otherwise we may see crop
        // on previous bounds during the rotation animation.
        final boolean isEmbeddedActivity = change.hasFlags(FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY)
                && !change.hasFlags(FLAG_FILLS_TASK);
        if (isTask || isEmbeddedActivity) {
            t.setWindowCrop(change.getLeash(),
                    change.getEndAbsBounds().width(), change.getEndAbsBounds().height());
        }
    }

    private boolean isDescendantOf(@NonNull WindowContainerToken root,
            @NonNull TransitionInfo.Change child,
            @NonNull TransitionInfo info) {
        Objects.requireNonNull(root);
        Objects.requireNonNull(child);
        Objects.requireNonNull(info);

        TransitionInfo.Change parent = child;
        while (parent != null && parent.getContainer() != null) {
            if (root.equals(parent.getContainer())) {
                return true;
            }
            WindowContainerToken parentToken = parent.getParent();
            if (parentToken == null) {
                return false;
            }
            parent = info.getChange(parentToken);
        }
        return false;
    }
}
