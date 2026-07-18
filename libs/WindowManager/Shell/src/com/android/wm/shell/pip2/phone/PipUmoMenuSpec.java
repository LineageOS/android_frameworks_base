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

package com.android.wm.shell.pip2.phone;

/**
 * Specification class that determines the layout and visibility configurations for the
 * Picture-in-Picture (PiP) User Media Output (UMO) menu based on dimensions and display density.
 */
class PipUmoMenuSpec {

    private static final int BREAKPOINT_LANDSCAPE_SCRUBBER_WIDTH_DP = 320;
    private static final int BREAKPOINT_LANDSCAPE_MIN_WIDTH_DP = 284;
    private static final int BREAKPOINT_PORTRAIT_MIN_WIDTH_DP = 144;
    private static final int BREAKPOINT_PORTRAIT_MID_WIDTH_DP = 212;

    private boolean mIsScrubberVisible;
    private boolean mIsStartAligned;
    private int mMaxRegularActionsCount;
    private boolean mIsPrimaryActionCentered;

    /**
     * Updates the layout specification based on the current PiP window dimensions and density.
     *
     * @param width   the PiP window width in pixels
     * @param height  the PiP window height in pixels
     * @param density the display density scale factor (pixels per dp)
     */
    void update(int width, int height, float density) {
        float widthDp = width / (density > 0 ? density : 1f);
        boolean isLandscape = width > height;

        if (isLandscape) {
            mIsScrubberVisible = widthDp >= BREAKPOINT_LANDSCAPE_SCRUBBER_WIDTH_DP;
            mIsStartAligned = widthDp < BREAKPOINT_LANDSCAPE_SCRUBBER_WIDTH_DP;
            mIsPrimaryActionCentered = false;

            if (widthDp < BREAKPOINT_LANDSCAPE_MIN_WIDTH_DP) {
                mMaxRegularActionsCount = 1;
            } else {
                mMaxRegularActionsCount = Integer.MAX_VALUE;
            }
        } else {
            // Portrait: height >= width
            mIsScrubberVisible = false;
            mIsStartAligned = false;

            if (widthDp < BREAKPOINT_PORTRAIT_MIN_WIDTH_DP) {
                mMaxRegularActionsCount = 0;
                mIsPrimaryActionCentered = true;
            } else if (widthDp < BREAKPOINT_PORTRAIT_MID_WIDTH_DP) {
                mMaxRegularActionsCount = 1;
                mIsPrimaryActionCentered = false;
            } else {
                mMaxRegularActionsCount = Integer.MAX_VALUE;
                mIsPrimaryActionCentered = false;
            }
        }
    }

    /**
     * Returns whether the media scrubber view should be visible.
     *
     * @return {@code true} if the scrubber should be shown, {@code false} otherwise
     */
    boolean isScrubberVisible() {
        return mIsScrubberVisible;
    }

    /**
     * Returns whether the non-primary actions in the bottom row should be start/left-aligned.
     *
     * @return {@code true} if the actions container should achieve start/left alignment,
     *         {@code false} otherwise
     */
    boolean isStartAligned() {
        return mIsStartAligned;
    }

    /**
     * Returns the maximum number of regular (non-primary) actions to display in the bottom row.
     *
     * @return the maximum regular actions count
     */
    int getMaxRegularActionsCount() {
        return mMaxRegularActionsCount;
    }

    /**
     * Returns whether the primary action should be centered at the bottom.
     *
     * @return {@code true} if the primary action should be centered, {@code false} otherwise
     */
    boolean isPrimaryActionCentered() {
        return mIsPrimaryActionCentered;
    }
}
