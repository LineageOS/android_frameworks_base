/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.wm.flicker.testapp;

import android.content.ComponentName;

public class ActivityOptions {
    public static final String FLICKER_APP_PACKAGE = "com.android.server.wm.flicker.testapp";

    public static class SimpleActivity {
        public static final String LABEL = "SimpleActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".SimpleActivity");
    }

    public static class AppToWebActivity {
        public static final String LABEL = "AppToWebActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".AppToWebActivity");
    }

    public static class SeamlessRotation {
        public static final String LABEL = "SeamlessRotationActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".SeamlessRotationActivity");

        public static final String EXTRA_STARVE_UI_THREAD = "StarveUiThread";
    }

    public static class Ime {
        public static class Default {
            public static final String LABEL = "ImeActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ImeActivity");

            /** Intent action used to finish the test activity. */
            public static final String ACTION_FINISH_ACTIVITY =
                    FLICKER_APP_PACKAGE + ".ImeActivity.FINISH_ACTIVITY";

            /** Intent action used to start a {@link DialogThemedActivity}. */
            public static final String ACTION_START_DIALOG_THEMED_ACTIVITY =
                    FLICKER_APP_PACKAGE + ".ImeActivity.START_DIALOG_THEMED_ACTIVITY";

            /** Intent action used to toggle activity orientation. */
            public static final String ACTION_TOGGLE_ORIENTATION =
                    FLICKER_APP_PACKAGE + ".ImeActivity.TOGGLE_ORIENTATION";

            /** Intent action used to start an adjacent activity to start split screen. */
            public static final String ACTION_START_ADJACENT_ACTIVITY =
                    FLICKER_APP_PACKAGE + ".ImeActivity.START_ADJACENT_ACTIVITY";
        }

        public static class AutoFocusActivity {
            public static final String LABEL = "ImeAppAutoFocus";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ImeActivityAutoFocus");
            public static final String RES_ID_IME_BOTTOM_INSET = "ime_bottom_inset";
        }

        public static class StateInitializeActivity {
            public static final String LABEL = "ImeStateInitializeActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ImeStateInitializeActivity");
        }

        public static class EditorPopupDialogActivity {
            public static final String LABEL = "ImeEditorPopupDialogActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ImeEditorPopupDialogActivity");
        }
    }

    public static class TrampolineStartActivity {
        public static final String LABEL = "TrampolineStartActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".TrampolineStartActivity");
    }

    public static class TrampolineFinishActivity {
        public static final String LABEL = "TrampolineFinishActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".TrampolineFinishActivity");
    }

    public static class NonResizeableActivity {
        public static final String LABEL = "NonResizeableActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".NonResizeableActivity");
    }

    public static class NonResizeablePortraitActivity {
        public static final String LABEL = "NonResizeablePortraitActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".NonResizeablePortraitActivity");
    }

    public static class NonResizeableFixedAspectRatioPortraitActivity {
        public static final String LABEL = "NonResizeableFixedAspectRatioPortraitActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".NonResizeableFixedAspectRatioPortraitActivity");
    }

    public static class StartMediaProjectionActivity {
        public static final String LABEL = "StartMediaProjectionActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".StartMediaProjectionActivity");
    }

    public static class PortraitImmersiveActivity {
        public static final String LABEL = "PortraitImmersiveActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".PortraitImmersiveActivity");
    }

    public static class TransparentActivity {
        public static final String LABEL = "TransparentActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".TransparentActivity");
    }

    public static class LaunchTransparentActivity {
        public static final String LABEL = "LaunchTransparentActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".LaunchTransparentActivity");
    }

    public static class DialogThemedActivity {
        public static final String LABEL = "DialogThemedActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".DialogThemedActivity");
    }

    public static class PortraitOnlyActivity {
        public static final String LABEL = "PortraitOnlyActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".PortraitOnlyActivity");
        public static final String EXTRA_FIXED_ORIENTATION = "fixed_orientation";
    }

    public static class MoveToBackOnBackPressedActivity {
        public static final String LABEL = "MoveToBackOnBackPressedActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".MoveToBackOnBackPressedActivity");
    }

    public static class ActivityEmbedding {
        public static class MainActivity {
            public static final String LABEL = "ActivityEmbeddingMainActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingMainActivity");
        }

        public static class SecondaryActivity {
            public static final String LABEL = "ActivityEmbeddingSecondaryActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingSecondaryActivity");
        }

        public static class ThirdActivity {
            public static final String LABEL = "ActivityEmbeddingThirdActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingThirdActivity");
        }

        public static class AlwaysExpandActivity {
            public static final String LABEL = "ActivityEmbeddingAlwaysExpandActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ActivityEmbeddingAlwaysExpandActivity");
        }

        public static class PlaceholderPrimaryActivity {
            public static final String LABEL = "ActivityEmbeddingPlaceholderPrimaryActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingPlaceholderPrimaryActivity");
        }

        public static class PlaceholderSecondaryActivity {
            public static final String LABEL = "ActivityEmbeddingPlaceholderSecondaryActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingPlaceholderSecondaryActivity");
        }

        public static class TrampolineActivity {
            public static final String LABEL = "ActivityEmbeddingTrampolineActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".ActivityEmbeddingTrampolineActivity");
        }
    }

    public static class Notification {
        public static final String LABEL = "NotificationActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".NotificationActivity");
    }

    public static class Share {
        public static final String LABEL = "ShareActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ShareActivity");
    }

    public static class Mail {
        public static final String LABEL = "MailActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".MailActivity");
    }

    public static class ShowWhenLockedActivity {
        public static final String LABEL = "ShowWhenLockedActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ShowWhenLockedActivity");
    }

    public static class LaunchNewTask {
        public static final String LABEL = "LaunchNewTaskActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".LaunchNewTaskActivity");

        public static final String RES_ID_NEW_MULTIPLE_TASK_BUTTON = "launch_new_task";
        public static final String RES_ID_NEW_TASK_RECYCLE_IF_POSSIBLE_BUTTON =
                "launch_new_task_with_recycle_if_possible";
        public static final String RES_ID_NEW_BROWSER_BUTTON = "launch_new_browser";
    }

    public static class Game {
        public static final String LABEL = "GameActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".GameActivity");
    }

    public static class LaunchNewActivity {
        public static final String LABEL = "LaunchNewActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".LaunchNewActivity");

        public static final String RES_ID_LAUNCH_SECOND_ACTIVITY_BUTTON = "launch_second_activity";
    }

    public static class TransferSplashscreenActivity {
        public static final String LABEL = "TransferSplashscreenActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".TransferSplashscreenActivity");
    }

    public static class Pip {
        // Test App > Pip Activity
        public static final String LABEL = "PipActivity";
        public static final String MENU_ACTION_NO_OP = "No-Op";
        public static final String MENU_ACTION_ON = "On";
        public static final String MENU_ACTION_OFF = "Off";
        public static final String MENU_ACTION_CLEAR = "Clear";

        // Intent action that this activity dynamically registers to enter picture-in-picture
        public static final String ACTION_ENTER_PIP =
                FLICKER_APP_PACKAGE + ".PipActivity.ENTER_PIP";
        // Intent action that this activity dynamically registers to set requested orientation.
        // Will apply the oriention to the value set in the EXTRA_FIXED_ORIENTATION extra.
        public static final String ACTION_SET_REQUESTED_ORIENTATION =
                FLICKER_APP_PACKAGE + ".PipActivity.SET_REQUESTED_ORIENTATION";

        // Calls enterPictureInPicture() on creation
        public static final String EXTRA_ENTER_PIP = "enter_pip";
        // Sets the fixed orientation (can be one of {@link ActivityInfo.ScreenOrientation}
        public static final String EXTRA_PIP_ORIENTATION = "fixed_orientation";
        // Adds a click listener to finish this activity when it is clicked
        public static final String EXTRA_TAP_TO_FINISH = "tap_to_finish";

        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".PipActivity");
    }

    public static class BottomHalfPip {
        public static final String LAUNCHING_APP_LABEL = "BottomHalfPipLaunchingActivity";
        // Test App > Bottom Half PIP Activity
        public static final String LABEL = "BottomHalfPipActivity";

        // Use the bottom half layout for PIP Activity
        public static final String EXTRA_BOTTOM_HALF_LAYOUT = "bottom_half";

        public static final ComponentName LAUNCHING_APP_COMPONENT = new ComponentName(
                FLICKER_APP_PACKAGE, FLICKER_APP_PACKAGE + ".BottomHalfPipLaunchingActivity");

        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".BottomHalfPipActivity");
    }

    public static class SplitScreen {
        public static class Primary {
            public static final String LABEL = "SplitScreenPrimaryActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".SplitScreenActivity");

            public static final String EXTRA_LAUNCH_ADJACENT = "launch_adjacent";
        }

        public static class Secondary {
            public static final String LABEL = "SplitScreenSecondaryActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".SplitScreenSecondaryActivity");
        }
    }

    public static class Bubbles {
        public static class LaunchBubble {
            public static final String LABEL = "LaunchBubbleActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".LaunchBubbleActivity");
        }

        public static class BubbleActivity {
            public static final String LABEL = "BubbleActivity";
            public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                    FLICKER_APP_PACKAGE + ".BubbleActivity");
        }
    }

    public static class ScrollToFinish {
        public static final String LABEL = "ScrollToFinishActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ScrollToFinishActivity");
    }

    public static final String GAME_ACTIVITY_LAUNCHER_NAME = "GameApp";
    public static final ComponentName GAME_ACTIVITY_COMPONENT_NAME =
            new ComponentName(FLICKER_APP_PACKAGE, FLICKER_APP_PACKAGE + ".GameActivity");

    public static final ComponentName ASSISTANT_SERVICE_COMPONENT_NAME =
            new ComponentName(
                    FLICKER_APP_PACKAGE, FLICKER_APP_PACKAGE + ".AssistantInteractionService");

    public static class ImmersiveActivity {
        public static final String LABEL = "ImmersiveActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ImmersiveActivity");
    }

    public static class StaticShortcutsActivity {
        public static final String LABEL = "Static Shortcuts";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".StaticShortcutsActivity");

        public static class Shortcuts {
            public static final String LAUNCH_SSA = "Open SSA";
        }
    }

    public static class RequestFullscreenModeActivity {
        public static final String LABEL = "RequestFullscreenModeActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".RequestFullscreenModeActivity");
    }

    public static class ClickToFinishActivity {
        public static final String LABEL = "ClickToFinishActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".ClickToFinishActivity");

        public static final String RES_ID_FINISH_BUTTON = "finish_self";
    }

    public static class WebIntentActivity {
        public static final String LABEL = "WebIntentActivity";
        public static final ComponentName COMPONENT = new ComponentName(FLICKER_APP_PACKAGE,
                FLICKER_APP_PACKAGE + ".WebIntentActivity");
        public static final String URL = "https://www.android.com";
    }
}
