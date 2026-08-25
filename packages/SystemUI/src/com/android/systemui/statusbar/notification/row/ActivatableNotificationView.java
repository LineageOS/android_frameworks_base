/*
 * Copyright (C) 2014 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row;

import static com.android.systemui.Flags.notificationBackgroundTintOptimization;
import static com.android.systemui.shared.system.BlurUtils.isLockscreenBlurForNotificationsEnabled;
import static com.android.systemui.statusbar.notification.row.ExpandableView.ClipSide.BOTTOM;
import static com.android.systemui.statusbar.notification.row.ExpandableView.ClipSide.TOP;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.util.AttributeSet;
import android.util.IndentingPrintWriter;
import android.util.MathUtils;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;

import androidx.annotation.VisibleForTesting;

import com.android.app.animation.Interpolators;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.jank.InteractionJankMonitor.Configuration;
import com.android.systemui.Gefingerpoken;
import com.android.systemui.common.shared.colors.SurfaceEffectColors;
import com.android.systemui.dump.util.DumpUtilsKt;
import com.android.systemui.res.R;
import com.android.systemui.shade.TouchLogger;
import com.android.systemui.statusbar.NotificationShelf;
import com.android.systemui.statusbar.notification.FakeShadowView;
import com.android.systemui.statusbar.notification.NotificationUtils;
import com.android.systemui.statusbar.notification.SourceType;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout;
import com.android.systemui.statusbar.notification.stack.StackStateAnimator;

import java.io.PrintWriter;
import java.util.HashSet;
import java.util.Set;

/**
 * Base class for both {@link ExpandableNotificationRow} and {@link NotificationShelf}
 * to implement dimming/activating on Keyguard for the double-tap gesture
 */
public abstract class ActivatableNotificationView extends ExpandableOutlineView {

    /**
     * A sentinel value when no color should be used. Can be used with {@link #setTintColor(int)}
     * or {@link #setOverrideTintColor(int, float)}.
     */
    protected static final int NO_COLOR = 0;
    /**
     * The content of the view should start showing at animation progress value of
     * #ALPHA_APPEAR_START_FRACTION.
     */

    private static final float ALPHA_APPEAR_START_FRACTION = .55f;
    /**
     * The content should show fully with progress at #ALPHA_APPEAR_END_FRACTION
     * The start of the animation is at #ALPHA_APPEAR_START_FRACTION
     */
    private static final float ALPHA_APPEAR_END_FRACTION = 1;
    private final Set<SourceType> mOnDetachResetRoundness = new HashSet<>();
    private int mTintedRippleColor;
    private int mNormalRippleColor;
    private Gefingerpoken mTouchHandler;

    int mBgTint = NO_COLOR;

    /**
     * Flag to indicate that the notification has been touched once and the second touch will
     * click it.
     */
    private boolean mActivated;

    private Interpolator mCurrentAppearInterpolator;
    protected NotificationBackgroundView mBackgroundNormal;
    private float mAnimationTranslationY;
    private boolean mDrawingAppearAnimation;
    private ValueAnimator mAppearAnimator;
    private Choreographer.FrameCallback mAppearFrameCallback;
    private ValueAnimator mBackgroundColorAnimator;
    private float mAppearAnimationFraction = -1.0f;
    private long mAppearAnimationTimeMs = 0L;
    private float mAppearAnimationTranslation;
    protected int mNormalColor;
    protected int mOpaqueColor;
    private long mLastActionUpTimeNs;

    private float mNormalBackgroundVisibilityAmount;
    private FakeShadowView mFakeShadow;
    private int mCurrentBackgroundTint;
    private int mTargetTint;
    private int mStartTint;
    private int mOverrideTint;
    private float mOverrideAmount;
    private boolean mShadowHidden;
    private boolean mIsHeadsUpAnimation;
    private boolean mIsHeadsUpCycling;
    /* In order to track headsup longpress coordindate. */
    protected Point mTargetPoint;
    private boolean mDismissed;
    private boolean mRefocusOnDismiss;
    /**
     * Whether the notification is on the keyguard. This is used to disable the transparent
     * background, and the {@link ExpandableNotificationRow} additionally uses this to disable
     * expansion.
     */
    protected boolean mOnKeyguard;
    /**
     * Dispatching visibility changes prevents blur lingering by ensuring:
     * 1. Children properly hide blurs when NSSL temporarily hides during transitions.
     * 2. Blur drawables don't render with incorrect alpha on their first visible frame.
     */
    private boolean mIsStackLayoutVisible;
    protected boolean mIsBlurSupported;

    public ActivatableNotificationView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(false);
        setClipToPadding(false);
        updateColors();
    }

    /**
     * @return Fraction of ongoing appear animation.
     */
    public float getAppearAnimationFraction() {
        return mAppearAnimationFraction;
    }

    /**
     * @return The appear animation playback time in milliseconds.
     */
    public long getAppearAnimationTimeMs() {
        return mAppearAnimationTimeMs;
    }

    @VisibleForTesting
    public void setAppearAnimationFraction(float fraction) {
        mAppearAnimationFraction = fraction;
    }

    protected void updateColors() {
        mNormalColor = SurfaceEffectColors.surfaceEffect1(getContext());
        mOpaqueColor = mContext.getColor(
                com.android.internal.R.color.materialColorSurfaceContainer);
        mTintedRippleColor = mContext.getColor(
                R.color.notification_ripple_tinted_color);
        mNormalRippleColor = mContext.getColor(
                R.color.notification_ripple_untinted_color);
        // Reset background color tint and override tint, as they are from an old theme
        mBgTint = NO_COLOR;
        mOverrideTint = NO_COLOR;
        mOverrideAmount = 0.0f;
    }

    /**
     * Reload background colors from resources and invalidate views.
     */
    public void updateBackgroundColors() {
        updateColors();
        initBackground();
        updateBackgroundTint();
    }

    protected int getNormalBgColor() {
        return mNormalColor;
    }

    /**
     * @param width The actual width to apply to the background view.
     */
    public void setBackgroundWidth(int width) {
        if (mBackgroundNormal == null) {
            return;
        }
        mBackgroundNormal.setActualWidth(width);
    }

    @VisibleForTesting
    public void setCurrentAppearInterpolator(Interpolator interpolator) {
        mCurrentAppearInterpolator = interpolator;
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        mBackgroundNormal = findViewById(R.id.backgroundNormal);
        mFakeShadow = findViewById(R.id.fake_shadow);
        mShadowHidden = mFakeShadow.getVisibility() != VISIBLE;
        initBackground();
        updateBackgroundTint();
        updateOutlineAlpha();
    }

    /**
     * Sets the custom background on {@link #mBackgroundNormal}
     * This method can also be used to reload the backgrounds on both of those views, which can
     * be useful in a configuration change.
     */
    protected void initBackground() {
        mBackgroundNormal.setCustomBackground(R.drawable.notification_material_bg);
    }

    protected boolean hideBackground() {
        return false;
    }

    protected void updateBackground() {
        mBackgroundNormal.setVisibility(hideBackground() ? INVISIBLE : VISIBLE);
    }


    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (mTouchHandler != null && mTouchHandler.onInterceptTouchEvent(ev)) {
            return true;
        }
        return super.onInterceptTouchEvent(ev);
    }

    /** Sets the last action up time this view was touched. */
    public void setLastActionUpTimeNs(long eventTimeNs) {
        mLastActionUpTimeNs = eventTimeNs;
    }

    /**
     * Returns the last action up time. The last time will also be cleared because the source of
     * action is not only from touch event. That prevents the caller from utilizing the time with
     * unrelated event. The time can be 0 if the event is unavailable.
     */
    public long getAndResetLastActionUpTimeNs() {
        long lastActionUpTimeNs = mLastActionUpTimeNs;
        mLastActionUpTimeNs = 0;
        return lastActionUpTimeNs;
    }

    protected boolean disallowSingleClick(MotionEvent ev) {
        return false;
    }

    /**
     * @return whether this view is interactive and can be double tapped
     */
    protected boolean isInteractive() {
        return true;
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        mBackgroundNormal.setState(getDrawableState());
    }

    private void updateOutlineAlpha() {
        float alpha = NotificationStackScrollLayout.BACKGROUND_ALPHA_DIMMED;
        alpha = (alpha + (1.0f - alpha) * mNormalBackgroundVisibilityAmount);
        setOutlineAlpha(alpha);
    }

    /**
     * Sets the tint color of the background
     */
    protected void setTintColor(int color) {
        setTintColor(color, false);
    }

    /**
     * Sets the tint color of the background
     */
    void setTintColor(int color, boolean animated) {
        if (color != mBgTint) {
            mBgTint = color;
            updateBackgroundTint(animated);
        }
    }

    /**
     * Set an override tint color that is used for the background.
     *
     * @param color the color that should be used to tint the background.
     *              This can be {@link #NO_COLOR} if the tint should be normally computed.
     * @param overrideAmount a value from 0 to 1 how much the override tint should be used. The
     *                       background color will then be the interpolation between this and the
     *                       regular background color, where 1 means the overrideTintColor is fully
     *                       used and the background color not at all.
     */
    public void setOverrideTintColor(int color, float overrideAmount) {
        mOverrideTint = color;
        mOverrideAmount = overrideAmount;
        int newColor = calculateBgColor();
        setBackgroundTintColor(newColor);
    }

    protected void updateBackgroundTint() {
        updateBackgroundTint(false /* animated */);
    }

    private void updateBackgroundTint(boolean animated) {
        if (mBackgroundColorAnimator != null) {
            mBackgroundColorAnimator.cancel();
        }
        int rippleColor = getRippleColor();
        mBackgroundNormal.setRippleColor(rippleColor);
        int color = calculateBgColor();
        if (!animated) {
            setBackgroundTintColor(color);
        } else if (color != mCurrentBackgroundTint) {
            mStartTint = mCurrentBackgroundTint;
            mTargetTint = color;
            mBackgroundColorAnimator = ValueAnimator.ofFloat(0.0f, 1.0f);
            mBackgroundColorAnimator.addUpdateListener(animation -> {
                int newColor = NotificationUtils.interpolateColors(mStartTint, mTargetTint,
                        animation.getAnimatedFraction());
                setBackgroundTintColor(newColor);
            });
            mBackgroundColorAnimator.setDuration(StackStateAnimator.ANIMATION_DURATION_STANDARD);
            mBackgroundColorAnimator.setInterpolator(Interpolators.LINEAR);
            mBackgroundColorAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    mBackgroundColorAnimator = null;
                }
            });
            mBackgroundColorAnimator.start();
        }
    }

    protected void setBackgroundTintColor(int color) {
        if (color != mCurrentBackgroundTint) {
            mCurrentBackgroundTint = color;
            if (notificationBackgroundTintOptimization() && color == mNormalColor) {
                // We don't need to tint a normal notification
                color = 0;
            }
            mBackgroundNormal.setTint(color);
        }
    }

    protected void updateBackgroundClipping() {
        mBackgroundNormal.setBottomAmountClips(!isChildInGroup());
    }

    public void setIsBlurSupported(boolean isBlurSupported) {
        boolean usedTransparentBackground = usesTransparentBackground();
        mIsBlurSupported = isBlurSupported;
        if (usedTransparentBackground != usesTransparentBackground()) {
            updateBackgroundTint();
            setShouldBlurBehind();
        }
    }

    protected void setShouldBlurBehind() {
        mBackgroundNormal.setShouldBlurBehind(shouldBlurBehind());
    }

    protected boolean usesTransparentBackground() {
        return mIsBlurSupported && (!mOnKeyguard || isLockscreenBlurForNotificationsEnabled());
    }

    protected boolean shouldBlurBehind() {
        return usesTransparentBackground() && mOnKeyguard && mIsStackLayoutVisible
                && !mDrawingAppearAnimation;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        setPivotX(getWidth() / 2);
    }

    @Override
    public void setActualHeight(int actualHeight, boolean notifyListeners) {
        super.setActualHeight(actualHeight, notifyListeners);
        setPivotY(actualHeight / 2);
        mBackgroundNormal.setActualHeight(actualHeight);
    }

    @Override
    public void setClipTopAmount(int clipTopAmount) {
        super.setClipTopAmount(clipTopAmount);
        mBackgroundNormal.setClipTopAmount(clipTopAmount);
    }

    @Override
    public void setClipBottomAmount(int clipBottomAmount) {
        super.setClipBottomAmount(clipBottomAmount);
        mBackgroundNormal.setClipBottomAmount(clipBottomAmount);
    }

    @Override
    public void setBottomOverlap(int bottomOverlap) {
        super.setBottomOverlap(bottomOverlap);
        mBackgroundNormal.setBottomOverlap(bottomOverlap);
    }

    @Override
    public void setTopOverlap(int topOverlap) {
        super.setTopOverlap(topOverlap);
        mBackgroundNormal.setTopOverlap(topOverlap);
    }

    @Override
    public boolean isBackgroundOpaque() {
        if (Color.alpha(mCurrentBackgroundTint) == 255) {
            return true;
        }
        return false;
    }

    @Override
    public long performRemoveAnimation(long duration, long delay, float translationDirection,
            boolean isHeadsUpAnimation, boolean isHeadsUpCycling, Runnable onStartedRunnable,
            Runnable onFinishedRunnable, AnimatorListenerAdapter animationListener,
            ClipSide clipSide) {
        enableAppearDrawing(true);
        mIsHeadsUpAnimation = isHeadsUpAnimation;
        mIsHeadsUpCycling = isHeadsUpCycling;
        if (mDrawingAppearAnimation) {
            startAppearAnimation(false /* isAppearing */, translationDirection,
                    delay, duration, onStartedRunnable, onFinishedRunnable, animationListener,
                    clipSide);
        } else {
            if (onStartedRunnable != null) {
                onStartedRunnable.run();
            }
            if (onFinishedRunnable != null) {
                onFinishedRunnable.run();
            }
        }
        return 0;
    }

    @Override
    public void performAddAnimation(long delay, long duration, boolean isHeadsUpAppear,
            boolean isHeadsUpCycling, Runnable onFinishRunnable) {
        enableAppearDrawing(true);
        mIsHeadsUpAnimation = isHeadsUpAppear;
        mIsHeadsUpCycling = isHeadsUpCycling;
        if (mDrawingAppearAnimation) {
            startAppearAnimation(true /* isAppearing */, isHeadsUpAppear ? 0.0f : -1.0f, delay,
                    duration, null, null, null, ClipSide.BOTTOM);
        }
    }

    private void startAppearAnimation(boolean isAppearing, float translationDirection, long delay,
            long duration, final Runnable onStartedRunnable, final Runnable onFinishedRunnable,
            AnimatorListenerAdapter animationListener, ClipSide clipSide) {
        mAnimationTranslationY = translationDirection * getActualHeight();
        cancelAppearAnimation();

        mCurrentAppearInterpolator = createAppearAnimationInterpolator(isAppearing);
        if (mAppearAnimationFraction == -1.0f) {
            // not initialized yet, we start anew
            if (isAppearing) {
                mAppearAnimationFraction = 0.0f;
                mAppearAnimationTranslation = mAnimationTranslationY;
            } else {
                mAppearAnimationFraction = 1.0f;
                mAppearAnimationTranslation = 0;
            }
        }

        float targetValue = isAppearing ? 1.0f : 0.0f;

        // For cycling out, we want the HUN to be clipped from the top.
        ClipSide notificationClipSide = clipSide;

        mAppearAnimator = ValueAnimator.ofFloat(mAppearAnimationFraction,
                targetValue);
        mAppearAnimator.setInterpolator(mCurrentAppearInterpolator);
        mAppearAnimator.setDuration(
                (long) (duration * Math.abs(mAppearAnimationFraction - targetValue)));
        mAppearAnimator.addUpdateListener(
                animation -> {
                    mAppearAnimationFraction = (float) animation.getAnimatedValue();
                    mAppearAnimationTimeMs = animation.getCurrentPlayTime();
                    updateAppearRect(notificationClipSide, getWidth(), getActualHeight());
                    updateAppearAnimationAlpha();
                    invalidate();
                });
        if (animationListener != null) {
            mAppearAnimator.addListener(animationListener);
        }
        // we need to apply the initial state already to avoid drawn frames in the wrong state
        updateAppearAnimationAlpha();
        updateAppearRect(notificationClipSide, getWidth(), getActualHeight());
        mAppearAnimator.addListener(
                new AnimatorListenerAdapter() {
                    private boolean mRunWithoutInterruptions;

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mAppearAnimationTimeMs = 0;
                        if (onFinishedRunnable != null) {
                            onFinishedRunnable.run();
                        }
                        if (mRunWithoutInterruptions) {
                            enableAppearDrawing(false);
                        }

                        // We need to reset the View state, even if the animation was cancelled
                        onAppearAnimationFinished(
                                isAppearing, /* cancelled= */ !mRunWithoutInterruptions);

                        if (mRunWithoutInterruptions) {
                            InteractionJankMonitor.getInstance().end(getCujType(isAppearing));
                        } else {
                            InteractionJankMonitor.getInstance().cancel(getCujType(isAppearing));
                        }
                    }

                    @Override
                    public void onAnimationStart(Animator animation) {
                        if (onStartedRunnable != null) {
                            onStartedRunnable.run();
                        }
                        onAppearAnimationStarted(isAppearing, notificationClipSide);
                        mRunWithoutInterruptions = true;
                        Configuration.Builder builder =
                                Configuration.Builder.withView(
                                        getCujType(isAppearing), ActivatableNotificationView.this);
                        InteractionJankMonitor.getInstance().begin(builder);
                    }

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        mRunWithoutInterruptions = false;
                    }
                });

        // Cache the original animator so we can check if the animation should be started in the
        // Choreographer callback. It's possible that the original animator (mAppearAnimator) is
        // replaced with a new value before the callback is called.
        ValueAnimator cachedAnimator = mAppearAnimator;
        // Even when delay=0, starting the animation on the next frame is necessary to avoid jank.
        // Not doing so will increase the chances our Animator will be forced to skip a value of
        // the animation's progression, causing stutter.
        mAppearFrameCallback =
                frameTimeNanos -> {
                    mAppearFrameCallback = null;
                    if (mAppearAnimator == cachedAnimator) {
                        mAppearAnimator.start();
                    } else {
                        onAppearAnimationSkipped(isAppearing);
                    }
                };
        Choreographer.getInstance().postFrameCallbackDelayed(mAppearFrameCallback, delay);
    }

    protected Interpolator createAppearAnimationInterpolator(boolean isAppearing) {
        return Interpolators.LINEAR;
    }

    @Override
    public int getBackgroundBottom() {
        int backgroundBottom = super.getBackgroundBottom();
        if (mDrawingAppearAnimation) {
            backgroundBottom += (int) mAppearAnimationTranslation;
        }
        return backgroundBottom;
    }

    private int getCujType(boolean isAppearing) {
        if (mIsHeadsUpAnimation) {
            return isAppearing
                    ? InteractionJankMonitor.CUJ_NOTIFICATION_HEADS_UP_APPEAR
                    : InteractionJankMonitor.CUJ_NOTIFICATION_HEADS_UP_DISAPPEAR;
        } else {
            return isAppearing
                    ? InteractionJankMonitor.CUJ_NOTIFICATION_ADD
                    : InteractionJankMonitor.CUJ_NOTIFICATION_REMOVE;
        }
    }

    protected void onAppearAnimationStarted(boolean isAppear, ClipSide clipSide) {}

    protected void onAppearAnimationSkipped(boolean isAppear) {
    }

    protected void onAppearAnimationFinished(boolean wasAppearing, boolean cancelled) {
    }

    private void cancelAppearAnimation() {
        if (mAppearFrameCallback != null) {
            Choreographer.getInstance().removeFrameCallback(mAppearFrameCallback);
            mAppearFrameCallback = null;
        }
        if (mAppearAnimator != null) {
            mAppearAnimator.cancel();
            mAppearAnimator = null;
        }
    }

    public void cancelAppearDrawing() {
        cancelAppearAnimation();
        enableAppearDrawing(false);
    }

    /**
     * Update the View's Rect clipping to fit the appear animation
     * @param clipSide Which side if view we want to clip from
     * @param fullWidth The width of the view.
     * @param fullHeight The actualHeight of the view.
     */
    @VisibleForTesting
    public void updateAppearRect(ClipSide clipSide, int fullWidth, int fullHeight) {
        float interpolatedFraction =
                mCurrentAppearInterpolator.getInterpolation(mAppearAnimationFraction);

        // mAppearAnimationTranslation is used in dispatchDraw to translate the canvas
        mAppearAnimationTranslation = (1.0f - interpolatedFraction) * mAnimationTranslationY;
        final float animatingHeight = fullHeight * interpolatedFraction;

        if (mTargetPoint != null) {
            setAppearRectToTargetPoint(mTargetPoint, fullWidth, fullHeight, mAnimationTranslationY);
        } else {
            setAppearRectToClipSide(clipSide, fullWidth, fullHeight, animatingHeight);
        }
    }

    private void setAppearRectToTargetPoint(
            Point targetPoint, int fullWidth, int fullHeight, float animationTranslationY) {
        float fraction = 1 - mAppearAnimationFraction;
        setOutlineRect(
                /* left= */ targetPoint.x * fraction,
                /* top= */ animationTranslationY
                        + (animationTranslationY - targetPoint.y) * fraction,
                /* right= */ fullWidth - (fullWidth - targetPoint.x) * fraction,
                /* bottom= */ fullHeight - (fullHeight - targetPoint.y) * fraction);
    }

    protected void setAppearRectToClipSide(
            ClipSide clipSide, int fullWidth, int fullHeight, float animatingHeight) {
        if (clipSide == TOP) {
            setOutlineRect(
                    /* left= */ 0,
                    /* top= */ fullHeight - animatingHeight,
                    /* right= */ fullWidth,
                    /* bottom= */ fullHeight);
        } else if (clipSide == BOTTOM) {
            setOutlineRect(
                    /* left= */ 0,
                    /* top= */ 0,
                    /* right= */ fullWidth,
                    /* bottom= */ animatingHeight);
        }
    }


    protected void updateAppearAnimationAlpha() {
        updateAppearAnimationContentAlpha(
                mAppearAnimationFraction,
                ALPHA_APPEAR_START_FRACTION,
                ALPHA_APPEAR_END_FRACTION,
                mCurrentAppearInterpolator
        );
    }

    /**
     * Update the alpha value of the content view during the appear animation. We suppose that the
     * content alpha changes from 0 to 1 during some part of the appear animation.
     * @param appearFraction the current appearFraction, should be in the range of [0, 1], where
     *                       1 represents fully appeared
     * @param startFraction the appear fraction when the content view should be
     *      *                    fully transparent
     * @param endFraction the appear fraction when the content view should be
     *                    fully in-transparent, should be greater or equals to startFraction
     * @param interpolator the interpolator to update the alpha
     */
    private void updateAppearAnimationContentAlpha(
            float appearFraction,
            float startFraction,
            float endFraction,
            Interpolator interpolator
    ) {
        float contentAlphaProgress = MathUtils.constrain(appearFraction, startFraction,
                endFraction);
        float range = endFraction - startFraction;
        float alpha = (contentAlphaProgress - startFraction) / range;
        setContentAlpha(interpolator.getInterpolation(alpha));
    }

    private void setContentAlpha(float contentAlpha) {
        setAlphaAndLayerType(getContentView(), contentAlpha);
        // After updating the current view, reset all views.
        if (contentAlpha == 1f) {
            resetAllContentAlphas();
        }
    }

    /**
     * Set a content view's alpha value and hardware layer type for fluent animations
     * @param contentView the view to set
     * @param alpha the alpha value to set
     */
    protected void setAlphaAndLayerType(View contentView, float alpha) {
        if (contentView.hasOverlappingRendering()) {
            int layerType = alpha == 0.0f || alpha == 1.0f ? LAYER_TYPE_NONE : LAYER_TYPE_HARDWARE;
            contentView.setLayerType(layerType, null);
        }
        contentView.setAlpha(alpha);
    }

    /**
     * If a subclass's {@link #getContentView()} returns different views depending on state,
     * this method is an opportunity to reset the alpha of ALL content views, not just the
     * current one, which may prevent a content view that is temporarily hidden from being reset.
     *
     * This should setAlpha(1.0f) and setLayerType(LAYER_TYPE_NONE) for all content views.
     */
    protected void resetAllContentAlphas() {}

    @Override
    public void applyRoundnessAndInvalidate() {
        applyBackgroundRoundness(getTopCornerRadius(), getBottomCornerRadius());
        super.applyRoundnessAndInvalidate();
    }

    private void applyBackgroundRoundness(float topRadius, float bottomRadius) {
        mBackgroundNormal.setRadius(topRadius, bottomRadius);
    }

    protected abstract View getContentView();

    public int calculateBgColor() {
        return calculateBgColor(true /* withTint */, true /* withOverRide */);
    }

    @Override
    protected boolean childNeedsClipping(View child) {
        if (child instanceof NotificationBackgroundView && isClippingNeeded()) {
            return true;
        }
        return super.childNeedsClipping(child);
    }

    /**
     * @param withTint should a possible tint be factored in?
     * @param withOverride should the value be interpolated with {@link #mOverrideTint}
     * @return the calculated background color
     */
    private int calculateBgColor(boolean withTint, boolean withOverride) {
        if (withOverride && mOverrideTint != NO_COLOR) {
            int defaultTint = calculateBgColor(withTint, false);
            return NotificationUtils.interpolateColors(defaultTint, mOverrideTint, mOverrideAmount);
        }
        if (withTint && mBgTint != NO_COLOR) {
            return mBgTint;
        } else {
            return usesTransparentBackground() ? mNormalColor : mOpaqueColor;
        }
    }

    private int getRippleColor() {
        if (mBgTint != 0) {
            return mTintedRippleColor;
        } else {
            return mNormalRippleColor;
        }
    }

    /**
     * When we draw the appear animation, we render the view in a bitmap and render this bitmap
     * as a shader of a rect. This call creates the Bitmap and switches the drawing mode,
     * such that the normal drawing of the views does not happen anymore.
     *
     * @param enable Should it be enabled.
     */
    private void enableAppearDrawing(boolean enable) {
        if (enable != mDrawingAppearAnimation) {
            mDrawingAppearAnimation = enable;
            setShouldBlurBehind();
            if (!enable) {
                setContentAlpha(1.0f);
                mAppearAnimationFraction = -1;
                setOutlineRect(null);
            }
            invalidate();
        }
    }

    public boolean isDrawingAppearAnimation() {
        return mDrawingAppearAnimation;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (mDrawingAppearAnimation) {
            canvas.save();
            canvas.translate(0, mAppearAnimationTranslation);
        }
        super.dispatchDraw(canvas);
        if (mDrawingAppearAnimation) {
            canvas.restore();
        }
    }

    @Override
    public void setFakeShadowIntensity(float shadowIntensity, float outlineAlpha, int shadowYEnd,
            int outlineTranslation) {
        boolean hiddenBefore = mShadowHidden;
        mShadowHidden = shadowIntensity == 0.0f;
        if (!mShadowHidden || !hiddenBefore) {
            mFakeShadow.setFakeShadowTranslationZ(shadowIntensity * (getTranslationZ()
                            + FakeShadowView.SHADOW_SIBLING_TRESHOLD), outlineAlpha, shadowYEnd,
                    outlineTranslation);
        }
    }

    public int getBackgroundColorWithoutTint() {
        return calculateBgColor(false /* withTint */, false /* withOverride */);
    }

    public int getCurrentBackgroundTint() {
        return mCurrentBackgroundTint;
    }

    public boolean isHeadsUp() {
        return false;
    }

    @Override
    public int getHeadsUpHeightWithoutHeader() {
        return getHeight();
    }

    /** Mark that this view has been dismissed. */
    public void dismiss(boolean refocusOnDismiss) {
        mDismissed = true;
        mRefocusOnDismiss = refocusOnDismiss;
    }

    /** Mark that this view is no longer dismissed. */
    public void unDismiss() {
        mDismissed = false;
    }

    /** Is this view marked as dismissed? */
    public boolean isDismissed() {
        return mDismissed;
    }

    /** Should a re-focus occur upon dismissing this view? */
    public boolean shouldRefocusOnDismiss() {
        return mRefocusOnDismiss || isAccessibilityFocused();
    }

    public void setTouchHandler(Gefingerpoken touchHandler) {
        mTouchHandler = touchHandler;
    }

    /**
     * Sets whether this view is on the keyguard.
     * Subclass implementations must set {@link #mOnKeyguard} to the given value.
     * @see #isOnKeyguard()
     */
    public void setOnKeyguard(boolean onKeyguard) {
        if (mOnKeyguard == onKeyguard) {
            return;
        }
        mOnKeyguard = onKeyguard;
        updateBackgroundTint();
        setShouldBlurBehind();
    }

    /**
     * Whether this row is displayed over the unoccluded lockscreen. Returns false on the
     * locked shade.
     */
    public boolean isOnKeyguard() {
        return mOnKeyguard;
    }

    /**
     * Set if NSSL is visible or not, so that the underlying blur drawable can update its
     * visibility.
     */
    public void setIsStackLayoutVisible(boolean isVisible) {
        if (!isLockscreenBlurForNotificationsEnabled() || mIsStackLayoutVisible == isVisible) {
            return;
        }

        mIsStackLayoutVisible = isVisible;
        setShouldBlurBehind();
    }

    /**
     * Returns whether the stack layout is visible or not.
     */
    public boolean isStackLayoutVisible() {
        return mIsStackLayoutVisible;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (!mOnDetachResetRoundness.isEmpty()) {
            for (SourceType sourceType : mOnDetachResetRoundness) {
                requestRoundnessReset(sourceType);
            }
            mOnDetachResetRoundness.clear();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        return TouchLogger.logDispatchTouch(
                getClass().getSimpleName(), ev, super.dispatchTouchEvent(ev));
    }

    /**
     * SourceType which should be reset when this View is detached
     * @param sourceType will be reset on View detached
     */
    public void addOnDetachResetRoundness(SourceType sourceType) {
        mOnDetachResetRoundness.add(sourceType);
    }

    @Override
    public void dump(PrintWriter pwOriginal, String[] args) {
        IndentingPrintWriter pw = DumpUtilsKt.asIndenting(pwOriginal);
        super.dump(pw, args);
        if (DUMP_VERBOSE) {
            DumpUtilsKt.withIncreasedIndent(pw, () -> {
                dumpBackgroundView(pw, args);
            });
        }
    }

    protected void dumpBackgroundView(IndentingPrintWriter pw, String[] args) {
        pw.println("Background View: " + mBackgroundNormal);
        if (DUMP_VERBOSE && mBackgroundNormal != null) {
            DumpUtilsKt.withIncreasedIndent(pw, () -> {
                mBackgroundNormal.dump(pw, args);
            });
        }
    }

    protected void dumpAppearAnimationProperties(IndentingPrintWriter pw, String[] args) {
        pw.print("AppearAnimation: ");
        pw.print("mDrawingAppearAnimation", mDrawingAppearAnimation);
        pw.print("mAppearAnimationFraction", mAppearAnimationFraction);
        pw.print("mIsHeadsUpAnimation", mIsHeadsUpAnimation);
        pw.print("mIsHeadsUpCycling", mIsHeadsUpCycling);
        pw.print("mTargetPoint", mTargetPoint);
        pw.println();
    }
}
