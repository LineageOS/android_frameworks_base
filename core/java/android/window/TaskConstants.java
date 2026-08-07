/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.window;

import android.annotation.Hide;
import android.annotation.IntDef;

/**
 * Holds constants related to task managements but not suitable in {@code TaskOrganizer}.
 */
@Hide
public class TaskConstants {

    /**
     * Sizes of a z-order region assigned to child layers of task layers. Components are allowed to
     * use all values in [assigned value, assigned value + region size).
     */
    @Hide
    public static final int TASK_CHILD_LAYER_REGION_SIZE = 10000;

    /**
     * Indicates system responding to task drag resizing while app content isn't updated.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_TASK_BACKGROUND = -3 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Provides solid color letterbox background or blur effect and dimming for the wallpaper
     * letterbox background. It also listens to touches for double tap gesture for repositioning
     * letterbox.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_LETTERBOX_BACKGROUND =
            -2 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Compat UI components: reachability education, size compat restart
     * button, letterbox education, restart dialog.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_COMPAT_UI = TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Settings dialogs belonging to the task (e.g. Open by default settings dialog)
     */
    @Hide
    public static final int TASK_CHILD_LAYER_SETTINGS_DIALOG = 2 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * The starting window layer should cover the entire task but remain behind decorations.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_STARTING_WINDOW = 3 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Captions, window frames and resize handlers around task windows.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_WINDOW_DECORATIONS = 4 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Layer for transition snapshots.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_TRANSITION_SNAPSHOT =
            4 * TASK_CHILD_LAYER_REGION_SIZE + 5000;

    /**
     * Overlays the task when going into PIP w/ gesture navigation.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_RECENTS_ANIMATION_PIP_OVERLAY =
            5 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Allows other apps to add overlays on the task (i.e. game dashboard)
     */
    @Hide
    public static final int TASK_CHILD_LAYER_TASK_OVERLAY = 6 * TASK_CHILD_LAYER_REGION_SIZE;


    /**
     * Veil to cover task surface and other window decorations during resizes.
     */
    @Hide
    public static final int TASK_CHILD_LAYER_RESIZE_VEIL = 7 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * Floating menus belonging to a task (e.g. maximize menu).
     */
    @Hide
    public  static final int TASK_CHILD_LAYER_FLOATING_MENU = 8 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * The layer to use for Letterbox surfaces in Shell. Letterbox surfaces need to stay below the
     * activity layer which is 0.
     */
    @Hide
    public static final int TASK_CHILD_SHELL_LAYER_LETTERBOX_BACKGROUND =
            -1 * TASK_CHILD_LAYER_REGION_SIZE;

    /**
     * The layer to use for Letterbox spy surfaces in Shell. Letterbox spy surfaces need to stay
     * above the activity layer which is 0.
     */
    @Hide
    public static final int TASK_CHILD_SHELL_LAYER_LETTERBOX_SPY =
            TASK_CHILD_LAYER_REGION_SIZE / 10;

    /**
     * The layer to use for the rounded corners used in the Letterbox surfaces implementation
     * in Shell.
     */
    @Hide
    public static final int TASK_CHILD_SHELL_LAYER_LETTERBOX_ROUNDED_CORNERS =
            TASK_CHILD_LAYER_REGION_SIZE / 5;

    /**
     * Z-orders of task child layers other than activities, task fragments and layers interleaved
     * with them, e.g. IME windows. [-10000, 10000) is reserved for these layers.
     */
    @Hide
    @IntDef({
            TASK_CHILD_LAYER_TASK_BACKGROUND,
            TASK_CHILD_LAYER_LETTERBOX_BACKGROUND,
            TASK_CHILD_LAYER_COMPAT_UI,
            TASK_CHILD_LAYER_SETTINGS_DIALOG,
            TASK_CHILD_LAYER_STARTING_WINDOW,
            TASK_CHILD_LAYER_WINDOW_DECORATIONS,
            TASK_CHILD_LAYER_TRANSITION_SNAPSHOT,
            TASK_CHILD_LAYER_RECENTS_ANIMATION_PIP_OVERLAY,
            TASK_CHILD_LAYER_TASK_OVERLAY,
            TASK_CHILD_LAYER_RESIZE_VEIL,
            TASK_CHILD_SHELL_LAYER_LETTERBOX_BACKGROUND,
            TASK_CHILD_SHELL_LAYER_LETTERBOX_SPY
    })
    public @interface TaskChildLayer {}
}
