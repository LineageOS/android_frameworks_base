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

package com.android.server.am;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.UserInfo;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.storage.StorageManager;
import android.util.DisplayMetrics;
import android.util.Slog;
import android.util.TypedValue;
import android.view.Display;
import android.view.IWindowManager;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver.OnPreDrawListener;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.window.ScreenCaptureInternal;

import com.android.internal.R;
import com.android.internal.graphics.ColorUtils;


/**
 * {@code DesktopUserSwitchingDialog} is the desktop version of {@code UserSwitchingDialog}.
 *
 * It shows a user avatar with spinning borders inside a container with the current wallpaper
 * blurred as the background. The wallpaper is captured once upon construction and kept as the
 * dialog's background during its lifetime.
 *
 * During construction we determine what kind of user {@code Transition} is taking place and animate
 * in a way to create an illusion of a single common UI during the LoginScreen/Bouncer transitions.
 *
 */
class DesktopUserSwitchingDialog extends BaseUserSwitchingDialog {
    private static final String TAG = "DesktopUserSwitchingDialog";

    private static final long ENTRY_ANIMATION_DURATION_MS = 200;
    private static final long EXIT_ANIMATION_DURATION_MS = 100;
    private static final float AVATAR_MOTION_TRANSLATION_Y_DP = 20f;
    private static final long AVATAR_ROTATION_ANIMATION_DURATION_MS = 6000;
    private static final long DISMISS_DELAY_MS = 500;

    private final boolean mIsBlurSupported;
    private final Transition mTransition;
    private int mBlurRadiusPx;
    private Bitmap mWallpaperBitmap;
    private HardwareBuffer mWallpaperBuffer;

    private enum Transition {
        LOGIN_TO_REGULAR_USER,
        LOGOUT_FROM_INITIAL_BOUNCER,
        LOGOUT_FROM_SESSION_OR_LOCKSCREEN,
        LOGIN_TO_NEW_OR_GUEST_USER,
        RESET_GUEST_SESSION,
        OTHER
    }

    DesktopUserSwitchingDialog(Context context, UserInfo oldUser, UserInfo newUser, Handler handler,
             @Nullable String switchingFromUserMessage, @Nullable String switchingToUserMessage) {
        super(context, oldUser, newUser, handler, switchingFromUserMessage, switchingToUserMessage);

        WindowManager wm = mContext.getSystemService(WindowManager.class);
        mIsBlurSupported = wm != null && wm.isCrossWindowBlurEnabled();
        mBlurRadiusPx = mIsBlurSupported
                ? mContext.getResources().getDimensionPixelSize(
                R.dimen.user_switching_dialog_background_blur) : 0;

        mTransition = determineTransition();
        inflateContent();
        configureWindow();
    }

    @Override
    protected void applyExtraWindowAttributes(WindowManager.LayoutParams attrs) {
        // The wallpaper background is determined when the dialog is created. Postpone rotations
        // until after the dialog is dismissed.
        attrs.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED;
        // Even though DesktopUserSwitchingDialog hides everything by having an opaque fullscreen
        // background on its outer container, we want the wallpaper to be ready when we dismiss.
        attrs.flags = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER;
    }

    private Transition determineTransition() {
        // Since the desktop dialog is gated via config_userSwitchingMustGoThroughLoginScreen,
        // it is guaranteed that either the source or target user is actually the system user,
        // except for the scenario of resetting the guest session.
        if (mOldUser.isGuest() && mNewUser.isGuest()) {
            return Transition.RESET_GUEST_SESSION;
        } else if (mOldUser.id == UserHandle.USER_SYSTEM) {
            return (mNewUser.isGuest() || !mNewUser.isInitialized())
                    ? Transition.LOGIN_TO_NEW_OR_GUEST_USER : Transition.LOGIN_TO_REGULAR_USER;
        } else if (mNewUser.id == UserHandle.USER_SYSTEM) {
            return StorageManager.isCeStorageUnlocked(mOldUser.id)
                    ? Transition.LOGOUT_FROM_SESSION_OR_LOCKSCREEN
                    : Transition.LOGOUT_FROM_INITIAL_BOUNCER;
        } else {
            Slog.e(TAG, "Unknown user transition.");
            return Transition.OTHER;
        }
    }

    void inflateContent() {
        setCancelable(false);
        setContentView(R.layout.desktop_user_switching_dialog);
        final View outerContainerView = findViewById(R.id.outer_container);
        final View innerContainerView = findViewById(R.id.inner_container);
        if (outerContainerView == null || innerContainerView == null) return;

        mWallpaperBitmap = captureWallpaperAsBitmap();
        if (mWallpaperBitmap != null) {
            outerContainerView.setBackground(new BitmapDrawable(getContext().getResources(),
                    mWallpaperBitmap));
        }

        // Some transitions, like getting out of session, only show the avatar, without a container.
        if (shouldTransitionHaveContainer() && innerContainerView != null) {
            applyContainerStyling(innerContainerView);
        }

        outerContainerView.setAccessibilityPaneTitle(getTextMessage());

        setupAvatarImageAndStartAnimation();

        // Everything starts invisible and fades in.
        final View avatarContainerView = findViewById(R.id.avatar_container);
        if (!mDisableAnimations) {
            outerContainerView.setAlpha(0.0f);
            if (avatarContainerView == null) return;
            avatarContainerView.setAlpha(0.0f);
        }
    }

    @Override
    public void show(@NonNull Runnable onShown) {
        if (DEBUG) Slog.d(TAG, "show called");
        show();

        // We wait for the view to be fully measured and laid out before starting the animation.
        // If we don't, the animators would start ticking while SurfaceFlinger and Layout passes are
        // still blocking, causing the first frames of the animation to drop and visibly stutter.
        final View decorView = getWindow().getDecorView();
        decorView.getViewTreeObserver().addOnPreDrawListener(new OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                decorView.getViewTreeObserver().removeOnPreDrawListener(this);

                // We use post() to ensure the first initialization frame (where alpha=0f) has
                // completely rendered. This guarantees the animators perfectly start ticking from
                // t=0ms on the immediate next frame.
                decorView.post(() -> {
                    runAnimation(/*isDismiss=*/false, () -> {
                        onShown.run();
                    });
                });
                return true;
            }
        });
    }

    @Override
    public void dismiss(@Nullable Runnable onDismissed) {
        if (DEBUG) Slog.d(TAG, "dismiss called");
        if (onDismissed == null) {
          dismiss();
          return;
        }

        // Unblock ActivityManager immediately so it unfreezes the screen and
        // LoginApp/SuW/Guest begins rendering its first frames underneath our dialog.
        onDismissed.run();

        long delayMs = (mTransition == Transition.LOGIN_TO_REGULAR_USER) ? 0 : DISMISS_DELAY_MS;
        final View decorView = getWindow().getDecorView();
        if (decorView != null) {
            decorView.postDelayed(() -> {
                runAnimation(/*isDismiss=*/true, () -> {
                    dismiss();
                });
            }, delayMs);
        } else {
            dismiss();
        }

    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mWallpaperBitmap != null) {
            mWallpaperBitmap.recycle();
            mWallpaperBitmap = null;
        }
        if (mWallpaperBuffer != null) {
            mWallpaperBuffer.close();
            mWallpaperBuffer = null;
        }
    }

    private void runAnimation(boolean isDismiss, Runnable onAnimationEnd) {
        if (mDisableAnimations) {
            onAnimationEnd.run();
            return;
        }

        final Animator dialogFade = getFadeAnimationForResource(R.id.outer_container, isDismiss);
        final Animator avatarFade = getFadeAnimationForResource(R.id.avatar_container, isDismiss);
        final Animator avatarMotion = getAvatarMotionAnimation(isDismiss);
        AnimatorSet animatorSet = new AnimatorSet();

        if (mTransition == Transition.LOGIN_TO_NEW_OR_GUEST_USER && !isDismiss) {
            // No upwards avatar motion when showing the dialog for going into a new/guest user,
            // because the login screen is already displaying the same loading indicator. This way,
            // we achieve the impression of a continuous loading indicator used across these two
            // surfaces. There will be subtle jump since we can't synchronize the rotating animation
            // across these two surfaces, but that is unavoidable. Also, in this case we must start
            // with the avatar immediately visible to avoid an alpha dip due to fading.
            avatarFade.setDuration(0);
        } else {
            animatorSet.play(avatarMotion).with(avatarFade);
        }

        // The avatar always fades together with the container and wallpaper, unless when going from
        // Bouncer to the login screen. In that case we fade the container and wallpaper on top
        // first, to mimic a fade-out of the Bouncer elements and we use the fade-out duration.
        if (mTransition == Transition.LOGOUT_FROM_INITIAL_BOUNCER && !isDismiss) {
            dialogFade.setDuration(EXIT_ANIMATION_DURATION_MS);
            animatorSet.play(avatarFade).after(dialogFade);
        } else {
            animatorSet.play(avatarFade).with(dialogFade);
        }

        // Start the animation with timeout
        Slog.d(TAG, "About to start animating.");
        startAnimationWithTimeout(animatorSet, isDismiss, onAnimationEnd);
    }

    private void startAnimationWithTimeout(Animator animator, boolean isDismiss, Runnable onEnd) {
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

    private Animator getAvatarMotionAnimation(boolean isDismiss) {
        final View view = findViewById(R.id.avatar_container);
        if (view == null) return new AnimatorSet();

        final float translateYPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, AVATAR_MOTION_TRANSLATION_Y_DP,
                mContext.getResources().getDisplayMetrics());
        final float startTranslationPx = isDismiss ? 0f : translateYPx;
        final float endTranslationPx = isDismiss ? -translateYPx : 0f;

        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y,
                startTranslationPx, endTranslationPx);
        animator.setInterpolator(new LinearInterpolator());
        animator.setDuration(isDismiss ? EXIT_ANIMATION_DURATION_MS
                                       : ENTRY_ANIMATION_DURATION_MS);
        return animator;
    }

    private Animator getFadeAnimationForResource(int resource, boolean isDismiss) {
        final View view = findViewById(resource);
        if (view == null) return new AnimatorSet();

        final float startAlpha = isDismiss ? 1.0f : 0.0f;
        final float endAlpha = isDismiss ? 0.0f : 1.0f;

        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.ALPHA, startAlpha, endAlpha);
        animator.setInterpolator(new LinearInterpolator());
        animator.setDuration(isDismiss ? EXIT_ANIMATION_DURATION_MS
                                       : ENTRY_ANIMATION_DURATION_MS);
        return animator;
    }

    private boolean shouldTransitionHaveContainer() {
        return mTransition != Transition.LOGOUT_FROM_SESSION_OR_LOCKSCREEN
                && mTransition != Transition.RESET_GUEST_SESSION;
    }

    @Override
    protected boolean isLogout() {
        return  mTransition == Transition.LOGOUT_FROM_INITIAL_BOUNCER
                || mTransition == Transition.LOGOUT_FROM_SESSION_OR_LOCKSCREEN;
    }

    /**
     * Sets up the user avatar bitmap and animation.
     */
    private void setupAvatarImageAndStartAnimation() {
        final ImageView maskView = findViewById(com.android.internal.R.id.mask_view);
        final ImageView avatarView = findViewById(com.android.internal.R.id.avatar_view);
        if (avatarView == null || maskView == null) return;

        avatarView.setImageBitmap(getUserIconRaw());

        // The contents of avatarView are only drawn based on the maskView that sits below it.
        Paint avatarPaint = new Paint();
        avatarPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        avatarView.setLayerType(View.LAYER_TYPE_HARDWARE, avatarPaint);

        // The animation runs for the whole duration of the dialog and just rotates the mask.
        if (!mDisableAnimations) {
            ObjectAnimator animator = ObjectAnimator.ofFloat(maskView, View.ROTATION, 0f, 360f);
            animator.setDuration(AVATAR_ROTATION_ANIMATION_DURATION_MS);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            maskView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    animator.start();
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    animator.cancel();
                }
            });
        }

    }

    private static final class ContainerConfig {
        // TODO(b/525036883): Reuse dimensions from shared resources.
        static final float SIZE_PERCENTAGE = 0.72f;
        static final int MIN_LONG_EDGE_DP = 1280;
        static final int MAX_LONG_EDGE_DP = 1440;
        static final int MIN_SHORT_EDGE_DP = 720;
        static final int MAX_SHORT_EDGE_DP = 810;
        static final int CORNER_RADIUS_DP = 28;

        // Breakpoints in DP (matching WindowSizeClass constants)
        static final int WIDTH_DP_EXTRA_LARGE = 1600;
        static final int HEIGHT_DP_EXPANDED = 900;
        static final int WIDTH_DP_EXPANDED = 840;
        static final int HEIGHT_DP_EXTRA_LARGE = 1600;
    }

    private void applyContainerStyling(View innerContainer) {
        int panelColor = determinePanelColor();
        LayoutParams containerizedLayout = getContainerizedLayout(innerContainer);
        boolean shouldContainerize = containerizedLayout != null;

        if (shouldContainerize) {
            // On large screens, make the container modal and apply background with rounded corners.
            innerContainer.setLayoutParams(containerizedLayout);
            GradientDrawable drawable = new GradientDrawable();
            drawable.setColor(panelColor);
            DisplayMetrics metrics = mContext.getResources().getDisplayMetrics();
            drawable.setCornerRadius(ContainerConfig.CORNER_RADIUS_DP * metrics.density);
            innerContainer.setBackground(drawable);
            innerContainer.setClipToOutline(true);
            innerContainer.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        } else {
            // On small screens, the container remains fullscreen (the layout in the XML file has
            // the MATCH_PARENT layout directive) and we only need to set the color.
            innerContainer.setBackgroundColor(panelColor);
        }
    }

    /**
     * Returns the LayoutParams when containerization is needed, otherwise null.
     */
    private LayoutParams getContainerizedLayout(View innerContainer) {
        DisplayMetrics metrics = mContext.getResources().getDisplayMetrics();
        float density = metrics.density;

        // Preserve float precision to match Compose rendering
        float screenWidthDp = metrics.widthPixels / density;
        float screenHeightDp = metrics.heightPixels / density;

        // Replicate breakpoint logic used in {@link calculateContainerLayout()} from
        // {@link frameworks/base/packages/SystemUI/compose/core/src/com/android/
        // compose/layout/Containerize.kt}
        boolean isHorizontal = screenWidthDp >= ContainerConfig.WIDTH_DP_EXTRA_LARGE
                && screenHeightDp >= ContainerConfig.HEIGHT_DP_EXPANDED;
        boolean isVertical = screenWidthDp >= ContainerConfig.WIDTH_DP_EXPANDED
                && screenHeightDp >= ContainerConfig.HEIGHT_DP_EXTRA_LARGE;

        boolean shouldContainerize = isHorizontal || isVertical;
        if (!shouldContainerize) return null;

        // Calculate size based entirely in Px to match the logic done on the login screen/bouncer.
        Point sizePx = calculateContainerSizeInPx(metrics.widthPixels, metrics.heightPixels,
                density, isHorizontal);
        int widthPx = sizePx.x;
        int heightPx = sizePx.y;

        // Resize the dialog container.
        LayoutParams lp = innerContainer.getLayoutParams();
        if (lp != null) {
            lp.width = widthPx;
            lp.height = heightPx;
        }

        return lp;
    }

    private static Point calculateContainerSizeInPx(int widthPixels, int heightPixels,
                                                    float density, boolean isHorizontal) {
        int longEdgePx = isHorizontal ? widthPixels : heightPixels;
        int shortEdgePx = isHorizontal ? heightPixels : widthPixels;

        // Apply percentage to raw screen pixels and directly cast into integer to match the
        // behavior in  {@link calculateContainerSize} in {@link frameworks/base/packages/SystemUI/
        // compose/core/src/com/android/compose/layout/Containerize.kt}
        int targetLongEdgePx = (int) (longEdgePx * ContainerConfig.SIZE_PERCENTAGE);
        int targetShortEdgePx = (int) (shortEdgePx * ContainerConfig.SIZE_PERCENTAGE);

        // @see {@link calculatePreferredConstraints} in {@link frameworks/base/packages/SystemUI/
        // compose/core/src/com/android/compose/layout/Containerize.kt}
        int minLongEdgePx = Math.round(ContainerConfig.MIN_LONG_EDGE_DP * density);
        int maxLongEdgePx = Math.round(ContainerConfig.MAX_LONG_EDGE_DP * density);
        int minShortEdgePx = Math.round(ContainerConfig.MIN_SHORT_EDGE_DP * density);
        int maxShortEdgePx = Math.round(ContainerConfig.MAX_SHORT_EDGE_DP * density);

        // Clamp the integer pixel targets against the bounds
        int clampedLongEdgePx = Math.max(minLongEdgePx, Math.min(maxLongEdgePx, targetLongEdgePx));
        int clampedShortEdgePx = Math.max(minShortEdgePx,
                                          Math.min(maxShortEdgePx, targetShortEdgePx));

        int width = isHorizontal ? clampedLongEdgePx : clampedShortEdgePx;
        int height = isHorizontal ? clampedShortEdgePx : clampedLongEdgePx;

        return new Point(width, height);
    }

    /**
     * Replicates the behavior done by SystemUI when determining the color.
     * See {@link com.android.systemui.common.shared.colors.BlurPanelColors}
     */
    private int determinePanelColor() {
        int panelColor;
        if (mIsBlurSupported) {
            int layerAbove = mContext.getColor(com.android.internal.R.color.shade_panel_fg);
            int layerBelow = mContext.getColor(com.android.internal.R.color.shade_panel_bg);
            panelColor = ColorUtils.compositeColors(layerAbove, layerBelow);
        } else {
            panelColor = mContext.getColor(com.android.internal.R.color.shade_panel_fallback);
        }
        return panelColor;
    }

    /**
     * Captures a blurred image of the wallpaper mapped to a Bitmap synchronously.
     */
    @Nullable
    private Bitmap captureWallpaperAsBitmap() {
        Display display = mContext.getDisplay();
        DisplayMetrics metrics = new DisplayMetrics();
        if (display != null) {
            display.getRealMetrics(metrics);
        } else {
            metrics = mContext.getResources().getDisplayMetrics();
        }
        Rect windowBounds = new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);

        try {
            mWallpaperBuffer = getWallpaperScreenshot(windowBounds);
            if (mWallpaperBuffer == null) return null;
            return Bitmap.wrapHardwareBuffer(mWallpaperBuffer,
                    ColorSpace.get(ColorSpace.Named.SRGB));
        } catch (RuntimeException e) {
            Slog.w(TAG, "Error taking wallpaper screenshot", e);
            if (mWallpaperBuffer != null) {
                mWallpaperBuffer.close();
                mWallpaperBuffer = null;
            }
            return null;
        }
    }

    @RequiresPermission(android.Manifest.permission.READ_FRAME_BUFFER)
    private HardwareBuffer getWallpaperScreenshot(Rect windowBounds) {
        SurfaceControl wallpaperMirror = null;
        SurfaceControl rootControl = null;
        SurfaceControl blurControl = null;
        try {
            IWindowManager wm = WindowManagerGlobal.getWindowManagerService();
            if (wm == null) {
                Slog.w(TAG, "WindowManagerService is not available");
                return null;
            }
            int displayId = mContext.getDisplayId();
            wallpaperMirror = wm.mirrorWallpaperSurface(displayId);
            if (wallpaperMirror == null) {
                Slog.w(TAG, "Failed to mirror wallpaper surface for display " + displayId);
                return null;
            }

            // Create a container root control to hold the mirror
            rootControl = new SurfaceControl.Builder()
                    .setName("WallpaperBackgroundDecorator Mirror Root")
                    .build();

            // Reparent mirror to root control
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                t.reparent(wallpaperMirror, rootControl)
                        .setLayer(wallpaperMirror, 0);

                if (mBlurRadiusPx > 0) {
                    blurControl = new SurfaceControl.Builder()
                            .setName("WallpaperBackgroundDecorator Blur")
                            .setEffectLayer()
                            .setParent(rootControl)
                            .setCallsite("WallpaperBackgroundDecorator.getWallpaperScreenshot")
                            .build();
                    t.setLayer(blurControl, 1)
                            .setBackgroundBlurRadius(blurControl, mBlurRadiusPx)
                            .setWindowCrop(blurControl, windowBounds.width(), windowBounds.height())
                            .show(blurControl);
                }

                t.apply(true); // Synchronous apply
            }

            ScreenCaptureInternal.ScreenshotHardwareBuffer buffer =
                    ScreenCaptureInternal.captureLayers(
                            rootControl, windowBounds, 1 /* frameScale */);

            if (buffer == null) {
                Slog.w(TAG, "Failed to capture layers for wallpaper mirror");
                return null;
            }
            return buffer.getHardwareBuffer();
        } catch (RemoteException e) {
            Slog.w(TAG, "Error taking wallpaper screenshot", e);
            return null;
        } finally {
            if (wallpaperMirror != null) {
                wallpaperMirror.release();
            }
            if (blurControl != null) {
                blurControl.release();
            }
            if (rootControl != null) {
                rootControl.release();
            }
        }
    }
}
