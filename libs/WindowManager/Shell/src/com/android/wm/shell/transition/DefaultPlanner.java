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

import static android.app.admin.DevicePolicyManager.ACTION_DEVICE_POLICY_RESOURCE_UPDATED;
import static android.app.admin.DevicePolicyManager.EXTRA_RESOURCE_TYPE;
import static android.app.admin.DevicePolicyManager.EXTRA_RESOURCE_TYPE_DRAWABLE;
import static android.app.admin.DevicePolicyResources.Drawables.Source.PROFILE_SWITCH_ANIMATION;
import static android.app.admin.DevicePolicyResources.Drawables.Style.OUTLINE;
import static android.app.admin.DevicePolicyResources.Drawables.WORK_PROFILE_ICON;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;

import static com.android.internal.policy.TransitionAnimation.WALLPAPER_TRANSITION_INTRA_CLOSE;
import static com.android.internal.policy.TransitionAnimation.WALLPAPER_TRANSITION_INTRA_OPEN;
import static com.android.internal.policy.TransitionAnimation.WALLPAPER_TRANSITION_NONE;
import static com.android.wm.shell.transition.TransitionAnimationHelper.getTransitionBackgroundColorIfSet;
import static com.android.wm.shell.transition.TransitionAnimationHelper.getWallpaperTransitType;
import static com.android.wm.shell.transition.TransitionAnimationHelper.isAnimationsDisabledForAnyDisplay;
import static com.android.wm.shell.transition.TransitionAnimationHelper.loadAnimation;

import android.annotation.ColorInt;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityThread;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.IBinder;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.animation.Animation;
import android.window.TransitionInfo;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.policy.TransitionAnimation;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.TransitionUtil;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * An isolated planner that handles custom animations, bounds changes, and acts as the
 * final fallback planner for the Mixpatcher architecture.
 */
public class DefaultPlanner implements ITransitionPlanner {
    private static final String TAG = "DefaultPlanner";
    private final Context mContext;
    private final TransactionPool mTransactionPool;
    private final DisplayController mDisplayController;
    private final ShellExecutor mMainExecutor;
    private final ShellExecutor mAnimExecutor;
    private final TransitionAnimation mTransitionAnimation;
    private final CounterRotatorHelper mRotator;
    private final TransitionAnimationHelper.RoundedContentTracker mRoundedContentBounds;
    private final DevicePolicyManager mDevicePolicyManager;
    @Nullable
    private Drawable mEnterpriseThumbnailDrawable;
    private final Rect mInsets = new Rect(0, 0, 0, 0);
    private float mTransitionAnimationScaleSetting = 1.0f;

    @VisibleForTesting
    Supplier<SurfaceControl.Builder> mSurfaceControlBuilderSupplier = SurfaceControl.Builder::new;

    private final BroadcastReceiver mEnterpriseResourceUpdatedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getIntExtra(EXTRA_RESOURCE_TYPE, /* default= */ -1)
                    != EXTRA_RESOURCE_TYPE_DRAWABLE) {
                return;
            }
            updateEnterpriseThumbnailDrawable();
        }
    };

    public DefaultPlanner(Context context, TransactionPool pool,
            DisplayController displayController, DisplayInsetsController displayInsetsController,
            ShellExecutor mainExecutor, ShellExecutor animExecutor) {
        this(context, pool, displayController, displayInsetsController, mainExecutor, animExecutor,
                new TransitionAnimation(context, false, TAG));
    }

    @VisibleForTesting
    DefaultPlanner(Context context, TransactionPool pool,
            DisplayController displayController, DisplayInsetsController displayInsetsController,
            ShellExecutor mainExecutor, ShellExecutor animExecutor,
            TransitionAnimation transitionAnimation) {
        mContext = context;
        mTransactionPool = pool;
        mDisplayController = displayController;
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mTransitionAnimation = transitionAnimation;
        mRotator = new CounterRotatorHelper();
        mRoundedContentBounds = new TransitionAnimationHelper.RoundedContentTracker(
                displayController, displayInsetsController);
        mRoundedContentBounds.init();

        mDevicePolicyManager = mContext.getSystemService(DevicePolicyManager.class);
        updateEnterpriseThumbnailDrawable();
        registerEnterpriseResourceReceiver(mContext);
    }

    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            @NonNull IBinder transition, @NonNull TransitionInfo plannableInfo,
            @NonNull SurfaceControl.Transaction startTransaction) {

        // Claim all changes if we don't need any animations
        if (isAnimationsDisabledForAnyDisplay(fullInfo, mDisplayController)
                || TransitionUtil.isAllNoAnimation(fullInfo)
                || TransitionUtil.isAllStationary(fullInfo)
                || (fullInfo.getFlags() & WindowManager.TRANSIT_FLAG_INVISIBLE) != 0) {
            for (int i = 0; i < plannableInfo.getChanges().size(); i++) {
                plan.setAnimation(plannableInfo.getChanges().get(i).getContainer(),
                        new NoAnimation());
            }
            return;
        }

        TransitionWindowAnimation transitionWindowAnimation = null;
        NoAnimation noAnimation = null;

        final boolean isDreamTransition = TransitionUtil.isDreamTransition(fullInfo);
        final int wallpaperTransit = getWallpaperTransitType(fullInfo);
        @ColorInt int backgroundColorForTransition = 0;
        final boolean allowBackground = fullInfo.getChanges().size() > 1
                && (wallpaperTransit != WALLPAPER_TRANSITION_INTRA_OPEN
                && wallpaperTransit != WALLPAPER_TRANSITION_INTRA_CLOSE);
        if (allowBackground) {
            backgroundColorForTransition = getBackgroundColor(fullInfo, wallpaperTransit);
        }

        for (int i = plannableInfo.getChanges().size() - 1; i >= 0; --i) {
            TransitionInfo.Change change = plannableInfo.getChanges().get(i);

            if (change.hasFlags(TransitionInfo.FLAGS_IS_NON_APP_WINDOW)
                    || !TransitionInfo.isIndependent(change, plannableInfo)) {
                if (noAnimation == null) {
                    noAnimation = new NoAnimation();
                }
                plan.setAnimation(change.getContainer(), noAnimation);
                continue;
            }

            final int type = TransitionAnimationHelper.getTransitionTypeFromInfo(plannableInfo);
            Animation a = loadAnimation(type, plannableInfo, change, wallpaperTransit,
                    isDreamTransition, mTransitionAnimation, mRotator, mInsets,
                    mTransitionAnimationScaleSetting);
            WindowAnimation winAnim = null;

            if (a != null) {
                winAnim = PlannerAnimationHelper.setupWindowAnimation(
                        a, change, plannableInfo, mDisplayController, mRotator,
                        mTransactionPool, mMainExecutor, mRoundedContentBounds, startTransaction);

                if (allowBackground) {
                    backgroundColorForTransition = getTransitionBackgroundColorIfSet(change, a,
                            backgroundColorForTransition);
                }
            }

            if (winAnim == null) {
                Log.wtf(TAG, "Jumpcut. Failed to plan animation for unhandled change: " + change);
                final int mode = change.getMode();
                SurfaceControl leash = change.getLeash();
                if (TransitionUtil.isOpeningMode(mode)) {
                    startTransaction.show(leash);
                    startTransaction.setAlpha(leash, 1.0f);
                } else if (TransitionUtil.isClosingMode(mode)) {
                    startTransaction.hide(leash);
                } else if (mode == TRANSIT_CHANGE) {
                    if (change.getParent() == null) {
                        final int rootIdx = TransitionUtil.rootIndexFor(change, plannableInfo);
                        final Point rootOffset = plannableInfo.getRoot(rootIdx).getOffset();
                        startTransaction.setPosition(leash,
                                change.getEndAbsBounds().left - rootOffset.x,
                                change.getEndAbsBounds().top - rootOffset.y);
                    } else {
                        startTransaction.setPosition(leash,
                                change.getEndRelOffset().x, change.getEndRelOffset().y);
                    }

                    if (change.getTaskInfo() != null) {
                        startTransaction.setWindowCrop(leash,
                                change.getEndAbsBounds().width(),
                                change.getEndAbsBounds().height());
                    }
                }
                if (noAnimation == null) {
                    noAnimation = new NoAnimation();
                }
                plan.setAnimation(change.getContainer(), noAnimation);
                continue;
            }

            if (transitionWindowAnimation == null) {
                transitionWindowAnimation = new TransitionWindowAnimation(mMainExecutor,
                        mAnimExecutor, mTransactionPool);
            }
            transitionWindowAnimation.addWindowAnimation(winAnim);

            final TransitionInfo.AnimationOptions options = change.getAnimationOptions();
            if (options != null) {
                TransitionAnimationHelper.RoundedContentPerDisplay roundedBounds =
                        change.getEndDisplayId() == android.view.Display.INVALID_DISPLAY
                                ? null
                                : mRoundedContentBounds.forDisplay(change.getEndDisplayId());
                Optional<WindowAnimation> thumbAnim = TransitionAnimationHelper.attachThumbnail(
                        (wAnim) -> {
                        },
                        change, options, winAnim.getCornerRadius(), mTransitionAnimation,
                        mContext, mEnterpriseThumbnailDrawable, mInsets, mTransactionPool,
                        mMainExecutor, mTransitionAnimationScaleSetting, roundedBounds);
                thumbAnim.ifPresent(transitionWindowAnimation::addWindowAnimation);
            }

            plan.setAnimation(change.getContainer(), transitionWindowAnimation);
        }

        if (backgroundColorForTransition != 0) {
            addBackgroundColor(plannableInfo, backgroundColorForTransition, startTransaction);
        }
    }

    private void addBackgroundColor(@NonNull TransitionInfo info,
            @ColorInt int color, @NonNull SurfaceControl.Transaction startTransaction) {
        final Color bgColor = Color.valueOf(color);
        final float[] colorArray = new float[]{bgColor.red(), bgColor.green(), bgColor.blue()};

        for (int i = 0; i < info.getRootCount(); ++i) {
            final SurfaceControl backgroundSurface = mSurfaceControlBuilderSupplier.get()
                    .setName("animation-background for #" + info.getDebugId())
                    .setCallsite(TAG)
                    .setColorLayer()
                    .setParent(info.getRoot(i).getLeash())
                    .build();

            startTransaction.setColor(backgroundSurface, colorArray)
                    .setLayer(backgroundSurface, -1)
                    .show(backgroundSurface);
        }
    }

    private int getBackgroundColor(TransitionInfo info, int wallpaperTransit) {
        @ColorInt int backgroundColorForTransition = 0;
        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if (change.getTaskInfo() != null) {
                final boolean isTranslucent = (change.getFlags() & FLAG_TRANSLUCENT) != 0;
                if (!isTranslucent && TransitionUtil.isOpenOrCloseMode(change.getMode())
                        && TransitionUtil.isOpenOrCloseMode(info.getType())
                        && wallpaperTransit == WALLPAPER_TRANSITION_NONE) {
                    final Context uiContext = getSystemUiContext(change.getEndDisplayId());
                    backgroundColorForTransition =
                            uiContext.getColor(R.color.overview_background);
                    break; // One is enough to set the global background color
                }
            }
        }
        return backgroundColorForTransition;
    }

    @VisibleForTesting
    Context getSystemUiContext(int displayId) {
        return ActivityThread.currentActivityThread().getSystemUiContext(displayId);
    }

    @VisibleForTesting
    void updateEnterpriseThumbnailDrawable() {
        if (mDevicePolicyManager != null) {
            mEnterpriseThumbnailDrawable = mDevicePolicyManager.getResources().getDrawable(
                    WORK_PROFILE_ICON, OUTLINE, PROFILE_SWITCH_ANIMATION,
                    () -> mContext.getDrawable(R.drawable.ic_corp_badge));
        }
    }

    @VisibleForTesting
    void registerEnterpriseResourceReceiver(@NonNull Context context) {
        context.registerReceiver(mEnterpriseResourceUpdatedReceiver,
                new IntentFilter(ACTION_DEVICE_POLICY_RESOURCE_UPDATED),
                null, null, Context.RECEIVER_EXPORTED);
    }


    @NonNull
    @Override
    public String getDebugName() {
        return TAG;
    }

}
