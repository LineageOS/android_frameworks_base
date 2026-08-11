/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.wm.shell.bubbles.bar;

import static android.view.View.ALPHA;
import static android.view.View.INVISIBLE;
import static android.view.View.SCALE_X;
import static android.view.View.SCALE_Y;
import static android.view.View.TRANSLATION_X;
import static android.view.View.TRANSLATION_Y;
import static android.view.View.VISIBLE;
import static android.view.View.X;
import static android.view.View.Y;

import static com.android.wm.shell.bubbles.bar.BubbleBarExpandedView.CORNER_RADIUS;
import static com.android.wm.shell.bubbles.bar.BubbleBarExpandedView.SWIPE_DOWN_CLIP;
import static com.android.wm.shell.bubbles.bar.BubbleBarExpandedView.TASK_VIEW_ALPHA;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_BUBBLES;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_BUBBLES_NOISY;
import static com.android.wm.shell.shared.animation.Interpolators.EMPHASIZED;
import static com.android.wm.shell.shared.animation.Interpolators.EMPHASIZED_DECELERATE;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;
import android.view.SurfaceControl;
import android.widget.FrameLayout;
import android.window.WindowAnimationState;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.app.animation.Interpolators;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.Flags;
import com.android.wm.shell.R;
import com.android.wm.shell.animation.SizeChangeAnimation;
import com.android.wm.shell.bubbles.Bubble;
import com.android.wm.shell.bubbles.BubbleOverflow;
import com.android.wm.shell.bubbles.BubblePositioner;
import com.android.wm.shell.bubbles.BubbleViewProvider;
import com.android.wm.shell.bubbles.animation.AnimatableScaleMatrix;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.animation.PhysicsAnimator;
import com.android.wm.shell.shared.bubbles.logging.BubbleLog;
import com.android.wm.shell.shared.magnetictarget.MagnetizedObject.MagneticTarget;
import com.android.wm.shell.taskview.TaskView;

import java.util.function.Consumer;

/**
 * Helper class to animate a {@link BubbleBarExpandedView} on a bubble.
 */
public class BubbleBarAnimationHelper {

    private static final String TAG = BubbleBarAnimationHelper.class.getSimpleName();

    private static final float EXPANDED_VIEW_ANIMATE_SCALE_AMOUNT = 0.1f;
    private static final float EXPANDED_VIEW_ANIMATE_OUT_SCALE_AMOUNT = .75f;
    private static final int EXPANDED_VIEW_EXPAND_ALPHA_DURATION = 150;
    private static final int EXPANDED_VIEW_SNAP_TO_DISMISS_DURATION = 400;
    private static final int EXPANDED_VIEW_ANIMATE_TO_REST_DURATION = 400;
    private static final int EXPANDED_VIEW_DISMISS_DURATION = 250;
    private static final int EXPANDED_VIEW_DRAG_ANIMATION_DURATION = 400;
    /**
     * Additional scale applied to expanded view when it is positioned inside a magnetic target.
     */
    private static final float EXPANDED_VIEW_IN_TARGET_SCALE = 0.2f;
    private static final float EXPANDED_VIEW_DRAG_SCALE = 0.4f;
    private static final float DISMISS_VIEW_SCALE = 1.25f;
    private static final int HANDLE_ALPHA_ANIMATION_DURATION = 100;

    private static final float SWITCH_OUT_SCALE = 0.97f;
    private static final long SWITCH_OUT_SCALE_DURATION = 200L;
    private static final long SWITCH_OUT_ALPHA_DURATION = 100L;
    private static final long SWITCH_OUT_HANDLE_ALPHA_DURATION = 50L;
    private static final long SWITCH_IN_ANIM_DELAY = 50L;
    private static final long SWITCH_IN_TX_DURATION = 350L;
    private static final long SWITCH_IN_ALPHA_DURATION = 50L;
    // Keep this handle alpha delay at least as long as alpha animation for both expanded views.
    private static final long SWITCH_IN_HANDLE_ALPHA_DELAY = 150L;
    private static final long SWITCH_IN_HANDLE_ALPHA_DURATION = 100L;

    /** Spring config for the expanded view scale-in animation. */
    private final PhysicsAnimator.SpringConfig mScaleInSpringConfig =
            new PhysicsAnimator.SpringConfig(300f, 0.9f);

    /** Spring config for the expanded view scale-out animation. */
    private final PhysicsAnimator.SpringConfig mScaleOutSpringConfig =
            new PhysicsAnimator.SpringConfig(900f, 1f);

    private final int mSwitchAnimPositionOffset;

    /** Matrix used to scale the expanded view container with a given pivot point. */
    private final AnimatableScaleMatrix mExpandedViewContainerMatrix = new AnimatableScaleMatrix();

    @Nullable
    private Animator mRunningAnimator;

    /**
     * Separate field used to detect an active swipe-to-drag transition and redirect subsequent user
     * gestures to the animator while animation is playing.
     */
    @Nullable
    private CollapseToDragAnimator mCollapseToDragAnimator;

    private final BubblePositioner mPositioner;
    private final int[] mTmpLocation = new int[2];

    // TODO(b/381936992): remove expanded bubble state from this helper class
    private BubbleViewProvider mExpandedBubble;
    private BubbleBarExpandedView mExpandedViewWithPendingAnimation;
    private final ShellExecutor mMainExecutor;

    public BubbleBarAnimationHelper(Context context, BubblePositioner positioner,
            ShellExecutor mainExecutor) {
        mPositioner = positioner;
        mSwitchAnimPositionOffset = context.getResources().getDimensionPixelSize(
                R.dimen.bubble_bar_expanded_view_switch_offset);
        mMainExecutor = mainExecutor;
    }

    /**
     * Animates the provided bubble's expanded view to the expanded state.
     *
     * @param endRunnable a runnable to run at the end of the animation (even if the animation is
     *                    canceled)
     */
    public void animateExpansion(BubbleViewProvider expandedBubble,
            @Nullable Runnable endRunnable) {
        BubbleLog.d("BBAnimationHelper.animateExpansion() key=%s", expandedBubble.getKey());
        mExpandedBubble = expandedBubble;
        final BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            return;
        }

        prepareForAnimateIn(bbev);

        setScaleFromBubbleBar(mExpandedViewContainerMatrix,
                1f - EXPANDED_VIEW_ANIMATE_SCALE_AMOUNT);

        Animator alphaAnim = createAlphaAnimator(bbev, /* visible= */ true);
        alphaAnim.setDuration(EXPANDED_VIEW_EXPAND_ALPHA_DURATION);
        alphaAnim.setInterpolator(Interpolators.PANEL_CLOSE_ACCELERATED);
        alphaAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                bbev.setAnimating(false);
            }
        });

        Runnable animationRunnable = () -> {
            bbev.getHandleView().setAlpha(1);
            startNewAnimator(alphaAnim);

            PhysicsAnimator.getInstance(mExpandedViewContainerMatrix).cancel();
            PhysicsAnimator.getInstance(mExpandedViewContainerMatrix)
                    .spring(AnimatableScaleMatrix.SCALE_X,
                            AnimatableScaleMatrix.getAnimatableValueForScaleFactor(1f),
                            mScaleInSpringConfig)
                    .spring(AnimatableScaleMatrix.SCALE_Y,
                            AnimatableScaleMatrix.getAnimatableValueForScaleFactor(1f),
                            mScaleInSpringConfig)
                    .addUpdateListener((target, values) -> {
                        bbev.setAnimationMatrix(mExpandedViewContainerMatrix);
                    })
                    .withEndOrCancelActions(() -> {
                        bbev.setAnimationMatrix(null);
                        updateExpandedView(bbev);
                        ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                                "BBAnimationHelper.animateExpansion.withEndOrCancelActions()");
                        if (endRunnable != null) {
                            endRunnable.run();
                        }
                    })
                    .start();
        };
        animateExpansionWhenTaskViewVisible(bbev, animationRunnable, endRunnable);
    }

    private void prepareForAnimateIn(BubbleBarExpandedView bbev) {
        ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BBAnimationHelper.prepareForAnimateIn()");
        bbev.setAnimating(true);
        updateExpandedView(bbev);

        // Pre-draw the focus border outline on the incoming view. This avoids a flicker from the
        // focus outline being drawn when the view truly has focus.
        bbev.setTaskFocused(true);

        // We need to be Z ordered on top in order for taskView alpha to work.
        // It is also set when the alpha animation starts, but needs to be set here to too avoid
        // flickers.
        bbev.setSurfaceZOrderedOnTop(true);
        bbev.setTaskViewAlpha(0f);
        bbev.setContentVisibility(false);
        bbev.setVisibility(VISIBLE);
    }

    /**
     * Collapses the currently expanded bubble.
     *
     * @param endRunnable a runnable to run at the end of the animation (even if the animation is
     *                    canceled)
     */
    public void animateCollapse(Runnable endRunnable) {
        ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BBAnimationHelper.animateCollapse()");
        final BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            Log.w(TAG, "Trying to animate collapse without a bubble");
            return;
        }

        bbev.setAnimating(true);

        setScaleFromBubbleBar(mExpandedViewContainerMatrix, 1f);

        Animator alphaAnim = createAlphaAnimator(bbev, /* visible= */ false);
        alphaAnim.setDuration(EXPANDED_VIEW_EXPAND_ALPHA_DURATION);
        alphaAnim.setInterpolator(Interpolators.PANEL_CLOSE_ACCELERATED);
        alphaAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                bbev.setAnimating(false);
            }
        });

        startNewAnimator(alphaAnim);
        PhysicsAnimator.getInstance(mExpandedViewContainerMatrix).cancel();
        PhysicsAnimator.getInstance(mExpandedViewContainerMatrix)
                .spring(
                        AnimatableScaleMatrix.SCALE_X,
                        AnimatableScaleMatrix.getAnimatableValueForScaleFactor(
                                EXPANDED_VIEW_ANIMATE_OUT_SCALE_AMOUNT),
                        mScaleOutSpringConfig)
                .spring(
                        AnimatableScaleMatrix.SCALE_Y,
                        AnimatableScaleMatrix.getAnimatableValueForScaleFactor(
                                EXPANDED_VIEW_ANIMATE_OUT_SCALE_AMOUNT),
                        mScaleOutSpringConfig)
                .addUpdateListener(
                        (target, values) -> {
                            bbev.setAnimationMatrix(mExpandedViewContainerMatrix);
                        })
                .withEndOrCancelActions(
                        () -> {
                            bbev.setAnimationMatrix(null);
                            bbev.resetBottomClip();
                            if (Flags.enableBubbleSwipeDownToCollapse()) {
                                bbev.setTranslationY(0);
                                bbev.setSwipeDownClip(0);
                            }
                            ProtoLog.d(
                                    WM_SHELL_BUBBLES_NOISY,
                                    "BBAnimationHelper.animateCollapse.withEndOrCancelActions()");
                            if (endRunnable != null) {
                                endRunnable.run();
                            }
                        })
                .start();
    }

    private void setScaleFromBubbleBar(AnimatableScaleMatrix matrix, float scale) {
        // Set the pivot point for the scale, so the view animates out from the bubble bar.
        Rect availableRect = mPositioner.getAvailableRect();
        float pivotX = mPositioner.isBubbleBarOnLeft() ? availableRect.left : availableRect.right;
        float pivotY = mPositioner.getBubbleBarTopOnScreen();
        matrix.setScale(scale, scale, pivotX, pivotY);
    }

    /**
     * Animate between two bubble views using a switch animation
     *
     * @param fromBubble bubble to hide
     * @param toBubble bubble to show
     * @param shouldApplyAsJumpcut whether or not to skip the animation to act like as jumpcut.
     * @param endRunnable optional runnable after animation finishes (even if the animation is
     *                    canceled)
     */
    public void animateSwitch(BubbleViewProvider fromBubble, BubbleViewProvider toBubble,
            boolean shouldApplyAsJumpcut, @Nullable Runnable endRunnable) {
        BubbleLog.d("BBAnimationHelper.animateSwitch(): from=%s to=%s",
                fromBubble.getKey(), toBubble.getKey());
        /*
         * Switch animation
         *
         * |.....................fromBubble scale to 0.97.....................|
         * |fromBubble handle alpha 0|....fromBubble alpha to 0.....|         |
         * 0-------------------------50-----------------------100---150--------200----------250--400
         *                           |..toBubble alpha to 1...|     |toBubble handle alpha 1|    |
         *                           |................toBubble position +/-48 to 0...............|
         */

        mExpandedBubble = toBubble;
        final BubbleBarExpandedView toBbev = toBubble.getBubbleBarExpandedView();
        final BubbleBarExpandedView fromBbev = fromBubble.getBubbleBarExpandedView();
        if (toBbev == null || fromBbev == null) {
            return;
        }

        fromBbev.setAnimating(true);

        prepareForAnimateIn(toBbev);
        final float endTx = toBbev.getTranslationX();
        final float startTx = getSwitchAnimationInitialTx(endTx);

        AnimatorSet switchAnim = new AnimatorSet();
        switchAnim.playTogether(
                switchOutAnimator(fromBbev), switchInAnimator(toBbev, startTx, endTx));

        final Runnable animationRunnable;
        if (shouldApplyAsJumpcut) {
            // For jumpcut animation, we need to wait until the TaskView update transaction is
            // applied; otherwise, it will remove the closing Task surface before the opening
            // TaskView is visible.
            animationRunnable = () -> {
                // The executeOnTaskViewDraw need to be added when the runnable is executed to make
                // sure it won't be triggered before #animateExpansionWhenTaskViewVisible.
                if (endRunnable != null) {
                    toBbev.executeOnTaskViewDraw(mMainExecutor,
                            () -> {
                                ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                                        "BBAnimationHelper.animateSwitch(): finished");
                                endRunnable.run();
                            });
                }
                startNewAnimator(switchAnim);
                // Immediately jump to the ending stage as jumpcut.
                switchAnim.end();
                toBbev.getCaptionView().setAlpha(1f);
                toBbev.getHandleView().setAlpha(1f);
            };
        } else {
            // For normal animation, the end runnable can be added to onAnimationEnd directly since
            // the TaskView visible update should have been done early.
            if (endRunnable != null) {
                switchAnim.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        toBbev.getCaptionView().setAlpha(1f);
                        toBbev.getHandleView().setAlpha(1f);
                        ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                                "BBAnimationHelper.animateSwitch(): finished");
                        endRunnable.run();
                    }
                });
            }
            animationRunnable = () -> startNewAnimator(switchAnim);
        }

        animateExpansionWhenTaskViewVisible(toBbev, animationRunnable, endRunnable);
    }

    private void animateExpansionWhenTaskViewVisible(@NonNull BubbleBarExpandedView bbev,
            @NonNull Runnable animationRunnable, @Nullable Runnable endRunnable) {
        // When a new animation is requested, the old pending animation should be canceled,
        // regardless of whether the new animation is run immediately or not.
        cancelPendingAnimation();
        boolean pending = bbev.animateExpansionWhenTaskViewVisible(() -> {
            mExpandedViewWithPendingAnimation = null;
            animationRunnable.run();
        }, endRunnable);
        if (pending) {
            mExpandedViewWithPendingAnimation = bbev;
        }
    }

    private float getSwitchAnimationInitialTx(float endTx) {
        if (mPositioner.isBubbleBarOnLeft()) {
            return endTx - mSwitchAnimPositionOffset;
        } else {
            return endTx + mSwitchAnimPositionOffset;
        }
    }

    private Animator switchOutAnimator(BubbleBarExpandedView bbev) {
        setPivotToCenter(bbev);
        AnimatorSet scaleAnim = new AnimatorSet();
        scaleAnim.playTogether(
                ObjectAnimator.ofFloat(bbev, SCALE_X, SWITCH_OUT_SCALE),
                ObjectAnimator.ofFloat(bbev, SCALE_Y, SWITCH_OUT_SCALE)
        );
        scaleAnim.setInterpolator(Interpolators.ACCELERATE);
        scaleAnim.setDuration(SWITCH_OUT_SCALE_DURATION);

        Animator alphaAnim = createAlphaAnimator(bbev, /* visible= */ false);
        alphaAnim.setStartDelay(SWITCH_OUT_HANDLE_ALPHA_DURATION);
        alphaAnim.setDuration(SWITCH_OUT_ALPHA_DURATION);

        ObjectAnimator handleAlphaAnim = ObjectAnimator.ofFloat(bbev.getHandleView(), ALPHA, 0f)
                .setDuration(SWITCH_OUT_HANDLE_ALPHA_DURATION);

        AnimatorSet animator = new AnimatorSet();
        animator.playTogether(scaleAnim, alphaAnim, handleAlphaAnim);

        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                bbev.setAnimating(false);
            }
        });
        return animator;
    }

    private Animator switchInAnimator(BubbleBarExpandedView bbev, float startTx, float restingTx) {
        ObjectAnimator positionAnim =
                ObjectAnimator.ofFloat(bbev, TRANSLATION_X, startTx, restingTx);
        positionAnim.setInterpolator(Interpolators.EMPHASIZED_DECELERATE);
        positionAnim.setStartDelay(SWITCH_IN_ANIM_DELAY);
        positionAnim.setDuration(SWITCH_IN_TX_DURATION);

        // Animate alpha directly to have finer control over surface z-ordering
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(bbev, TASK_VIEW_ALPHA, 1f);
        alphaAnim.setStartDelay(SWITCH_IN_ANIM_DELAY);
        alphaAnim.setDuration(SWITCH_IN_ALPHA_DURATION);
        alphaAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                bbev.setSurfaceZOrderedOnTop(true);
                bbev.setVisibility(VISIBLE);
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                bbev.setContentVisibility(true);
                // The outgoing expanded view alpha animation is still in progress.
                // Do not reset the surface z-order as otherwise the outgoing expanded view is
                // placed on top.
            }
        });

        bbev.getCaptionView().setAlpha(0f);
        ObjectAnimator captionAlphaAnim = ObjectAnimator.ofFloat(bbev.getCaptionView(), ALPHA, 1f);
        captionAlphaAnim.setStartDelay(SWITCH_IN_ANIM_DELAY);
        captionAlphaAnim.setDuration(SWITCH_IN_ALPHA_DURATION);

        bbev.getHandleView().setAlpha(0f);
        ObjectAnimator handleAlphaAnim = ObjectAnimator.ofFloat(bbev.getHandleView(), ALPHA, 1f);
        handleAlphaAnim.setStartDelay(SWITCH_IN_HANDLE_ALPHA_DELAY);
        handleAlphaAnim.setDuration(SWITCH_IN_HANDLE_ALPHA_DURATION);
        handleAlphaAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                bbev.setSurfaceZOrderedOnTop(false);
                bbev.setAnimating(false);
            }
        });

        AnimatorSet animator = new AnimatorSet();
        animator.playTogether(positionAnim, alphaAnim, captionAlphaAnim, handleAlphaAnim);

        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                updateExpandedView(bbev);
            }
        });
        return animator;
    }

    /**
     * Animates the expanded bubble while it is being dragged.
     *
     * @param x the target horizontal position of the dragged expanded view
     * @param y the target vertical position of the dragged expanded view
     */
    public void animateStartDrag(float x, float y) {
        BubbleLog.d("BBAnimationHelper.animateStartDrag()");
        final BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            BubbleLog.e("Trying to animate start drag without a bubble");
            return;
        }
        setDragPivot(bbev);
        bbev.setDragging(true);
        // Corner radius gets scaled, apply the reverse scale to ensure we have the desired radius
        final float cornerRadius = bbev.getDraggedCornerRadius() / EXPANDED_VIEW_DRAG_SCALE;

        AnimatorSet contentAnim = new AnimatorSet();
        contentAnim.playTogether(
                ObjectAnimator.ofFloat(bbev, SCALE_X, EXPANDED_VIEW_DRAG_SCALE),
                ObjectAnimator.ofFloat(bbev, SCALE_Y, EXPANDED_VIEW_DRAG_SCALE),
                ObjectAnimator.ofFloat(bbev, CORNER_RADIUS, cornerRadius)
        );
        contentAnim.setDuration(EXPANDED_VIEW_DRAG_ANIMATION_DURATION).setInterpolator(EMPHASIZED);

        ObjectAnimator handleAnim = ObjectAnimator.ofFloat(bbev.getHandleView(), ALPHA, 0f)
                .setDuration(HANDLE_ALPHA_ANIMATION_DURATION);

        AnimatorSet animatorSet = new AnimatorSet();
        CollapseToDragAnimator dragStartAnim = null;
        if (Flags.enableBubbleSwipeDownToCollapse()) {
            dragStartAnim = new CollapseToDragAnimator(bbev, x, y);
            dragStartAnim
                    .setDuration(EXPANDED_VIEW_DRAG_ANIMATION_DURATION)
                    .setInterpolator(EMPHASIZED);
            animatorSet.playTogether(contentAnim, handleAnim, dragStartAnim);
        } else {
            animatorSet.playTogether(contentAnim, handleAnim);
        }

        animatorSet.addListener(new DragAnimatorListenerAdapter(bbev));
        startNewAnimator(animatorSet);
        mCollapseToDragAnimator = dragStartAnim;
    }

    /** Returns true if drag transition animation is still playing. */
    public boolean isDragStartAnimating() {
        return mCollapseToDragAnimator != null && mCollapseToDragAnimator.isRunning();
    }

    /** Updates the position of the dragged expanded view. */
    public void updateDragEndPosition(float x, float y) {
        if (mCollapseToDragAnimator != null) {
            mCollapseToDragAnimator.updateEndPosition(x, y);
        } else {
            final BubbleBarExpandedView expandedView = getExpandedView();
            if (expandedView != null) {
                expandedView.setTranslationX(x);
                expandedView.setTranslationY(y);
            }
        }
    }

    /**
     * Animates dismissal of currently expanded bubble
     *
     * @param endRunnable a runnable to run at the end of the animation (even if the animation is
     *                    canceled)
     */
    public void animateDismiss(Runnable endRunnable) {
        BubbleLog.d("BBAnimationHelper.animateDismiss()");
        final BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            BubbleLog.e("Trying to animate dismiss without a bubble");
            return;
        }

        int[] location = bbev.getLocationOnScreen();
        int diffFromBottom = mPositioner.getScreenRect().bottom - location[1];
        final String key = mExpandedBubble != null ? mExpandedBubble.getKey() : "null";

        ObjectAnimator animator = ObjectAnimator.ofFloat(
                bbev, TRANSLATION_Y, bbev.getTranslationY() + (diffFromBottom * 2));
        animator.setDuration(EXPANDED_VIEW_DISMISS_DURATION);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                BubbleLog.d("BubbleBarAnimationHelper#animateDismiss(): onAnimationEnd key=%s",
                        key);
                if (endRunnable != null) {
                    endRunnable.run();
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                BubbleLog.d("BubbleBarAnimationHelper#animateDismiss(): onAnimationCancel key=%s",
                        key);
            }
        });
        startNewAnimator(animator);
    }

    /**
     * Animate current expanded bubble back to its rest position
     */
    public void animateToRestPosition() {
        ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BBAnimationHelper.animateToRestPosition()");
        BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            Log.w(TAG, "Trying to animate expanded view to rest position without a bubble");
            return;
        }
        final boolean isOverflow = mExpandedBubble.getKey().equals(BubbleOverflow.KEY);
        final Rect rect = new Rect();
        mPositioner.getBubbleBarExpandedViewBounds(mPositioner.isBubbleBarOnLeft(),
                isOverflow, rect);

        AnimatorSet contentAnim = new AnimatorSet();
        AnimatorSet.Builder builder = contentAnim.play(ObjectAnimator.ofFloat(bbev, X, rect.left))
                .with(ObjectAnimator.ofFloat(bbev, Y, rect.top))
                .with(ObjectAnimator.ofFloat(bbev, SCALE_X, 1f))
                .with(ObjectAnimator.ofFloat(bbev, SCALE_Y, 1f))
                .with(ObjectAnimator.ofFloat(bbev, CORNER_RADIUS, bbev.getRestingCornerRadius()));
        if (Flags.enableBubbleSwipeDownToCollapse() && bbev.getSwipeDownClip() != 0) {
            builder.with(ObjectAnimator.ofInt(bbev, SWIPE_DOWN_CLIP, 0));
        }
        contentAnim.setDuration(EXPANDED_VIEW_ANIMATE_TO_REST_DURATION).setInterpolator(EMPHASIZED);

        ObjectAnimator handleAlphaAnim = ObjectAnimator.ofFloat(bbev.getHandleView(), ALPHA, 1f)
                .setDuration(HANDLE_ALPHA_ANIMATION_DURATION);

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(contentAnim, handleAlphaAnim);
        animatorSet.addListener(new DragAnimatorListenerAdapter(bbev) {
            @Override
            public void onAnimationEnd(Animator animation) {
                super.onAnimationEnd(animation);
                bbev.resetPivot();
                bbev.setDragging(false);
                updateExpandedView(bbev);
            }
        });
        startNewAnimator(animatorSet);
    }

    /** Animates the expanded view restoration after a cancelled swipe down gesture. */
    public void animateSwipeDownRestoration(BubbleBarExpandedView bbev, float targetTranslationY) {
        float startTranslationY = bbev.getTranslationY();
        ValueAnimator animator = ValueAnimator.ofFloat(startTranslationY, targetTranslationY);
        animator.setInterpolator(EMPHASIZED);
        animator.setDuration(EXPANDED_VIEW_ANIMATE_TO_REST_DURATION);
        animator.addUpdateListener(
                animation -> {
                    float translationY = (float) animation.getAnimatedValue();
                    float swipeDownClip = translationY - targetTranslationY;
                    bbev.setTranslationY(translationY);
                    bbev.setSwipeDownClip((int) swipeDownClip);
                });
        startNewAnimator(animator);
    }

    /**
     * Animates currently expanded bubble into the given {@link MagneticTarget}.
     *
     * @param target magnetic target to snap to
     * @param endRunnable a runnable to run at the end of the animation (even if the animation is
     *                    canceled)
     */
    public void animateIntoTarget(MagneticTarget target, @Nullable Runnable endRunnable) {
        BubbleLog.d("BBAnimationHelper.animateIntoTarget()");
        BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            Log.w(TAG, "Trying to snap the expanded view to target without a bubble");
            return;
        }

        setDragPivot(bbev);

        // When the view animates into the target, it is scaled down with the pivot at center top.
        // Find the point on the view that would be the center of the view at its final scale.
        // Once we know that, we can calculate x and y distance from the center of the target view
        // and use that for the translation animation to ensure that the view at final scale is
        // placed at the center of the target.

        // Set mTmpLocation to the current location of the view on the screen, taking into account
        // any scale applied.
        bbev.getLocationOnScreen(mTmpLocation);
        // Since pivotX is at the center of the x-axis, even at final scale, center of the view on
        // x-axis will be the same as the center of the view at current size.
        // Get scaled width of the view and adjust mTmpLocation so that point on x-axis is at the
        // center of the view at its current size.
        float currentWidth = bbev.getWidth() * bbev.getScaleX();
        mTmpLocation[0] += (int) (currentWidth / 2f);
        // Since pivotY is at the top of the view, at final scale, top coordinate of the view
        // remains the same.
        // Get height of the view at final scale and adjust mTmpLocation so that point on y-axis is
        // moved down by half of the height at final scale.
        float targetHeight = bbev.getHeight() * EXPANDED_VIEW_IN_TARGET_SCALE;
        mTmpLocation[1] += (int) (targetHeight / 2f);
        // mTmpLocation is now set to the point on the view that will be the center of the view once
        // scale is applied.

        // Calculate the difference between the target's center coordinates and mTmpLocation
        float xDiff = target.getCenterOnScreen().x - mTmpLocation[0];
        float yDiff = target.getCenterOnScreen().y - mTmpLocation[1];

        // Corner radius gets scaled, apply the reverse scale to ensure we have the desired radius
        final float cornerRadius = bbev.getDraggedCornerRadius() / EXPANDED_VIEW_IN_TARGET_SCALE;

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(
                // Move expanded view to the center of dismiss view
                ObjectAnimator.ofFloat(bbev, TRANSLATION_X, bbev.getTranslationX() + xDiff),
                ObjectAnimator.ofFloat(bbev, TRANSLATION_Y, bbev.getTranslationY() + yDiff),
                // Scale expanded view down
                ObjectAnimator.ofFloat(bbev, SCALE_X, EXPANDED_VIEW_IN_TARGET_SCALE),
                ObjectAnimator.ofFloat(bbev, SCALE_Y, EXPANDED_VIEW_IN_TARGET_SCALE),
                // Update corner radius for expanded view
                ObjectAnimator.ofFloat(bbev, CORNER_RADIUS, cornerRadius),
                // Scale dismiss view up
                ObjectAnimator.ofFloat(target.getTargetView(), SCALE_X, DISMISS_VIEW_SCALE),
                ObjectAnimator.ofFloat(target.getTargetView(), SCALE_Y, DISMISS_VIEW_SCALE)
        );
        animatorSet.setDuration(EXPANDED_VIEW_SNAP_TO_DISMISS_DURATION).setInterpolator(
                EMPHASIZED_DECELERATE);
        animatorSet.addListener(new DragAnimatorListenerAdapter(bbev) {
            @Override
            public void onAnimationEnd(Animator animation) {
                ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                        "BBAnimationHelper.animateIntoTarget(): finished");
                super.onAnimationEnd(animation);
                if (endRunnable != null) {
                    endRunnable.run();
                }
            }
        });
        startNewAnimator(animatorSet);
    }

    /**
     * Animate currently expanded view when it is released from dismiss view
     */
    public void animateUnstuckFromDismissView(MagneticTarget target) {
        BubbleLog.d("BBAnimationHelper.animateUnstuckFromDismissView()");
        BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            Log.w(TAG, "Trying to unsnap the expanded view from dismiss without a bubble");
            return;
        }
        setDragPivot(bbev);
        // Corner radius gets scaled, apply the reverse scale to ensure we have the desired radius
        final float cornerRadius = bbev.getDraggedCornerRadius() / EXPANDED_VIEW_DRAG_SCALE;
        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(
                ObjectAnimator.ofFloat(bbev, SCALE_X, EXPANDED_VIEW_DRAG_SCALE),
                ObjectAnimator.ofFloat(bbev, SCALE_Y, EXPANDED_VIEW_DRAG_SCALE),
                ObjectAnimator.ofFloat(bbev, CORNER_RADIUS, cornerRadius),
                ObjectAnimator.ofFloat(target.getTargetView(), SCALE_X, 1f),
                ObjectAnimator.ofFloat(target.getTargetView(), SCALE_Y, 1f)
        );
        animatorSet.setDuration(EXPANDED_VIEW_SNAP_TO_DISMISS_DURATION).setInterpolator(
                EMPHASIZED_DECELERATE);
        animatorSet.addListener(new DragAnimatorListenerAdapter(bbev));
        startNewAnimator(animatorSet);
    }

    /**
     * Animates converting of a non-bubble task into an expanded bubble view.
     *
     * @param endRunnable a runnable to run at the end of the animation (even if the animation is
     *                    canceled)
     */
    public void animateConvert(BubbleViewProvider expandedBubble,
            @NonNull SurfaceControl.Transaction startT,
            @NonNull Rect origBounds,
            float origScale,
            @NonNull SurfaceControl snapshot,
            @NonNull SurfaceControl taskLeash,
            @Nullable Runnable endRunnable) {
        ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BBAnimationHelper.animateConvert()");
        mExpandedBubble = expandedBubble;
        final BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            return;
        }

        bbev.setTaskViewAlpha(1f);
        TaskView taskView = ((Bubble) mExpandedBubble).getTaskView();
        SurfaceControl tvSf = taskView.getSurfaceControl();

        final boolean isOverflow = mExpandedBubble.getKey().equals(BubbleOverflow.KEY);
        final Rect restBounds = new Rect();
        mPositioner.getBubbleBarExpandedViewBounds(mPositioner.isBubbleBarOnLeft(),
                isOverflow, restBounds);

        Rect startBounds = new Rect(origBounds.left - restBounds.left,
                origBounds.top - restBounds.top,
                origBounds.right - restBounds.left,
                origBounds.bottom - restBounds.top);
        Rect endBounds = new Rect(0, 0, restBounds.width(), restBounds.height());
        final SizeChangeAnimation sca = new SizeChangeAnimation(startBounds, endBounds,
                origScale, /* scaleFactor= */ 1f);

        Consumer<Animator> onFinish = va -> {
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BBAnimationHelper.animateConvert(): finished");
            updateExpandedView(bbev);
            snapshot.release();
            bbev.setSurfaceZOrderedOnTop(false);
            bbev.setAnimating(false);
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                t.setWindowCrop(tvSf, taskView.getWidth(), taskView.getHeight());
                t.setCornerRadius(tvSf, bbev.getCornerRadius());
                t.apply();
            }
            if (endRunnable != null) {
                endRunnable.run();
            }
        };

        final Animator a;
        if (Flags.bubblesAnimateSnapshotManually()) {
            // we don't pass the snapshot into the SizeChangeAnimation to avoid reparenting it under
            // the task leash. the task leash is within the Bubbles window which could still be
            // hidden when this animation starts, which causes a flicker. instead, we let the
            // SizeChangeAnimation animate the expanded view, and we hook into the same animation to
            // animate the snapshot manually
            sca.initialize(bbev, taskLeash, /* snapshot= */ null, startT);
            ValueAnimator va = sca.buildViewAnimator(bbev, tvSf, /* snapshot= */ null, onFinish);

            final float endScaleX = (float) restBounds.width() / origBounds.width();
            final float endScaleY = (float) restBounds.height() / origBounds.height();
            final SurfaceControl.Transaction tx = new SurfaceControl.Transaction();
            va.addUpdateListener(animation -> {
                float progress = animation.getAnimatedFraction();
                float left = origBounds.left + (restBounds.left - origBounds.left) * progress;
                float top = origBounds.top + (restBounds.top - origBounds.top) * progress;
                float scaleX = origScale + (endScaleX - origScale) * progress;
                float scaleY = origScale + (endScaleY - origScale) * progress;
                tx.setPosition(snapshot, left, top);
                tx.setScale(snapshot, scaleX, scaleY);
                tx.setAlpha(snapshot, 1f - progress);
                tx.setAlpha(taskLeash, progress);
                tx.apply();
                bbev.setTaskViewAlpha(progress);
            });
            va.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationCancel(Animator animation) {
                    tx.close();
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    tx.close();
                }
            });
            a = va;
        } else {
            sca.initialize(bbev, taskLeash, snapshot, startT);
            a = sca.buildViewAnimator(bbev, tvSf, snapshot, onFinish);
        }

        bbev.setSurfaceZOrderedOnTop(true);
        a.setDuration(EXPANDED_VIEW_ANIMATE_TO_REST_DURATION);
        a.setInterpolator(EMPHASIZED);
        if (Flags.enableBubbleTransitionPlanner()) {
            startNewAnimator(a);
        } else {
            a.start();
        }
    }

    /** Cancel current animations */
    public void cancelAnimations() {
        ProtoLog.d(
                WM_SHELL_BUBBLES_NOISY,
                "BBAnimationHelper.cancelAnimations(): hasRunningAnimator=%b",
                (mRunningAnimator != null && mRunningAnimator.isRunning()));
        PhysicsAnimator.getInstance(mExpandedViewContainerMatrix).cancel();
        if (mRunningAnimator != null) {
            if (mRunningAnimator.isRunning()) {
                mRunningAnimator.cancel();
            }
            mRunningAnimator = null;
            mCollapseToDragAnimator = null;
        }
        cancelPendingAnimation();
    }

    /** Cancel current animations and return window state */
    @Nullable
    public WindowAnimationState cancelAnimationsAndReturnState() {
        if (!Flags.enableBubbleTransitionPlanner()) {
            throw new IllegalStateException(
                    "cancelAnimationsAndReturnState() should not be called if guarding flag is"
                        + " disabled");
        }
        ProtoLog.d(
                WM_SHELL_BUBBLES,
                "BBAnimationHelper.cancelAnimationsAndReturnState(): hasRunningAnimator=%b",
                (mRunningAnimator != null && mRunningAnimator.isRunning()));
        WindowAnimationState state = null;
        BubbleBarExpandedView bbev = getExpandedView();
        if (bbev != null
                && ((mRunningAnimator != null && mRunningAnimator.isRunning())
                        || PhysicsAnimator.getInstance(mExpandedViewContainerMatrix).isRunning())) {
            state = new WindowAnimationState();
            state.scale = bbev.getScaleX();
            state.bounds =
                    new RectF(bbev.getLeft(), bbev.getTop(), bbev.getRight(), bbev.getBottom());
            state.timestamp = System.currentTimeMillis();
        }
        cancelAnimations();
        return state;
    }

    /** Handles IME position changes. */
    public void onImeTopChanged(int imeTop) {
        BubbleBarExpandedView bbev = getExpandedView();
        if (bbev == null) {
            Log.w(TAG, "Bubble bar expanded view was null when IME top changed");
            return;
        }
        bbev.updateImeBottomClip(imeTop);
    }

    /**
     * Cancels the pending animations. This also executes the endRunnable for the animation.
     * Canceling pending animations prevents out-of-order animation execution.
     */
    private void cancelPendingAnimation() {
        if (mExpandedViewWithPendingAnimation != null) {
            mExpandedViewWithPendingAnimation.cancelPendingAnimation();
            mExpandedViewWithPendingAnimation = null;
        }
    }

    private @Nullable BubbleBarExpandedView getExpandedView() {
        BubbleViewProvider bubble = mExpandedBubble;
        if (bubble != null) {
            return bubble.getBubbleBarExpandedView();
        }
        return null;
    }

    @VisibleForTesting
    BubbleBarExpandedView getExpandedViewWithPendingAnimation() {
        return mExpandedViewWithPendingAnimation;
    }

    private void updateExpandedView(BubbleBarExpandedView bbev) {
        if (bbev == null) {
            Log.w(TAG, "Trying to update the expanded view without a bubble");
            return;
        }
        final boolean isOverflow = mExpandedBubble.getKey().equals(BubbleOverflow.KEY);
        final Rect rect = new Rect();
        mPositioner.getBubbleBarExpandedViewBounds(mPositioner.isBubbleBarOnLeft(),
                isOverflow, rect);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bbev.getLayoutParams();
        lp.width = rect.width();
        lp.height = rect.height();
        bbev.setLayoutParams(lp);
        bbev.setX(rect.left);
        bbev.setY(rect.top);
        bbev.setScaleX(1f);
        bbev.setScaleY(1f);
        bbev.maybeShowOverflow();
        BubbleLog.d(
                "BubbleBarAnimationHelper.updateExpandedView() bubble=%s targetBounds=%s"
                        + " restingRadius=%f currentRadius=%f",
                mExpandedBubble.getKey(),
                rect,
                bbev.getRestingCornerRadius(),
                bbev.getCornerRadius());
    }

    private void startNewAnimator(Animator animator) {
        cancelAnimations();
        mRunningAnimator = animator;
        animator.start();
    }

    /**
     * Animate the alpha of the expanded view between visible (1) and invisible (0).
     * {@link BubbleBarExpandedView} requires
     * {@link com.android.wm.shell.bubbles.BubbleExpandedView#setSurfaceZOrderedOnTop(boolean)} to
     * be called before alpha can be applied.
     * Only supports alpha of 1 or 0. Otherwise we can't reset surface z-order at the end.
     */
    private Animator createAlphaAnimator(BubbleBarExpandedView bubbleBarExpandedView,
            boolean visible) {
        float startAlpha = visible ? 0f : 1f;
        float endAlpha = visible ? 1f : 0f;
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(bubbleBarExpandedView, TASK_VIEW_ALPHA,
                endAlpha);
        alphaAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                // Move task view to the top of the window so alpha can be applied to it
                bubbleBarExpandedView.setSurfaceZOrderedOnTop(true);
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                bubbleBarExpandedView.setContentVisibility(visible);
                if (!visible) {
                    // Hide the expanded view before we reset the z-ordering
                    bubbleBarExpandedView.setVisibility(INVISIBLE);
                }
                bubbleBarExpandedView.setSurfaceZOrderedOnTop(false);
            }
        });

        bubbleBarExpandedView.getCaptionView().setAlpha(startAlpha);
        ObjectAnimator captionAlphaAnim = ObjectAnimator.ofFloat(
                bubbleBarExpandedView.getCaptionView(), ALPHA, endAlpha);

        AnimatorSet animator = new AnimatorSet();
        animator.playTogether(alphaAnim, captionAlphaAnim);

        return animator;
    }

    private static void setDragPivot(BubbleBarExpandedView bbev) {
        bbev.setPivotX(bbev.getWidth() / 2f);
        bbev.setPivotY(0f);
    }

    private static void setPivotToCenter(BubbleBarExpandedView bbev) {
        bbev.setPivotX(bbev.getWidth() / 2f);
        bbev.setPivotY(bbev.getHeight() / 2f);
    }

    /**
     * Handles the transition animation when a vertical drag exceeds the threshold. It restores the
     * expanded view's height by removing swipe-down clipping and animates the view toward the
     * user's gesture. The target position can be updated dynamically via {@link
     * #updateEndPosition(float, float)}.
     */
    private static class CollapseToDragAnimator extends ValueAnimator {
        private final BubbleBarExpandedView mBbev;
        private final float mInitialTx;
        private final float mInitialTy;
        private final int mInitialClip;
        private float mEndTx;
        private float mEndTy;

        CollapseToDragAnimator(BubbleBarExpandedView bbev, float endTx, float endTy) {
            mBbev = bbev;
            mInitialTx = bbev.getTranslationX();
            mInitialTy = bbev.getTranslationY();
            mInitialClip = bbev.getSwipeDownClip();
            mEndTx = endTx;
            mEndTy = endTy;

            setFloatValues(0f, 1f);
            addUpdateListener(
                    animation -> {
                        float fraction = animation.getAnimatedFraction();
                        float currentTx = mInitialTx + (mEndTx - mInitialTx) * fraction;
                        float currentTy = mInitialTy + (mEndTy - mInitialTy) * fraction;
                        mBbev.setTranslationX(currentTx);
                        mBbev.setTranslationY(currentTy);

                        int currentClip = (int) (mInitialClip * (1f - fraction));
                        mBbev.setSwipeDownClip(currentClip);
                    });
        }

        void updateEndPosition(float dx, float dy) {
            mEndTx = dx;
            mEndTy = dy;
        }
    }

    private class DragAnimatorListenerAdapter extends AnimatorListenerAdapter {

        private final BubbleBarExpandedView mBubbleBarExpandedView;

        DragAnimatorListenerAdapter(BubbleBarExpandedView bbev) {
            mBubbleBarExpandedView = bbev;
        }

        @Override
        public void onAnimationStart(Animator animation) {
            mBubbleBarExpandedView.setAnimating(true);
        }
        @Override
        public void onAnimationEnd(Animator animation) {
            mBubbleBarExpandedView.setAnimating(false);
            mCollapseToDragAnimator = null;
        }
    }
}
