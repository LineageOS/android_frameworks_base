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
 * limitations under the License.
 */

package com.android.server.am;

import static com.android.server.am.UserController.USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.multiuser.Flags;
import android.os.Handler;
import android.os.SystemProperties;
import android.os.Trace;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Slog;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import com.android.internal.R;
import com.android.internal.util.ObjectUtils;
import com.android.internal.util.UserIcons;
import com.android.server.UiThread;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dialog to show during the user switch. This dialog shows target user's name and their profile
 * picture with a circular spinner animation around it if the animations for this dialog are not
 * disabled. And covers the whole screen so that all the UI jank caused by the switch are hidden.
 */
class UserSwitchingDialog extends Dialog {
    private static final String TAG = "UserSwitchingDialog";
    private static final long TRACE_TAG = Trace.TRACE_TAG_ACTIVITY_MANAGER;

    // User switching doesn't happen that frequently, so it doesn't hurt to have it always on
    @SuppressWarnings("DebugTrue")
    protected static final boolean DEBUG = true;

    private static final long DIALOG_SHOW_HIDE_ANIMATION_DURATION_MS = 100;
    private volatile boolean mDisableAnimations;
    private final boolean mAnimateUserAvatarWithRotatingMotion;

    // Time to wait for the onAnimationEnd() callbacks before moving on
    private static final int ANIMATION_TIMEOUT_MS = 1000;
    private final Handler mHandler;

    protected final UserInfo mOldUser;
    protected final UserInfo mNewUser;
    @Nullable
    private final String mSwitchingFromUserMessage;
    @Nullable
    private final String mSwitchingToUserMessage;
    protected final Context mContext;
    private final int mTraceCookie;
    private final Boolean mIsLogout;
    private final Boolean mShowWallpaper;

    UserSwitchingDialog(Context context, UserInfo oldUser, UserInfo newUser, Handler handler,
            @Nullable String switchingFromUserMessage, @Nullable String switchingToUserMessage) {
        super(context, R.style.Theme_Material_NoActionBar_Fullscreen);

        mContext = context;
        mOldUser = oldUser;
        mNewUser = newUser;
        mHandler = handler;
        mSwitchingFromUserMessage = switchingFromUserMessage;
        mSwitchingToUserMessage = switchingToUserMessage;
        mDisableAnimations = SystemProperties.getBoolean(
                "debug.usercontroller.disable_user_switching_dialog_animations", false);
        mTraceCookie = UserHandle.MAX_SECONDARY_USER_ID * oldUser.id + newUser.id;

        mIsLogout =
                Flags.userSwitchingDialogSignoutMessage()
                        && UserManager.isHeadlessSystemUserMode()
                        && mNewUser.id == UserHandle.USER_SYSTEM
                        && mContext.getResources()
                                .getBoolean(R.bool.config_userSwitchingMustGoThroughLoginScreen);

        mAnimateUserAvatarWithRotatingMotion = mContext.getResources().getBoolean(
                com.android.internal.R.bool.config_animateUserAvatarDuringUserSwitch)
                && Flags.userSwitchingDialogAnimateUserAvatar();

        mShowWallpaper = getContext().getResources().getBoolean(
                com.android.internal.R.bool.config_showWallpaperDuringUserSwitch)
                && Flags.userSwitchingDialogShowWallpaper();

        inflateContent();
        configureWindow();
    }

    private void configureWindow() {
        final Window window = getWindow();
        final WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.privateFlags = WindowManager.LayoutParams.PRIVATE_FLAG_SYSTEM_ERROR |
                WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        attrs.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        if (mShowWallpaper) {
            // The wallpaper background is determined when the dialog is created. Postpone rotations
            // until after the dialog is dismissed.
            attrs.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED;
        }
        window.setAttributes(attrs);
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
        window.setDecorFitsSystemWindows(false);
    }

    void inflateContent() {
        setCancelable(false);
        setContentView(R.layout.user_switching_dialog);

        final View outerContainerView = findViewById(R.id.outer_container);
        if (mShowWallpaper && outerContainerView != null) {
            final int blurRadiusPx = getContext().getResources().getDimensionPixelSize(
                    R.dimen.user_switching_dialog_background_blur);
            new WallpaperBackgroundDecorator(getContext(), blurRadiusPx)
                    .attachToView(outerContainerView);
        }

        final TextView textView = findViewById(R.id.message);
        if (textView != null) {
            final String message = getTextMessage();
            textView.setAccessibilityPaneTitle(message);
            textView.setText(message);
        }

        final ImageView imageView = findViewById(R.id.icon);
        if (imageView != null) {
            if (mAnimateUserAvatarWithRotatingMotion) {
                replaceUserIconWithAnimated(imageView);
            } else {
                imageView.setImageBitmap(getUserIconRounded());
            }
        }

        final ImageView progressCircular = findViewById(R.id.progress_circular);
        if (progressCircular != null) {
            if (mDisableAnimations || mAnimateUserAvatarWithRotatingMotion) {
                progressCircular.setVisibility(View.GONE);
            } else {
                final TypedValue value = new TypedValue();
                getContext().getTheme().resolveAttribute(R.attr.colorAccentPrimary, value, true);
                progressCircular.setColorFilter(value.data);
            }
        }
    }

    private Bitmap getUserIconRaw() {
        final String iconPath = mIsLogout ? mOldUser.iconPath : mNewUser.iconPath;
        return ObjectUtils.getOrElse(BitmapFactory.decodeFile(iconPath),
                defaultUserIcon(mNewUser.id));
    }

    private Bitmap getUserIconRounded() {
        final Bitmap bmp = getUserIconRaw();
        final int w = bmp.getWidth();
        final int h = bmp.getHeight();
        final Bitmap bmpRounded = Bitmap.createBitmap(w, h, bmp.getConfig());
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(bmpRounded).drawRoundRect((new RectF(0, 0, w, h)), w / 2f, h / 2f, paint);
        return bmpRounded;
    }

    private Bitmap defaultUserIcon(@UserIdInt int userId) {
        final Resources res = getContext().getResources();
        final Drawable icon = UserIcons.getDefaultUserIcon(res, userId, /* light= */ false);
        return UserIcons.convertToBitmapAtUserIconSize(res, icon);
    }

    private String getTextMessage() {
        final Resources res = getContext().getResources();

        if (UserManager.isDeviceInDemoMode(mContext)) {
            return res.getString(mOldUser.isDemo()
                    ? R.string.demo_restarting_message
                    : R.string.demo_starting_message);
        }

        if (mSwitchingFromUserMessage != null || mSwitchingToUserMessage != null) {
            if (mSwitchingFromUserMessage != null && mSwitchingToUserMessage != null) {
                return mSwitchingFromUserMessage + " " + mSwitchingToUserMessage;
            }
            return Objects.requireNonNullElse(mSwitchingFromUserMessage, mSwitchingToUserMessage);
        }

        if (mIsLogout) {
            return res.getString(R.string.user_logging_out_message);
        }

        if (Flags.userSwitchingDialogGuestUserMessage() && mNewUser.isGuest()) {
            return res.getString(R.string.user_switching_message_guest_user);
        }

        if (Flags.userSwitchingDialogNewUserMessage() && !mNewUser.isInitialized()) {
            return res.getString(R.string.user_switching_message_new_user);
        }

        return res.getString(R.string.user_switching_message, mNewUser.name);
    }

    @Override
    public void show() {
        asyncTraceBegin("dialog", 0);
        super.show();
    }

    @Override
    public void dismiss() {
        super.dismiss();
        asyncTraceEnd("dialog", 0);
    }

    public void show(@NonNull Runnable onShown) {
        if (DEBUG) Slog.d(TAG, "show called");
        show();
        runMainAnimationLoop(/*isDismiss=*/false, () -> {
            animateUserAvatarAndProceed(onShown);
        });
    }

    public void dismiss(@Nullable Runnable onDismissed) {
        if (DEBUG) Slog.d(TAG, "dismiss called");
        if (onDismissed == null) {
            // no animation needed
            dismiss();
        } else {
            runMainAnimationLoop(/*isDismiss=*/true, () -> {
                dismiss();
                onDismissed.run();
            });
        }
    }

    private void runMainAnimationLoop(boolean isDismiss, Runnable onAnimationEnd) {
        final Animator dialogFadeAnimator = getFadeAnimation(isDismiss);
        if (mDisableAnimations || dialogFadeAnimator == null) {
            onAnimationEnd.run();
            return;
        }

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.play(dialogFadeAnimator);

        // Start the animation with timeout
        startAnimationWithTimeout(animatorSet, isDismiss, onAnimationEnd);
    }

    private void startAnimationWithTimeout(Animator animator, boolean isDismiss, Runnable onEnd) {
        // Start the animation with timeout
        final Runnable onAnimationEndWithTimeout = animationWithTimeout(
                isDismiss ? "dismiss" : "show", onEnd);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                onAnimationEndWithTimeout.run();
            }
        });
        animator.start();
    }

    private Animator getFadeAnimation(boolean isDismiss) {
        final View view = findViewById(R.id.outer_container);
        if (view == null) return null;
        final float startAlpha = isDismiss ? 1.0f : 0.0f;
        final float endAlpha = isDismiss ? 0.0f : 1.0f;
        ObjectAnimator uiFadeAnimator = ObjectAnimator.ofFloat(view, View.ALPHA,
                startAlpha, endAlpha);
        uiFadeAnimator.setDuration(DIALOG_SHOW_HIDE_ANIMATION_DURATION_MS);
        return uiFadeAnimator;
    }

    private void animateUserAvatarAndProceed(Runnable onAnimationEnd) {
        if (!mAnimateUserAvatarWithRotatingMotion) {
            // Fallback to legacy progress animation.
            asyncTraceBegin("avatarProgressCircle", 2);
            startProgressAnimation(() -> {
                asyncTraceEnd("avatarProgressCircle", 2);
                onAnimationEnd.run();
            });
            return;
        }

        // The rotating user avatar starts spinning when attached to the view. Continue.
        onAnimationEnd.run();
    }

    private void startProgressAnimation(Runnable onAnimationEnd) {
        final AnimatedVectorDrawable avd = getSpinnerAVD();
        if (mDisableAnimations || avd == null) {
            onAnimationEnd.run();
            return;
        }
        final Runnable onAnimationEndWithTimeout = animationWithTimeout("spinner", onAnimationEnd);
        avd.registerAnimationCallback(new Animatable2.AnimationCallback() {
            @Override
            public void onAnimationEnd(Drawable drawable) {
                onAnimationEndWithTimeout.run();
            }
        });
        avd.start();
    }

    private AnimatedVectorDrawable getSpinnerAVD() {
        final ImageView view = findViewById(R.id.progress_circular);
        if (view != null) {
            final Drawable drawable = view.getDrawable();
            if (drawable instanceof AnimatedVectorDrawable) {
                return (AnimatedVectorDrawable) drawable;
            }
        }
        return null;
    }

    private Runnable animationWithTimeout(String name, Runnable onAnimationEnd) {
        final AtomicBoolean isFirst = new AtomicBoolean(true);
        final Runnable onAnimationEndOrTimeout = () -> {
            if (isFirst.getAndSet(false)) {
                mHandler.removeMessages(USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG);
                onAnimationEnd.run();
            }
        };
        mHandler.postDelayed(() -> {
            Slog.w(TAG, name + " animation not completed in " + ANIMATION_TIMEOUT_MS + " ms");
            mDisableAnimations = true;
            if (mShowWallpaper) {
                // Hop to the UI thread to run the callbacks since they touch views. Gated behind
                // feature flag to verify the behavior for now.
                UiThread.getHandler().post(onAnimationEndOrTimeout);
            } else {
                // Previous behavior. Run the callback in this thread (activity manager).
                onAnimationEndOrTimeout.run();
            }
        }, USER_SWITCHING_DIALOG_ANIMATION_TIMEOUT_MSG, ANIMATION_TIMEOUT_MS);

        return onAnimationEndOrTimeout;
    }

    private void asyncTraceBegin(String subTag, int subCookie) {
        if (DEBUG) Slog.d(TAG, "asyncTraceBegin-" + subTag);
        Trace.asyncTraceBegin(TRACE_TAG, TAG + subTag, mTraceCookie + subCookie);
    }

    private void asyncTraceEnd(String subTag, int subCookie) {
        Trace.asyncTraceEnd(TRACE_TAG, TAG + subTag, mTraceCookie + subCookie);
        if (DEBUG) Slog.d(TAG, "asyncTraceEnd-" + subTag);
    }

    private void replaceUserIconWithAnimated(ImageView imageView) {
        ViewGroup parent = (ViewGroup) imageView.getParent();
        if (parent == null) {
            return;
        }
        int index = parent.indexOfChild(imageView);
        RotatingUserIconView iconView = new RotatingUserIconView(getContext());
        iconView.setAnimationsEnabled(!mDisableAnimations);
        iconView.setLayoutParams(imageView.getLayoutParams());
        iconView.setId(imageView.getId());
        iconView.setBitmap(getUserIconRaw());
        parent.removeViewAt(index);
        parent.addView(iconView, index);
    }

    private static class RotatingUserIconView extends View {
        private final Paint mPaint = new Paint();
        private Bitmap mBitmap;
        private Drawable mMaskDrawable;
        private float mRotationDegrees = 0;
        private ValueAnimator mAnimator;
        private boolean mAnimationsEnabled = true;

        // Pre-allocated rendering objects to avoid memory allocation during the draw loop.
        private final Rect mDestRect = new Rect();
        private final RectF mLayerRect = new RectF();
        // SRC_IN keeps only the pixels of the avatar that overlap with the mask shape.
        private final PorterDuffXfermode mBlendMode =
                new PorterDuffXfermode(PorterDuff.Mode.SRC_IN);
        private float mCx;
        private float mCy;

        RotatingUserIconView(Context context) {
            super(context);
            mMaskDrawable = context.getDrawable(
                    com.android.internal.R.drawable.user_switching_dialog_avatar_shape);
        }

        void setAnimationsEnabled(boolean enabled) {
            mAnimationsEnabled = enabled;
        }

        void setBitmap(Bitmap bitmap) {
            mBitmap = bitmap;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            mDestRect.set(0, 0, w, h);
            mLayerRect.set(0f, 0f, w, h);
            mCx = w / 2f;
            mCy = h / 2f;
            if (mMaskDrawable != null) {
                mMaskDrawable.setBounds(mDestRect);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mBitmap == null || mMaskDrawable == null) {
                return;
            }

            // 1. Create an offscreen layer to isolate blending.
            int sc = canvas.saveLayer(mLayerRect, null);

            // 2. Rotate the canvas and draw the mask shape. This defines the visible area.
            canvas.save();
            canvas.rotate(mRotationDegrees, mCx, mCy);
            mMaskDrawable.draw(canvas);
            canvas.restore(); // Restore rotation so the avatar itself doesn't spin.

            // 3. Draw the static avatar over the rotated mask using the pre-allocated blend mode.
            mPaint.setXfermode(mBlendMode);
            canvas.drawBitmap(mBitmap, null, mDestRect, mPaint);
            mPaint.setXfermode(null); // Clear blend mode for future draw calls.

            // 4. Composite the offscreen layer back to the main canvas.
            canvas.restoreToCount(sc);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mAnimator == null) {
                mAnimator = ValueAnimator.ofFloat(0, 1);
                // 1 revolution every 6 seconds according to specs
                mAnimator.setDuration(6000);
                mAnimator.setRepeatCount(ValueAnimator.INFINITE);
                mAnimator.setInterpolator(new LinearInterpolator());
                mAnimator.addUpdateListener(animation -> {
                    mRotationDegrees = ((float) animation.getAnimatedValue()) * 360f;
                    invalidate();
                });
                if (mAnimationsEnabled) {
                    mAnimator.start();
                }
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (mAnimator != null) {
                mAnimator.cancel();
                mAnimator = null;
            }
        }
    }
}
