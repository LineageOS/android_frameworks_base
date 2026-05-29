/*
 * Copyright (C) 2021 The Android Open Source Project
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

import static com.android.launcher3.Flags.gesturePapercutsPart1;
import static com.android.server.wm.SurfaceAnimator.ANIMATION_TYPE_TOKEN_TRANSFORM;
import static com.android.window.flags.Flags.navbarRecentsHandleFade;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.proto.ProtoOutputStream;
import android.view.SurfaceControl;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.view.animation.Transformation;

import com.android.server.statusbar.StatusBarManagerInternal;

import java.io.PrintWriter;

/**
 * Controller to fade in and out  navigation bar during app transition when
 * config_attachNavBarToAppDuringTransition is true.
 */
class NavBarFadeAnimationController extends FadeAnimationController {
    private static final int FADE_IN_DURATION =
            gesturePapercutsPart1() && navbarRecentsHandleFade() ? 200 : 266;
    private static final int FADE_OUT_DURATION =
            gesturePapercutsPart1() && navbarRecentsHandleFade() ? 100 : 133;
    private static final Interpolator FADE_IN_INTERPOLATOR =
            gesturePapercutsPart1() && navbarRecentsHandleFade()
                    ? new PathInterpolator(0f, 0f, 1f, 1f)
                    : new PathInterpolator(0f, 0f, 0f, 1f);
    private static final Interpolator FADE_OUT_INTERPOLATOR =
            gesturePapercutsPart1() && navbarRecentsHandleFade()
                    ? new PathInterpolator(0f, 0f, 1f, 1f)
                    : new PathInterpolator(0.2f, 0f, 1f, 1f);

    private final WindowState mNavigationBar;
    @NonNull
    private final Animation mFadeInAnimation;
    @NonNull
    private final Animation mFadeOutAnimation;
    private SurfaceControl mFadeInParent;
    private SurfaceControl mFadeOutParent;
    private boolean mPlaySequentially = false;

    NavBarFadeAnimationController(@NonNull DisplayContent displayContent) {
        super(displayContent);
        mNavigationBar = displayContent.getDisplayPolicy().getNavigationBar();
        mFadeInAnimation = gesturePapercutsPart1() && navbarRecentsHandleFade()
                ? new AlphaAnimation(0.08f, 1f)
                : new AlphaAnimation(0f, 1f);
        mFadeInAnimation.setDuration(FADE_IN_DURATION);
        mFadeInAnimation.setInterpolator(FADE_IN_INTERPOLATOR);

        mFadeOutAnimation = gesturePapercutsPart1() && navbarRecentsHandleFade()
                ? new AlphaAnimation(1f, 0.08f)
                : new AlphaAnimation(1f, 0f);
        mFadeOutAnimation.setDuration(FADE_OUT_DURATION);
        mFadeOutAnimation.setInterpolator(FADE_OUT_INTERPOLATOR);
    }

    @NonNull
    @Override
    public Animation getFadeInAnimation() {
        return mFadeInAnimation;
    }

    @NonNull
    @Override
    public Animation getFadeOutAnimation() {
        return mFadeOutAnimation;
    }

    @NonNull
    @Override
    FadeAnimationAdapter createAdapter(@NonNull LocalAnimationAdapter.AnimationSpec animationSpec,
            boolean show, @NonNull WindowToken windowToken) {
        return new NavFadeAnimationAdapter(
                animationSpec, windowToken.getSurfaceAnimationRunner(), show, windowToken,
                show ? mFadeInParent : mFadeOutParent);
    }

    /**
     * Run the fade-in/out animation for the navigation bar.
     *
     * @param show true for fade-in, otherwise for fade-out.
     */
    public void fadeWindowToken(boolean show) {
        fadeWindowToken(show, null, null);
    }

    /**
     * Run the fade-in/out animation for the navigation bar.
     *
     * @param show           true for fade-in, otherwise for fade-out.
     * @param outTransaction an optional transaction to use for starting the animation.
     */
    public void fadeWindowToken(boolean show,
            @Nullable SurfaceControl.Transaction outTransaction) {
        fadeWindowToken(show, outTransaction, null);
    }

    /**
     * Run the fade-in/out animation for the navigation bar.
     *
     * @param show             true for fade-in, otherwise for fade-out.
     * @param outTransaction   an optional transaction to use for starting the animation.
     * @param finishedCallback the callback after the animation finished.
     */
    void fadeWindowToken(boolean show,
            @Nullable SurfaceControl.Transaction outTransaction,
            @Nullable SurfaceAnimator.OnAnimationFinishedCallback finishedCallback) {
        final AsyncRotationController controller =
                mDisplayContent.getAsyncRotationController();
        final Runnable fadeAnim;
        if (!(gesturePapercutsPart1() && navbarRecentsHandleFade())) {
            fadeAnim = () -> fadeWindowToken(show, mNavigationBar.mToken,
                    ANIMATION_TYPE_TOKEN_TRANSFORM);
        } else {
            fadeAnim = () -> {
                final WindowToken token = mNavigationBar.mToken;
                if (token == null || token.getParent() == null) {
                    return;
                }

                if (show && mPlaySequentially) {
                    // Reset translation when fading back in at the bottom.
                    mNavigationBar.setSurfaceTranslationY(0);
                }

                final Animation animation = show ? getFadeInAnimation() : getFadeOutAnimation();
                final LocalAnimationAdapter.AnimationSpec animationSpec =
                        createAnimationSpec(animation);
                final FadeAnimationAdapter animationAdapter =
                        createAdapter(animationSpec, show, token);

                final SurfaceControl.Transaction t;
                t = outTransaction != null ? outTransaction
                        : mDisplayContent.mWmService.mTransactionFactory.get();

                token.startAnimation(t, animationAdapter, show /* hidden */,
                        ANIMATION_TYPE_TOKEN_TRANSFORM, finishedCallback);

                if (outTransaction == null) {
                    t.apply();
                }
            };
        }

        if (controller == null) {
            fadeAnim.run();
        } else if (!controller.hasFadeOperation(mNavigationBar.mToken)) {
            // If fade rotation animation is running and the nav bar is not controlled by it:
            // - For fade-in animation, defer the animation until fade rotation animation finishes.
            // - For fade-out animation, just play the animation.
            if (show) {
                controller.setOnShowRunnable(fadeAnim);
            } else {
                fadeAnim.run();
            }
        }
    }

    private LocalAnimationAdapter.AnimationSpec createAnimationSpec(@NonNull Animation animation) {
        return new LocalAnimationAdapter.AnimationSpec() {

            final Transformation mTransformation = new Transformation();

            @Override
            public boolean getShowWallpaper() {
                return true;
            }

            @Override
            public long getDuration() {
                return animation.getDuration();
            }

            @Override
            public void apply(@NonNull SurfaceControl.Transaction t, @NonNull SurfaceControl leash,
                    long currentPlayTime) {
                mTransformation.clear();
                animation.getTransformation(currentPlayTime, mTransformation);
                float alpha = mTransformation.getAlpha();
                t.setAlpha(leash, alpha);
            }

            @Override
            public void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
                pw.print(prefix);
                pw.println(animation);
            }

            @Override
            public void dumpDebugInner(@NonNull ProtoOutputStream proto) {
            }
        };
    }

    void fadeOutAndInSequentially(long totalDuration, SurfaceControl fadeOutParent,
            SurfaceControl fadeInParent) {
        fadeOutAndInSequentially(null, totalDuration, fadeOutParent, fadeInParent);
    }

    void fadeOutAndInSequentially(@Nullable SurfaceControl.Transaction t, long totalDuration,
            SurfaceControl fadeOutParent, SurfaceControl fadeInParent) {
        mPlaySequentially = true;
        if (gesturePapercutsPart1() && navbarRecentsHandleFade()) {
            mFadeOutAnimation.setDuration(FADE_OUT_DURATION);
            mFadeInAnimation.setDuration(FADE_IN_DURATION);
        } else if (totalDuration > 0) {
            // The animation duration of each animation varies so we set the fade-out duration to
            // 1/3 of the total app transition duration and set the fade-in duration to 2/3 of it.
            final long fadeInDuration = totalDuration * 2L / 3L;
            mFadeOutAnimation.setDuration(totalDuration - fadeInDuration);
            mFadeInAnimation.setDuration(fadeInDuration);
        }
        mFadeOutParent = fadeOutParent;
        mFadeInParent = fadeInParent;

        if (!(gesturePapercutsPart1() && navbarRecentsHandleFade())) {
            fadeWindowToken(false, t);
        } else {
            // Phase 1: Start fade-out in the app window
            fadeWindowToken(false, t, (type, anim) -> {
                // Handoff Phase: Executed when fade-out reaches end (alpha 0)
                synchronized (mDisplayContent.mWmService.mGlobalLock) {
                    final WindowToken token = mNavigationBar.mToken;
                    if (token == null || token.getParent() == null) return;

                    final SurfaceControl.Transaction handoffTransaction =
                            token.getSyncTransaction();

                    // 1. Reparent back to navbar container
                    handoffTransaction.reparent(token.getSurfaceControl(), fadeInParent);
                    // 2. Reset translation
                    mNavigationBar.setSurfaceTranslationY(0);
                    // 3. Re-enable luma sampling after reparenting to the bottom
                    final StatusBarManagerInternal statusBar =
                            mDisplayContent.mWmService.mAtmService.getStatusBarManagerInternal();
                    if (statusBar != null) {
                        statusBar.setNavigationBarLumaSamplingEnabled(
                                mDisplayContent.getDisplayId(), true);
                    }
                    // 4. Start Fade-in
                    fadeWindowToken(true, handoffTransaction);
                }
            });
        }
    }

    /**
     * The animation adapter that is capable of playing fade-out and fade-in sequentially and
     * reparenting the navigation bar to a specified SurfaceControl when fade animation starts.
     */
    class NavFadeAnimationAdapter extends FadeAnimationAdapter {
        @Nullable
        private final SurfaceControl mParent;

        NavFadeAnimationAdapter(@NonNull AnimationSpec windowAnimationSpec,
                @NonNull SurfaceAnimationRunner surfaceAnimationRunner, boolean show,
                @NonNull WindowToken token, @Nullable SurfaceControl parent) {
            super(windowAnimationSpec, surfaceAnimationRunner, show, token);
            mParent = parent;
        }

        @Override
        public void startAnimation(@NonNull SurfaceControl animationLeash,
                @NonNull SurfaceControl.Transaction t, @SurfaceAnimator.AnimationType int type,
                @NonNull SurfaceAnimator.OnAnimationFinishedCallback finishCallback) {
            super.startAnimation(animationLeash, t, type, finishCallback);
            if (mParent != null && mParent.isValid()) {
                t.reparent(animationLeash, mParent);
                // Place the nav bar on top of anything else (e.g. ime and starting window) in the
                // parent.
                t.setLayer(animationLeash, Integer.MAX_VALUE);
            }
        }

        @Override
        public boolean shouldDeferAnimationFinish(@NonNull Runnable endDeferFinishCallback) {
            if (mPlaySequentially) {
                if (!mShow && !(gesturePapercutsPart1() && navbarRecentsHandleFade())) {
                    fadeWindowToken(true);
                }
                return false;
            } else {
                return super.shouldDeferAnimationFinish(endDeferFinishCallback);
            }
        }
    }
}
