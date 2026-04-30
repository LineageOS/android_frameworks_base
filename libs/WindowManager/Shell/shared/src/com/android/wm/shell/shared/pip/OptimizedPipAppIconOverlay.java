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

package com.android.wm.shell.shared.pip;

import static android.util.TypedValue.COMPLEX_UNIT_DIP;

import android.annotation.NonNull;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.util.TypedValue;
import android.view.SurfaceControl;

import com.android.internal.annotations.VisibleForTesting;

import java.util.function.Supplier;

/**
 * Base class for an app icon overlay that shows an app icon on a solid color background.
 *
 * This implementation is optimized for memory efficiency by avoiding the creation of a
 * single large Bitmap. Instead, it composes the overlay using two SurfaceControl layers:
 * 1. A Color Layer (mLeash) for the background and overall transformation.
 * 2. A high-resolution Icon Layer child for the app icon itself.
 */
public abstract class OptimizedPipAppIconOverlay extends PipContentOverlay {

    private static final String TAG = OptimizedPipAppIconOverlay.class.getSimpleName();
    private static final int MAX_APP_ICON_SIZE_DP = 72;

    protected final Context mContext;
    protected final int mOverlayHalfSize;
    protected final int mAppIconSizePx;

    protected SurfaceControl mIconLayer;

    public OptimizedPipAppIconOverlay(Context context, Rect appBounds, Rect destinationBounds,
            Drawable appIcon, int appIconSizePx) {
        this(context, appBounds, destinationBounds, appIcon, appIconSizePx,
                SurfaceControl.Builder::new, SurfaceControl.Transaction::new);
    }

    @VisibleForTesting
    OptimizedPipAppIconOverlay(Context context, Rect appBounds, Rect destinationBounds,
            Drawable appIcon, int appIconSizePx,
            Supplier<SurfaceControl.Builder> builderFactory,
            Supplier<SurfaceControl.Transaction> transactionFactory) {
        mContext = context;
        final int maxAppIconSizePx = (int) TypedValue.applyDimension(COMPLEX_UNIT_DIP,
                MAX_APP_ICON_SIZE_DP, context.getResources().getDisplayMetrics());
        mAppIconSizePx = Math.min(maxAppIconSizePx, appIconSizePx);

        final int overlaySize = getOverlaySize(appBounds, destinationBounds);
        mOverlayHalfSize = overlaySize >> 1;

        final float[] bgColor = getContentOverlayColor(mContext, appIcon);

        mLeash = builderFactory.get()
                .setCallsite(TAG)
                .setName(LAYER_NAME)
                .setColorLayer()
                .build();

        final SurfaceControl.Transaction tx = transactionFactory.get();
        // Background (mLeash itself)
        tx.show(mLeash);
        tx.setColor(mLeash, bgColor);
        tx.setWindowCrop(mLeash, overlaySize, overlaySize);

        if (mAppIconSizePx <= 0) {
            tx.apply();
            return;
        }

        mIconLayer = builderFactory.get()
                .setCallsite(TAG)
                .setName(TAG)
                .setParent(mLeash)
                .build();

        // Prepare icon buffer at 2x target size for a balance between sharpness and smoothness.
        final int bufferSize = mAppIconSizePx * 2;
        final Bitmap bitmap = Bitmap.createBitmap(bufferSize, bufferSize,
                Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        // We draw the icon with its inherent transparency. The background color is provided
        // by the underlying Color Layer (mLeash).
        appIcon.setBounds(0, 0, bufferSize, bufferSize);
        appIcon.draw(canvas);
        final Bitmap hwBitmap = bitmap.copy(Bitmap.Config.HARDWARE, false /* mutable */);
        bitmap.recycle();

        // Icon child
        tx.show(mIconLayer);
        tx.setLayer(mIconLayer, 1);
        final HardwareBuffer buffer = hwBitmap.getHardwareBuffer();
        tx.setBuffer(mIconLayer, buffer);
        // Scale and position the icon to be centered within the overlay bounds.
        final float iconScale = (float) mAppIconSizePx / bufferSize;
        tx.setScale(mIconLayer, iconScale, iconScale);
        tx.setPosition(mIconLayer, mOverlayHalfSize - mAppIconSizePx / 2f,
                mOverlayHalfSize - mAppIconSizePx / 2f);

        tx.apply();
        hwBitmap.recycle();
        buffer.close();
    }

    /**
     * Returns the size of the app icon overlay.
     *
     * In order to have the overlay always cover the pip window during the transition,
     * the overlay will be drawn with the max size of the start and end bounds in different
     * rotation.
     */
    public static int getOverlaySize(Rect overlayBounds, Rect destinationBounds) {
        final int appWidth = overlayBounds.width();
        final int appHeight = overlayBounds.height();

        final int maxSide = Math.max(Math.max(appWidth, appHeight),
                Math.max(destinationBounds.width(), destinationBounds.height()));
        // Round up to the nearest even integer to ensure centered layers align to pixel grid.
        return (maxSide + 2) & ~1;
    }

    @Override
    public void attach(SurfaceControl.Transaction tx, SurfaceControl parentLeash) {
        tx.show(mLeash);
        tx.setLayer(mLeash, Integer.MAX_VALUE);
        tx.setAlpha(mLeash, 0f);
        tx.reparent(mLeash, parentLeash);
        tx.apply();
    }

    @Override
    public void detach(SurfaceControl.Transaction tx) {
        if (mIconLayer != null && mIconLayer.isValid()) {
            tx.remove(mIconLayer);
            mIconLayer = null;
        }
        super.detach(tx);
    }

    protected float[] getContentOverlayColor(Context context, Drawable appIcon) {
        if (appIcon instanceof AdaptiveIconDrawable) {
            final AdaptiveIconDrawable adaptiveIcon = (AdaptiveIconDrawable) appIcon;
            final Drawable background = adaptiveIcon.getBackground();
            if (background instanceof ColorDrawable) {
                final int color = ((ColorDrawable) background).getColor();
                return new float[] {
                        Color.red(color) / 255f,
                        Color.green(color) / 255f,
                        Color.blue(color) / 255f };
            }
        }
        return getContentOverlayColor(context);
    }

    protected float[] getContentOverlayColor(Context context) {
        final TypedArray ta = context.obtainStyledAttributes(new int[] {
                android.R.attr.colorBackground });
        try {
            int colorAccent = ta.getColor(0, 0);
            return new float[] {
                    Color.red(colorAccent) / 255f,
                    Color.green(colorAccent) / 255f,
                    Color.blue(colorAccent) / 255f };
        } finally {
            ta.recycle();
        }
    }

    /**
     * An {@link OptimizedPipAppIconOverlay} that updates its transform based on the dynamic bounds
     * of the PiP window during transition. Used by PiP1 and Launcher.
     */
    public static final class PipAppIconBoundsOverlay extends OptimizedPipAppIconOverlay {
        private final Rect mRelativeAppBounds;
        private final Matrix mTmpTransform = new Matrix();
        private final float[] mTmpFloat9 = new float[9];

        public PipAppIconBoundsOverlay(@NonNull Context context, @NonNull Rect relativeAppBounds,
                @NonNull Rect destinationBounds, @NonNull Drawable appIcon, int appIconSizePx) {
            super(context, relativeAppBounds, destinationBounds, appIcon, appIconSizePx);
            mRelativeAppBounds = new Rect(relativeAppBounds);
        }

        @VisibleForTesting
        PipAppIconBoundsOverlay(@NonNull Context context, @NonNull Rect relativeAppBounds,
                @NonNull Rect destinationBounds, @NonNull Drawable appIcon, int appIconSizePx,
                Supplier<SurfaceControl.Builder> builderFactory,
                Supplier<SurfaceControl.Transaction> transactionFactory) {
            super(context, relativeAppBounds, destinationBounds, appIcon, appIconSizePx,
                    builderFactory, transactionFactory);
            mRelativeAppBounds = new Rect(relativeAppBounds);
        }

        @Override
        public void onAnimationUpdate(SurfaceControl.Transaction atomicTx,
                Rect currentBounds, float fraction) {
            mTmpTransform.reset();
            // In order for the overlay to always cover the pip window, the overlay may have a
            // size larger than the pip window. Make sure that app icon is at the center.
            final int appBoundsCenterX = mRelativeAppBounds.centerX();
            final int appBoundsCenterY = mRelativeAppBounds.centerY();
            mTmpTransform.setTranslate(
                    appBoundsCenterX - mOverlayHalfSize,
                    appBoundsCenterY - mOverlayHalfSize);
            // Scale back the bitmap with the pivot point at center.
            final float scale = Math.min(
                    (float) mRelativeAppBounds.width() / currentBounds.width(),
                    (float) mRelativeAppBounds.height() / currentBounds.height());
            mTmpTransform.postScale(scale, scale, appBoundsCenterX, appBoundsCenterY);
            atomicTx.setMatrix(mLeash, mTmpTransform, mTmpFloat9)
                    .setAlpha(mLeash, fraction < 0.5f ? 0 : (fraction - 0.5f) * 2);
        }
    }

    /**
     * An {@link OptimizedPipAppIconOverlay} that updates its transform based on a
     * pre-calculated scale and final destination bounds. Used by PiP2.
     */
    public static final class PipAppIconScaleOverlay extends OptimizedPipAppIconOverlay {
        private final Matrix mTmpTransform = new Matrix();
        private final float[] mTmpFloat9 = new float[9];

        public PipAppIconScaleOverlay(Context context, Rect appBounds, Rect destinationBounds,
                Drawable appIcon, int appIconSizePx) {
            super(context, appBounds, destinationBounds, appIcon, appIconSizePx);
        }

        @VisibleForTesting
        PipAppIconScaleOverlay(Context context, Rect appBounds, Rect destinationBounds,
                Drawable appIcon, int appIconSizePx,
                Supplier<SurfaceControl.Builder> builderFactory,
                Supplier<SurfaceControl.Transaction> transactionFactory) {
            super(context, appBounds, destinationBounds, appIcon, appIconSizePx,
                    builderFactory, transactionFactory);
        }

        @Override
        public void onAnimationUpdate(SurfaceControl.Transaction atomicTx,
                float scale, float fraction, Rect endBounds) {
            mTmpTransform.reset();
            // Scale back the bitmap with the pivot at parent origin
            mTmpTransform.setScale(scale, scale);
            // We are negative-cropping away from the final bounds crop in config-at-end enter PiP;
            // this means that the overlay shift depends on the final bounds.
            // Note: translation is also dependent on the scaling of the parent.
            mTmpTransform.postTranslate(endBounds.width() / 2f - mOverlayHalfSize * scale,
                    endBounds.height() / 2f - mOverlayHalfSize * scale);
            atomicTx.setMatrix(mLeash, mTmpTransform, mTmpFloat9)
                    .setAlpha(mLeash, fraction < 0.5f ? 0 : (fraction - 0.5f) * 2);
        }
    }
}
