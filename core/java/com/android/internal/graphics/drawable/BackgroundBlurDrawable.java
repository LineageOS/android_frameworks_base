/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.internal.graphics.drawable;

import android.annotation.ColorInt;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UiThread;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.Xfermode;
import android.graphics.drawable.Drawable;
import android.util.ArraySet;
import android.util.Log;
import android.util.LongSparseArray;
import android.view.BlurRegion;
import android.view.RoundedRectBlurRegion;
import android.view.ViewRootImpl;
import android.view.ViewTreeObserver;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * A drawable that keeps track of a blur region, pokes a hole under it, and propagates its state
 * to SurfaceFlinger.
 */
public final class BackgroundBlurDrawable extends Drawable {

    private static final String TAG = BackgroundBlurDrawable.class.getSimpleName();
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final Aggregator mAggregator;
    private final RenderNode mRenderNode;
    private final Paint mPaint = new Paint();
    private final Path mRectPath = new Path();
    private final float[] mCornerRadii = new float[8];

    private boolean mVisible = true;

    // Confined to UiThread. The values are copied into a BlurRegion, which lives on
    // RenderThread to avoid interference with UiThread updates.
    private int mBlurRadius;
    private int mAlpha = 255;

    // Do not update from UiThread. This holds the latest position for this drawable. It is used
    // by the Aggregator from RenderThread to get the final position of the blur region sent to SF
    private final Rect mRect = new Rect();
    // This is called from a thread pool. The callbacks might come out of order w.r.t. the frame
    // number, so we send a Runnable holding the actual update to the Aggregator. The Aggregator
    // can apply the update on RenderThread when processing that same frame.
    @VisibleForTesting
    public final RenderNode.PositionUpdateListener mPositionUpdateListener =
            new RenderNode.PositionUpdateListener() {
            @Override
            public void positionChanged(long frameNumber, int left, int top, int right,
                    int bottom) {
                mAggregator.onRenderNodePositionChanged(frameNumber, () -> {
                    mRect.set(left, top, right, bottom);
                });
            }

            @Override
            public void positionLost(long frameNumber) {
                mAggregator.onRenderNodePositionChanged(frameNumber, () -> {
                    mRect.setEmpty();
                });
            }
        };

    private BackgroundBlurDrawable(Aggregator aggregator) {
        mAggregator = aggregator;
        mPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
        mPaint.setColor(Color.TRANSPARENT);
        mPaint.setAntiAlias(true);
        mRenderNode = new RenderNode("BackgroundBlurDrawable");
        mRenderNode.addPositionUpdateListener(mPositionUpdateListener);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (mRectPath.isEmpty() || !isVisible() || getAlpha() == 0) {
            return;
        }

        canvas.drawPath(mRectPath, mPaint);
        if (canvas.isHardwareAccelerated()) {
            canvas.drawRenderNode(mRenderNode);
        }
    }

    /**
     * Color that will be alpha blended on top of the blur.
     */
    public void setColor(@ColorInt int color) {
        mPaint.setColor(color);
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (changed) {
            mVisible = visible;
            mAggregator.onBlurDrawableUpdated(this);
        }
        return changed;
    }

    @Override
    public void setAlpha(int alpha) {
        if (mAlpha != alpha) {
            mAlpha = alpha;
            invalidateSelf();
            mAggregator.onBlurDrawableUpdated(this);
        }
    }

    @Override
    public int getAlpha() {
        return mAlpha;
    }

    /**
     * Set the {@link Xfermode} for the drawable.
     */
    public void setXfermode(@Nullable Xfermode xfermode) {
        mPaint.setXfermode(xfermode);
    }

    /**
     * Blur radius in pixels.
     */
    public void setBlurRadius(int blurRadius) {
        if (mBlurRadius != blurRadius) {
            mBlurRadius = blurRadius;
            invalidateSelf();
            mAggregator.onBlurDrawableUpdated(this);
        }
    }

    /**
     * Sets the corner radius, in degrees.
     */
    public void setCornerRadius(float cornerRadius) {
        setCornerRadius(cornerRadius, cornerRadius, cornerRadius, cornerRadius);
    }

    /**
     * Sets the corner radius in degrees.
     * @param cornerRadiusTL top left radius.
     * @param cornerRadiusTR top right radius.
     * @param cornerRadiusBL bottom left radius.
     * @param cornerRadiusBR bottom right radius.
     */
    public void setCornerRadius(float cornerRadiusTL, float cornerRadiusTR, float cornerRadiusBL,
            float cornerRadiusBR) {
        setCornerRadius(cornerRadiusTL, cornerRadiusTL, cornerRadiusTR, cornerRadiusTR,
                cornerRadiusBL, cornerRadiusBL, cornerRadiusBR, cornerRadiusBR);
    }

    /**
     * Sets the corner radius in degrees.
     * @param cornerRadiusTLX top left radius X.
     * @param cornerRadiusTLY top left radius Y.
     * @param cornerRadiusTRX top right radius X.
     * @param cornerRadiusTRY top right radius Y.
     * @param cornerRadiusBLX bottom left radius X.
     * @param cornerRadiusBLY bottom left radius Y.
     * @param cornerRadiusBRX bottom right radius X.
     * @param cornerRadiusBRY bottom right radius Y.
     */
    public void setCornerRadius(float cornerRadiusTLX, float cornerRadiusTLY,
            float cornerRadiusTRX, float cornerRadiusTRY, float cornerRadiusBLX,
            float cornerRadiusBLY, float cornerRadiusBRX, float cornerRadiusBRY) {
        if (mCornerRadii[0] != cornerRadiusTLX
                || mCornerRadii[1] != cornerRadiusTLY
                || mCornerRadii[2] != cornerRadiusTRX
                || mCornerRadii[3] != cornerRadiusTRY
                || mCornerRadii[4] != cornerRadiusBLX
                || mCornerRadii[5] != cornerRadiusBLY
                || mCornerRadii[6] != cornerRadiusBRX
                || mCornerRadii[7] != cornerRadiusBRY) {
            mCornerRadii[0] = cornerRadiusTLX;
            mCornerRadii[1] = cornerRadiusTLY;
            mCornerRadii[2] = cornerRadiusTRX;
            mCornerRadii[3] = cornerRadiusTRY;
            mCornerRadii[4] = cornerRadiusBLX;
            mCornerRadii[5] = cornerRadiusBLY;
            mCornerRadii[6] = cornerRadiusBRX;
            mCornerRadii[7] = cornerRadiusBRY;
            updatePath();
            invalidateSelf();
            mAggregator.onBlurDrawableUpdated(this);
        }
    }

    @Override
    public void setBounds(int left, int top, int right, int bottom) {
        super.setBounds(left, top, right, bottom);
        mRenderNode.setPosition(left, top, right, bottom);
        updatePath();
    }

    private void updatePath() {
        mRectPath.reset();
        if (getAlpha() == 0 || !isVisible()) {
            return;
        }
        Rect bounds = getBounds();
        mRectPath.addRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, mCornerRadii,
                Path.Direction.CW);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        throw new IllegalArgumentException("not implemented");
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public String toString() {
        return "BackgroundBlurDrawable{"
            + "blurRadius=" + mBlurRadius
            + ", corners=" + Arrays.toString(mCornerRadii)
            + ", alpha=" + mAlpha
            + ", visible=" + mVisible
            + "}";
    }

    /**
     * Responsible for keeping track of all blur regions of a {@link ViewRootImpl} and posting a
     * message when it's time to propagate them.
     */
    public static final class Aggregator {
        private final Object mRtLock = new Object();
        // Maintains a list of all *visible* blur drawables. Confined to  UI thread
        private final ArraySet<BackgroundBlurDrawable> mDrawables = new ArraySet();
        @GuardedBy("mRtLock")
        private final LongSparseArray<ArraySet<Runnable>> mFrameRtUpdates = new LongSparseArray();
        @GuardedBy("mRtLock")
        private long mLastFrameNumber = 0;
        @GuardedBy("mRtLock")
        private BackgroundBlurDrawable[] mLastFrameDrawables = new BackgroundBlurDrawable[0];
        @GuardedBy("mRtLock")
        private BlurRegion[] mLastFrameBlurRegions = new BlurRegion[0];
        private final ViewRootImpl mViewRoot;
        private BackgroundBlurDrawable[] mDrawablesForFrame = new BackgroundBlurDrawable[0];
        private BlurRegion[] mBlurRegionsForFrame = new BlurRegion[0];
        private boolean mHasUiUpdates;
        private ViewTreeObserver.OnPreDrawListener mOnPreDrawListener;

        public Aggregator(ViewRootImpl viewRoot) {
            mViewRoot = viewRoot;
        }

        /**
         * Creates a blur region with default radius.
         */
        public BackgroundBlurDrawable createBackgroundBlurDrawable(Context context) {
            BackgroundBlurDrawable drawable = new BackgroundBlurDrawable(this);
            drawable.setBlurRadius(context.getResources().getDimensionPixelSize(
                    R.dimen.default_background_blur_radius));
            return drawable;
        }

        /**
         * Called when a BackgroundBlurDrawable has been updated
         */
        @UiThread
        void onBlurDrawableUpdated(BackgroundBlurDrawable drawable) {
            final boolean shouldBeDrawn =
                    drawable.mAlpha > 0 && drawable.mBlurRadius > 0 && drawable.mVisible;
            final boolean isDrawn = mDrawables.contains(drawable);
            if (shouldBeDrawn) {
                mHasUiUpdates = true;
                if (!isDrawn) {
                    mDrawables.add(drawable);
                    if (DEBUG) {
                        Log.d(TAG, "Add " + drawable);
                    }
                } else {
                    if (DEBUG) {
                        Log.d(TAG, "Update " + drawable);
                    }
                }
            } else if (!shouldBeDrawn && isDrawn) {
                mHasUiUpdates = true;
                mDrawables.remove(drawable);
                if (DEBUG) {
                    Log.d(TAG, "Remove " + drawable);
                }
            }

            if (mOnPreDrawListener == null && mViewRoot.getView() != null
                    && hasRegions()) {
                registerPreDrawListener();

                if (mHasUiUpdates) {
                    mViewRoot.getView().invalidate();
                }
            }
        }

        private void registerPreDrawListener() {
            mOnPreDrawListener = () -> {
                final boolean hasUiUpdates = hasUpdates();

                if (hasUiUpdates || hasRegions()) {
                    updateSnapshotsForRT();
                    final BackgroundBlurDrawable[] drawablesForNextFrame =
                            getDrawablesSnapshotForRT();
                    final BlurRegion[] blurRegionsForNextFrame = getBlurRegionsCopyForRT();

                    mViewRoot.registerRtFrameCallback(frame -> {
                        synchronized (mRtLock) {
                            mLastFrameNumber = frame;
                            mLastFrameDrawables = drawablesForNextFrame;
                            mLastFrameBlurRegions = blurRegionsForNextFrame;
                            handleDispatchBlurTransactionLocked(
                                    frame, drawablesForNextFrame, blurRegionsForNextFrame,
                                    hasUiUpdates);
                        }
                    });
                }
                if (!hasRegions() && mViewRoot.getView() != null) {
                    mViewRoot.getView().getViewTreeObserver()
                            .removeOnPreDrawListener(mOnPreDrawListener);
                    mOnPreDrawListener = null;
                }
                return true;
            };

            mViewRoot.getView().getViewTreeObserver().addOnPreDrawListener(mOnPreDrawListener);
        }

        // Called from a thread pool
        void onRenderNodePositionChanged(long frameNumber, Runnable update) {
            // One of the blur region's position has changed, so we have to send an updated list
            // of blur regions to SurfaceFlinger for this frame.
            synchronized (mRtLock) {
                ArraySet<Runnable> frameRtUpdates = mFrameRtUpdates.get(frameNumber);
                if (frameRtUpdates == null) {
                    frameRtUpdates = new ArraySet<>();
                    mFrameRtUpdates.put(frameNumber, frameRtUpdates);
                }
                frameRtUpdates.add(update);

                if (mLastFrameNumber == frameNumber) {
                    // The transaction for this frame has already been sent, so we have to manually
                    // trigger sending a transaction here in order to apply this position update
                    handleDispatchBlurTransactionLocked(frameNumber, mLastFrameDrawables,
                            mLastFrameBlurRegions, true);
                }
            }

        }

        /**
         * @return true if there are any updates that need to be sent to SF
         */
        @UiThread
        public boolean hasUpdates() {
            return mHasUiUpdates;
        }

        /**
         * @return true if there are any visible blur regions
         */
        @UiThread
        public boolean hasRegions() {
            return mDrawables.size() > 0;
        }

        /**
         * Updates the drawables snapshot and blur regions copy for RenderThread if there are
         * UI updates, and clears the UI update flag.
         */
        private static final RectF EMPTY_RECT_F = new RectF();

        @UiThread
        @VisibleForTesting
        public void updateSnapshotsForRT() {
            if (mHasUiUpdates) {
                final int size = mDrawables.size();
                mDrawablesForFrame = new BackgroundBlurDrawable[size];
                mBlurRegionsForFrame = new BlurRegion[size];
                for (int i = 0; i < size; i++) {
                    BackgroundBlurDrawable drawable = mDrawables.valueAt(i);
                    mDrawablesForFrame[i] = drawable;
                    mBlurRegionsForFrame[i] = new RoundedRectBlurRegion(EMPTY_RECT_F,
                            drawable.mCornerRadii, drawable.mAlpha / 255f, drawable.mBlurRadius);
                }
                mHasUiUpdates = false;
            }
        }

        /**
         * Returns a snapshot of all currently visible {@link BackgroundBlurDrawable}s for
         * RenderThread.
         *
         * <p>Note that the drawable instances themselves are not deep-copied. This is thread-safe
         * because UI-mutable properties (blur radius, alpha) are separately deep-copied into
         * {@link BlurRegion}s via {@link #getBlurRegionsCopyForRT()}, while RenderThread only
         * accesses {@code mRect}, which is updated strictly on RenderThread itself.
         *
         * @return an array of all currently visible {@link BackgroundBlurDrawable}s for
         * RenderThread
         */
        @UiThread
        public BackgroundBlurDrawable[] getDrawablesSnapshotForRT() {
            return mDrawablesForFrame;
        }

        /**
         * @return an array of BlurRegions, which are holding a copy of the information in
         *         all the currently visible BackgroundBlurDrawables
         */
        @UiThread
        public BlurRegion[] getBlurRegionsCopyForRT() {
            return mBlurRegionsForFrame;
        }

        /**
         * Called on RenderThread.
         *
         * @return true if it is necessary to send an update to Sf this frame
         */
        @GuardedBy("mRtLock")
        @VisibleForTesting
        public ArrayList<BlurRegion> getBlurRegionsForFrameLocked(long frameNumber,
                BackgroundBlurDrawable[] drawablesForFrame,
                BlurRegion[] blurRegionsForFrame, boolean forceUpdate) {
            if (!forceUpdate && (mFrameRtUpdates.size() == 0
                        || mFrameRtUpdates.keyAt(0) > frameNumber)) {
                return null;
            }

            // mFrameRtUpdates holds position updates coming from a thread pool span from
            // RenderThread. At this point, all position updates for frame frameNumber should
            // have been added to mFrameRtUpdates.
            // Here, we apply all updates for frames <= frameNumber in case some previous update
            // has been missed. This also protects mFrameRtUpdates from memory leaks.
            while (mFrameRtUpdates.size() != 0 && mFrameRtUpdates.keyAt(0) <= frameNumber) {
                final ArraySet<Runnable> frameUpdates = mFrameRtUpdates.valueAt(0);
                mFrameRtUpdates.removeAt(0);
                for (int i = 0; i < frameUpdates.size(); i++) {
                    frameUpdates.valueAt(i).run();
                }
            }

            final int size = drawablesForFrame.length;
            if (DEBUG) {
                Log.d(TAG, "Might dispatch blur regions, regions count: "
                        + blurRegionsForFrame.length + ", drawables count: "
                        + size);
            }
            ArrayList<BlurRegion> filteredBlurRegions =
                    new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                BackgroundBlurDrawable drawable = drawablesForFrame[i];
                BlurRegion blurRegion = blurRegionsForFrame[i];
                if (!drawable.mRect.isEmpty() && blurRegion != null) {
                    // UI thread copied the style attributes (radius, alpha) into blurRegion;
                    // now on RenderThread, update its bounds with the latest mRect position.
                    RoundedRectBlurRegion roundedRectRegion = (RoundedRectBlurRegion) blurRegion;
                    roundedRectRegion.setBounds(new RectF(drawable.mRect));
                    filteredBlurRegions.add(roundedRectRegion);
                    if (DEBUG) {
                        Log.d(TAG, "Region: bounds=" + roundedRectRegion.getBounds()
                                + " radius=" + roundedRectRegion.getBlurRadius()
                                + " alpha=" + roundedRectRegion.getAlpha()
                                + " corners=" + java.util.Arrays.toString(
                                        roundedRectRegion.getCornerRadii()));
                    }
                }
            }
            if (DEBUG) {
                Log.d(TAG, "Dispatching " + filteredBlurRegions.size() + " blur regions:");
            }

            return filteredBlurRegions;
        }

        /**
         * Dispatch all blur regions if there are any ui or position updates for that frame.
         */
        @GuardedBy("mRtLock")
        private void handleDispatchBlurTransactionLocked(long frameNumber,
                BackgroundBlurDrawable[] drawables, BlurRegion[] blurRegions,
                boolean forceUpdate) {
            ArrayList<BlurRegion> filteredBlurRegions =
                    getBlurRegionsForFrameLocked(frameNumber, drawables, blurRegions, forceUpdate);
            if (filteredBlurRegions != null) {
                mViewRoot.dispatchBlurRegions(filteredBlurRegions, frameNumber);
            }
        }
    }
}
