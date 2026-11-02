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

package com.android.server.wm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.os.InputConfig;
import android.view.InputWindowHandle;
import android.view.SurfaceControl;
import android.view.WindowManager;

import com.android.internal.annotations.VisibleForTesting;

/**
 * Creates a InputWindowHandle that catches all touches that would otherwise pass through a
 * Task.
 */
class TaskInputSink {

    private final Task mTask;
    private final String mName;

    private InputWindowHandleWrapper mInputWindowHandleWrapper;
    private SurfaceControl mSurfaceControl;

    /** The size of the last crop applied to {@link #mSurfaceControl}, or -1 if none. */
    private int mLastCropWidth = -1;
    private int mLastCropHeight = -1;

    TaskInputSink(Task task) {
        mTask = task;
        mName = Integer.toHexString(System.identityHashCode(this)) + " TaskInputSink "
                + mTask.mTaskId;
    }

    void applyChangesToSurfaceIfChanged(SurfaceControl.Transaction transaction) {
        // The sink uses replaceTouchableRegionWithCrop, so without a crop of its own its
        // touchable region is bounded only by the crop of its ancestors. The Task leash of an
        // organized Task may be left uncropped by the organizer (Shell), in which case
        // SurfaceFlinger falls back to a region much larger than the display and the sink
        // would block touches outside the Task. So the sink must bound itself to the Task.
        final Rect bounds = mTask.getBounds();
        if (bounds.isEmpty()) {
            // SurfaceFlinger treats an empty crop as no crop, so don't update the sink until the
            // Task has a size it can be bounded by.
            return;
        }
        final int width = bounds.width();
        final int height = bounds.height();
        final InputWindowHandleWrapper inputWindowHandleWrapper = getInputWindowHandleWrapper();
        if (mSurfaceControl == null) {
            mSurfaceControl = createSurface(transaction);
            resetCropCache();
            // A new surface has no input window yet, so it must be applied even if the input
            // window itself did not change (e.g. after releaseSurfaceControl()).
            inputWindowHandleWrapper.forceChange();
        }
        // Update the crop on every apply rather than only when the input window changed,
        // because the Task bounds can change without a transition (e.g. a freeform drag-resize)
        // while the sink stays touchable.
        updateCrop(transaction, width, height);
        if (inputWindowHandleWrapper.isChanged()) {
            inputWindowHandleWrapper.applyChangesToSurface(transaction, mSurfaceControl);
        }
    }

    /**
     * Crops the sink surface to the size of the Task, in Task-local coordinates. An empty crop
     * is treated as no crop by SurfaceFlinger, so this must only be called with a non-empty
     * size.
     */
    private void updateCrop(@NonNull SurfaceControl.Transaction t, int width, int height) {
        if (width == mLastCropWidth && height == mLastCropHeight) {
            return;
        }
        t.setWindowCrop(mSurfaceControl, width, height);
        mLastCropWidth = width;
        mLastCropHeight = height;
    }

    private void resetCropCache() {
        mLastCropWidth = -1;
        mLastCropHeight = -1;
    }

    private SurfaceControl createSurface(SurfaceControl.Transaction t) {
        SurfaceControl surfaceControl = mTask.makeChildSurface(null)
                .setName(mName)
                .setHidden(false)
                .setCallsite("TaskInputSink.createSurface")
                .build();
        // Put layer below all siblings (and the parent surface too)
        t.setLayer(surfaceControl, Integer.MIN_VALUE);
        return surfaceControl;
    }

    private InputWindowHandleWrapper getInputWindowHandleWrapper() {
        if (mInputWindowHandleWrapper == null) {
            mInputWindowHandleWrapper = new InputWindowHandleWrapper(createInputWindowHandle());
        }
        if (mTask.inTransition() || !mTask.isLeafTask()) {
            // Set to non-touchable, so the touch events can pass through.
            mInputWindowHandleWrapper.setInputConfigMasked(
                    InputConfig.NOT_TOUCHABLE, InputConfig.NOT_TOUCHABLE);
        } else {
            // Set to touchable, so it can block by intercepting the touch events.
            mInputWindowHandleWrapper.setInputConfigMasked(
                    InputConfig.DEFAULT, InputConfig.NOT_TOUCHABLE);
        }
        mInputWindowHandleWrapper.setDisplayId(mTask.getDisplayId());
        return mInputWindowHandleWrapper;
    }

    private InputWindowHandle createInputWindowHandle() {
        InputWindowHandle inputWindowHandle = new InputWindowHandle(null,
                mTask.getDisplayId());
        inputWindowHandle.replaceTouchableRegionWithCrop = true;
        inputWindowHandle.name = mName;
        inputWindowHandle.layoutParamsType = WindowManager.LayoutParams.TYPE_INPUT_CONSUMER;
        inputWindowHandle.ownerPid = WindowManagerService.MY_PID;
        inputWindowHandle.ownerUid = WindowManagerService.MY_UID;
        inputWindowHandle.inputConfig = InputConfig.NOT_FOCUSABLE | InputConfig.NO_INPUT_CHANNEL;
        return inputWindowHandle;
    }

    void releaseSurfaceControl() {
        if (mSurfaceControl != null) {
            mTask.getPendingTransaction().remove(mSurfaceControl);
            mSurfaceControl = null;
        }
        resetCropCache();
    }

    /**
     * Called when the Task has migrated to a new SurfaceControl. The sink surface was a child of
     * the old Task surface, which has been removed, so remove the sink surface in the same
     * transaction instead of reparenting it. The next
     * {@link #applyChangesToSurfaceIfChanged} re-creates the sink under the new Task surface,
     * with its input window and crop applied again.
     */
    void onSurfaceMigrated(@NonNull SurfaceControl.Transaction t) {
        if (mSurfaceControl != null) {
            t.remove(mSurfaceControl);
            mSurfaceControl = null;
        }
        resetCropCache();
    }

    @VisibleForTesting
    @Nullable
    SurfaceControl getSurfaceControl() {
        return mSurfaceControl;
    }

}
