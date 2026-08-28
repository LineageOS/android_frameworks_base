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

/**
 * Defines the activity state flags used to track the lifecycle and visibility states
 * of activities within a process.
 *
 * <p>These flags are primarily written by the Window Manager (specifically within
 * {@link WindowProcessController}) to reflect the current state of the user interface
 * associated with a process. They are subsequently read by the Activity Manager
 * (specifically within {@link com.android.server.am.psc.OomAdjuster}) to calculate
 * Out-Of-Memory (OOM) adjustment scores and determine process importance.
 *
 * <p>The flags are encoded into a single integer where:
 * <ul>
 *   <li>The higher 16 bits represent specific activity states and visibility hints.
 *   <li>The lower 16 bits represent the task layer rank.
 * </ul>
 */
public final class ActivityStateFlags {
    private ActivityStateFlags() {}

    public static final int ACTIVITY_STATE_FLAG_IS_VISIBLE = 1 << 16;
    public static final int ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED = 1 << 17;
    public static final int ACTIVITY_STATE_FLAG_IS_STOPPING = 1 << 18;
    public static final int ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING = 1 << 19;
    public static final int ACTIVITY_STATE_FLAG_IS_WINDOW_VISIBLE = 1 << 20;
    public static final int ACTIVITY_STATE_FLAG_HAS_RESUMED = 1 << 21;
    public static final int ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_TASK = 1 << 22;
    public static final int ACTIVITY_STATE_FLAG_RESUMED_SPLIT_SCREEN = 1 << 23;
    /**
     * Activity state flag indicating that the process contains a resumed activity
     * in a free-resizable task that is perceptible (visible and not fully occluded).
     */
    public static final int ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE = 1 << 24;
    public static final int ACTIVITY_STATE_FLAG_VISIBLE_MULTI_WINDOW_MODE = 1 << 25;
    /**
     * Activity state flag indicating that the process contains a resumed activity
     * in a free-resizable task that is visually occluded.
     */
    public static final int ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE = 1 << 26;
    /**
     * Activity state flag indicating that the process contains a visible (or visibility
     * requested) activity that is not in pinned (PiP) windowing mode.
     */
    public static final int ACTIVITY_STATE_FLAG_HAS_VISIBLE_NOT_PINNED = 1 << 27;
    /**
     * Activity state flag indicating that the process contains an activity in a visible task
     * that is not in pinned (PiP) windowing mode.
     */
    public static final int ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_NOT_PINNED_TASK = 1 << 28;

    public static final int ACTIVITY_STATE_FLAG_MASK_MIN_TASK_LAYER = 0x0000ffff;
}
