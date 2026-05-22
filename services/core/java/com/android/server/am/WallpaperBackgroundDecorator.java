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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.os.RemoteException;
import android.util.DisplayMetrics;
import android.util.Slog;
import android.view.Display;
import android.view.IWindowManager;
import android.view.SurfaceControl;
import android.view.View;
import android.view.WindowManagerGlobal;
import android.window.ScreenCaptureInternal;

import com.android.internal.annotations.VisibleForTesting;

/**
 * Encapsulates capturing a live wallpaper screenshot and injecting composite blurred background
 * layers behind a target container view.
 */
final class WallpaperBackgroundDecorator {
    private static final String TAG = "WallpaperBackgroundDecorator";

    private final Context mContext;
    private final Rect mWindowBounds;
    private final int mBlurRadiusPx;
    private SurfaceControl mWallpaperSurfaceControl;
    private SurfaceControl mBlurSurfaceControl;
    private SurfaceControl mPrivacyColorSurfaceControl;
    private HardwareBuffer mWallpaperBuffer;
    private Drawable mOriginalBg;

    WallpaperBackgroundDecorator(@NonNull Context context, int blurRadiusPx) {
        mContext = context;
        Display display = context.getDisplay();
        DisplayMetrics metrics = new DisplayMetrics();
        if (display != null) {
            display.getRealMetrics(metrics);
        } else {
            metrics = context.getResources().getDisplayMetrics();
        }
        mWindowBounds = new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
        mBlurRadiusPx = blurRadiusPx;
    }

    /**
     * Attaches layout observers to capture the wallpaper and inject composite background layers.
     */
    void attachToView(@NonNull View containerView) {
        containerView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private android.view.ViewTreeObserver.OnGlobalLayoutListener mLayoutListener;

            @Override
            public void onViewAttachedToWindow(View v) {
                // Capture the wallpaper screenshot immediately on view attach to minimize
                // layout-to-show latency. We cannot compose the surfaces yet because the window's
                // parent SurfaceControl is not yet valid.
                try {
                    mWallpaperBuffer = getWallpaperScreenshot();
                } catch (Exception e) {
                    Slog.e(TAG, "Exception taking wallpaper screenshot in onViewAttachedToWindow: "
                            + e.getMessage(), e);
                    mWallpaperBuffer = null;
                }

                mLayoutListener = new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        int width = v.getWidth();
                        int height = v.getHeight();
                        if (width > 0 && height > 0) {
                            if (v.getViewTreeObserver().isAlive()) {
                                v.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            }
                            mLayoutListener = null;
                            // Once the view is laid out, the parent SurfaceControl is guaranteed to
                            // be valid. We can now safely compose and show the background layers
                            // using the pre-captured screenshot.
                            if (mWallpaperBuffer != null) {
                                try {
                                    createBackgroundSurfaces(v, mWallpaperBuffer);
                                } catch (Exception e) {
                                    Slog.e(TAG, "Exception setting up background surfaces: "
                                            + e.getMessage(), e);
                                    cleanupBackgroundSurfaces(v);
                                }
                            } else {
                                Slog.w(TAG, "Wallpaper buffer is null in onGlobalLayout, "
                                        + "skipping composition");
                            }
                        }
                    }
                };
                v.getViewTreeObserver().addOnGlobalLayoutListener(mLayoutListener);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                if (mLayoutListener != null) {
                    if (v.getViewTreeObserver().isAlive()) {
                        v.getViewTreeObserver().removeOnGlobalLayoutListener(mLayoutListener);
                    }
                    mLayoutListener = null;
                }
                cleanupBackgroundSurfaces(v);
            }
        });
    }

    private HardwareBuffer getWallpaperScreenshot() {
        SurfaceControl wallpaperMirror = null;
        SurfaceControl rootControl = null;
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
            rootControl = createSurfaceBuilder()
                    .setName("WallpaperBackgroundDecorator Mirror Root")
                    .build();

            // Reparent mirror to root control
            try (SurfaceControl.Transaction t = createTransaction()) {
                t.reparent(wallpaperMirror, rootControl)
                        .setLayer(wallpaperMirror, 0)
                        .apply(true); // Synchronous apply
            }

            // Capture the root control instead of the mirror directly
            // Synchronous capture is used here to ensure the background
            // is ready before the dialog transitions in. This takes ~15ms.
            ScreenCaptureInternal.ScreenshotHardwareBuffer buffer =
                    ScreenCaptureInternal.captureLayers(
                            rootControl, mWindowBounds, 1 /* frameScale */);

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
            if (rootControl != null) {
                rootControl.release();
            }
        }
    }

    private void createBackgroundSurfaces(View v, HardwareBuffer hardwareBuffer) {
        final SurfaceControl parent = v.getViewRootImpl() != null
                ? v.getViewRootImpl().getSurfaceControl() : null;
        if (parent == null || !parent.isValid()) {
            Slog.w(TAG, "Parent SurfaceControl is missing or invalid, "
                    + "skipping background setup!");
            return;
        }

        int privacyColorInt = Color.BLACK; // safe default fallback
        mOriginalBg = v.getBackground();
        if (mOriginalBg instanceof ColorDrawable) {
            privacyColorInt = ((ColorDrawable) mOriginalBg).getColor();
        }

        // Clear the original background to reveal the background layers underneath
        v.setBackground(null);

        try (SurfaceControl.Transaction t = createTransaction()) {
            mPrivacyColorSurfaceControl = createSurfaceBuilder()
                    .setName("WallpaperBackgroundPrivacyColor")
                    .setColorLayer()
                    .setParent(parent)
                    .setCallsite("WallpaperBackgroundDecorator.createSurfaces")
                    .build();

            // 1. Create the Wallpaper Surface
            mWallpaperSurfaceControl = createSurfaceBuilder()
                    .setName("WallpaperBackgroundWallpaper")
                    .setParent(parent)
                    .setCallsite("WallpaperBackgroundDecorator.createSurfaces")
                    .build();

            // 2. Create the Blur Surface.
            // Note: We cannot use window-level blur-behind (android:windowBlurBehindRadius)
            // in the dialog's style because the mirrored wallpaper is a child of the window's
            // root surface. Window blur-behind would render behind the wallpaper, leaving
            // the wallpaper sharp. We must composite this blur layer explicitly above the
            // wallpaper but behind the dialog views.
            mBlurSurfaceControl = createSurfaceBuilder()
                    .setName("WallpaperBackgroundBlur")
                    .setEffectLayer()
                    .setParent(parent)
                    .setCallsite("WallpaperBackgroundDecorator.createSurfaces")
                    .build();

            // Extract RGB. The alpha channel is intentionally ignored as the color layer
            // should be opaque to provide a solid privacy backdrop.
            float r = Color.red(privacyColorInt) / 255f;
            float g = Color.green(privacyColorInt) / 255f;
            float b = Color.blue(privacyColorInt) / 255f;
            float[] colorFloat = new float[] { r, g, b };

            t.setColor(mPrivacyColorSurfaceControl, colorFloat)
                    .setLayer(mPrivacyColorSurfaceControl, -3)
                    .show(mPrivacyColorSurfaceControl)
                    .setBuffer(mWallpaperSurfaceControl, hardwareBuffer)
                    .setLayer(mWallpaperSurfaceControl, -2)
                    .show(mWallpaperSurfaceControl)
                    .setLayer(mBlurSurfaceControl, -1)
                    .setWindowCrop(mBlurSurfaceControl,
                                   mWindowBounds.width(), mWindowBounds.height())
                    .setBackgroundBlurRadius(mBlurSurfaceControl, mBlurRadiusPx)
                    .show(mBlurSurfaceControl)
                    .apply();
        }
    }

    private void cleanupBackgroundSurfaces(View v) {
        try (SurfaceControl.Transaction t = createTransaction()) {
            boolean needsApply = false;

            needsApply |= releaseSurface(t, mWallpaperSurfaceControl);
            mWallpaperSurfaceControl = null;

            needsApply |= releaseSurface(t, mBlurSurfaceControl);
            mBlurSurfaceControl = null;

            needsApply |= releaseSurface(t, mPrivacyColorSurfaceControl);
            mPrivacyColorSurfaceControl = null;

            if (needsApply) {
                t.apply();
            }
        }

        if (mWallpaperBuffer != null) {
            mWallpaperBuffer.close();
            mWallpaperBuffer = null;
        }

        if (v != null && mOriginalBg != null) {
            v.setBackground(mOriginalBg);
            mOriginalBg = null;
        }
    }

    private boolean releaseSurface(@NonNull SurfaceControl.Transaction t,
            @Nullable SurfaceControl sc) {
        if (sc == null) return false;
        boolean removed = false;
        if (sc.isValid()) {
            t.remove(sc);
            removed = true;
        }
        sc.release();
        return removed;
    }

    /**
     * Dependency injection factory method for creating SurfaceControl.Transaction instances.
     * Overridden in tests to return fluent mocks, bypassing native pointer precondition checks.
     */
    @VisibleForTesting
    @NonNull
    SurfaceControl.Transaction createTransaction() {
        return new SurfaceControl.Transaction();
    }

    /**
     * Dependency injection factory method for creating SurfaceControl.Builder instances.
     * Overridden in tests to return fluent mocks, bypassing native pointer precondition checks.
     */
    @VisibleForTesting
    @NonNull
    SurfaceControl.Builder createSurfaceBuilder() {
        return new SurfaceControl.Builder();
    }
}
