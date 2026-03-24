/*
 * Copyright 2024 The Android Open Source Project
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

package com.android.server.input;

import static android.hardware.input.InputGestureData.createKeyTrigger;
import static android.view.flags.Flags.enableGlobalKeyboardWindowNavigation;

import static com.android.hardware.input.Flags.enableContextualInputTrigger;
import static com.android.hardware.input.Flags.enableContextualCursorDesktopEntrypoints;
import static com.android.hardware.input.Flags.enableNotesRoleBookmarksKbShortcut;
import static com.android.hardware.input.Flags.enableContextualSearchDesktopEntrypoints;
import static com.android.hardware.input.Flags.enableCloseWindowMetaWBugfix;
import static com.android.hardware.input.Flags.enableSelectToSpeakKeyGestures;
import static com.android.hardware.input.Flags.keyboardBacklightShortcuts;
import static com.android.hardware.input.Flags.metaQuestionsShortcut;
import static com.android.window.flags.Flags.enableHomeScreenPeeking;
import static com.android.window.flags.Flags.enableKeyboardShortcutMoveFocusedWindowToDesk;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.role.RoleManager;
import android.content.Context;
import android.hardware.input.CustomizationAction;
import android.hardware.input.CustomizationTrigger;
import android.hardware.input.InputGestureData;
import android.hardware.input.InputManager;
import android.hardware.input.KeyGestureEvent;
import android.util.IndentingPrintWriter;
import android.util.LongSparseArray;
import android.util.SparseArray;
import android.view.KeyEvent;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * A thread-safe component of {@link InputManagerService} responsible for managing pre-defined input
 * gestures and custom gestures defined by other system components using Input APIs.
 */
final class InputGestureManager {
    private static final String TAG = "InputGestureManager";

    private static final int KEY_GESTURE_META_MASK =
            KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON
                    | KeyEvent.META_META_ON;

    private final Context mContext;

    private static final Object mGestureLock = new Object();
    @GuardedBy("mGestureLock")
    private final SparseArray<Map<InputGestureData.Trigger, InputGestureData>>
            mCustomInputGestures = new SparseArray<>();

     /**
      * Cache of peripheral customizations configured by users.
      *
      * The structure is a three-level nested map representing:
      * <code>UserId -> { DeviceId -> { PackedTriggerKey -> CustomizationAction } }</code>
      *
      *   - Outer key (int): The {@code userId} of the user who configured the
      *       customizations, ensuring isolation between different profiles.
      *   - Middle key (int): The {@code deviceId} of the peripheral device (e.g.,
      *       a specific mouse or keyboard) for which the customizations are registered.
      *   - Inner key (long): A packed key representing the input trigger. It is
      *       constructed using {@link #makePeripheralTriggerKey(int, int)}, which packs the trigger
      *       type (e.g., {@code TRIGGER_TYPE_BUTTON} or {@code TRIGGER_TYPE_KEY}) in the high 32
      *       bits, and the trigger code (e.g., button state code or keycode) in the low 32 bits.
      *   - Value: The {@link CustomizationAction} (such as {@code SimpleCustomizationAction}
      *       or {@code AppCustomizationAction}) to execute when the trigger is activated.
      *
      */
    // TODO(b/516220176): Unify with non-peripheral handling.
    @GuardedBy("mGestureLock")
    private final SparseArray<SparseArray<LongSparseArray<CustomizationAction>>>
            mPeripheralCustomizations = new SparseArray<>();

    @GuardedBy("mGestureLock")
    private final Map<InputGestureData.Trigger, InputGestureData> mSystemShortcuts =
            new HashMap<>();

    @GuardedBy("mGestureLock")
    private final Set<InputGestureData.Trigger> mBlockListedTriggers = new HashSet<>(Set.of(
            createKeyTrigger(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_SPACE,
                    KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Z,
                    KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Y, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_LANGUAGE_SWITCH, KeyEvent.META_SHIFT_ON)
    ));

    public InputGestureManager(Context context) {
        mContext = context;
    }

    public void init(List<InputGestureData> bookmarks) {
        initSystemShortcuts();
        blockListBookmarkedTriggers(bookmarks);
    }

    private void initSystemShortcuts() {
        // Initialize all system shortcuts
        List<InputGestureData> systemShortcuts = new ArrayList<>(List.of(
                createKeyGesture(
                        KeyEvent.KEYCODE_SPACE,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_ASSISTANT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                // Sequence of keys generated by the Copilot key.
                createKeyGesture(
                        KeyEvent.KEYCODE_F23,
                        KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_ASSISTANT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_H,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_HOME,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_HOME,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_I,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_SYSTEM_SETTINGS,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_L,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LOCK_SCREEN,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_N,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_NOTIFICATION_PANEL,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_S,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_SCREENSHOT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DEL,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_ESCAPE,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MULTI_WINDOW_NAVIGATION,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_DESKTOP_MODE,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_LEFT,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_RIGHT,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_SLASH,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_OPEN_SHORTCUT_HELPER,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_TAB,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_RECENT_APPS,
                        /* allowCaptureByFocusedWindow = */true
                )
        ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_DEL,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TRIGGER_BUG_REPORT,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_D,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_TO_NEXT_DISPLAY,
                        /* allowCaptureByFocusedWindow = */false
                ));
        if (enableSelectToSpeakKeyGestures()) {
            systemShortcuts.add(
                    createKeyGesture(KeyEvent.KEYCODE_S,
                            KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_I,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(KeyEvent.KEYCODE_M,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(KeyEvent.KEYCODE_T,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_V,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_LEFT_BRACKET,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SNAP_LEFT_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_RIGHT_BRACKET,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SNAP_RIGHT_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_EQUALS,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAXIMIZE_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_MINUS,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MINIMIZE_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_3,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_4,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_5,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_6,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_LEFT_BRACKET,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SWITCH_TO_PREVIOUS_DESK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_RIGHT_BRACKET,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SWITCH_TO_NEXT_DESK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        if (enableKeyboardShortcutMoveFocusedWindowToDesk()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_LEFT_BRACKET,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_FOCUSED_TASK_TO_PREVIOUS_DESK,
                            /* allowCaptureByFocusedWindow = */false
                    ));
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_RIGHT_BRACKET,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_FOCUSED_TASK_TO_NEXT_DESK,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        if (enableCloseWindowMetaWBugfix()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_W,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_QUIT_FOCUSED_DESKTOP_TASK,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        } else {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_W,
                            KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_QUIT_FOCUSED_DESKTOP_TASK,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_Q,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_QUICK_SETTINGS_PANEL,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_S,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_PARTIAL_SCREENSHOT,
                        /* allowCaptureByFocusedWindow = */true
                ));
        if (keyboardBacklightShortcuts()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BRIGHTNESS_UP,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_UP,
                            /* allowCaptureByFocusedWindow = */false
                    ));
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_DOWN,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        if (enableContextualSearchDesktopEntrypoints()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_A,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_CONTEXTUAL_SEARCH,
                            /* allowCaptureByFocusedWindow= */ true));
        }
        if (!enableNotesRoleBookmarksKbShortcut()) {
            if (mContext.getSystemService(
                            RoleManager.class).isRoleAvailable(RoleManager.ROLE_NOTES)) {
                systemShortcuts.add(
                        createKeyGesture(
                                KeyEvent.KEYCODE_N,
                                KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                                KeyGestureEvent.KEY_GESTURE_TYPE_OPEN_NOTES,
                                /* allowCaptureByFocusedWindow = */true
                        ));
            }
        }
        if (enableContextualInputTrigger()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_K,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_CONTEXTUAL_INPUT,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        if (enableContextualCursorDesktopEntrypoints()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_G,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_CONTEXTUAL_CURSOR,
                            /* allowCaptureByFocusedWindow= */ true));
        }
        if (enableHomeScreenPeeking()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_V,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_PEEK,
                            /* allowCaptureByFocusedWindow = */ false
                    ));
        }
        if (enableGlobalKeyboardWindowNavigation()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS,
                            /* allowCaptureByFocusedWindow = */ true
                    ));
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BACK,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS_REVERSE,
                            /* allowCaptureByFocusedWindow = */ true
                    ));
        }
        if (metaQuestionsShortcut()
                && !mContext.getResources().getString(
                        com.android.internal.R.string.config_defaultHelpPackage).isEmpty()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_SLASH,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_HELP,
                            /* allowCaptureByFocusedWindow = */ true
                    ));
        }
        synchronized (mGestureLock) {
            for (InputGestureData systemShortcut : systemShortcuts) {
                mSystemShortcuts.put(systemShortcut.getTrigger(), systemShortcut);
            }
        }
    }

    private void blockListBookmarkedTriggers(List<InputGestureData> bookmarks) {
        synchronized (mGestureLock) {
            for (InputGestureData bookmark : bookmarks) {
                mBlockListedTriggers.add(bookmark.getTrigger());
            }
        }
    }

    @Nullable
    public InputGestureData getInputGesture(int userId, InputGestureData.Trigger trigger) {
        synchronized (mGestureLock) {
            if (mBlockListedTriggers.contains(trigger)) {
                return new InputGestureData.Builder().setTrigger(trigger).setKeyGestureType(
                        KeyGestureEvent.KEY_GESTURE_TYPE_SYSTEM_RESERVED).build();
            }
            if (trigger instanceof InputGestureData.KeyTrigger keyTrigger) {
                if (KeyEvent.isModifierKey(keyTrigger.getKeycode()) ||
                        !isKeyAllowedForCustomGesture(keyTrigger.getKeycode())) {
                    return new InputGestureData.Builder().setTrigger(trigger).setKeyGestureType(
                            KeyGestureEvent.KEY_GESTURE_TYPE_SYSTEM_RESERVED).build();
                }
            }
            InputGestureData gestureData = mSystemShortcuts.get(trigger);
            if (gestureData != null) {
                return gestureData;
            }
            if (!mCustomInputGestures.contains(userId)) {
                return null;
            }
            return mCustomInputGestures.get(userId).get(trigger);
        }
    }

    @InputManager.CustomInputGestureResult
    public int addCustomInputGesture(int userId, InputGestureData newGesture) {
        synchronized (mGestureLock) {
            if (mBlockListedTriggers.contains(newGesture.getTrigger())
                    || mSystemShortcuts.containsKey(newGesture.getTrigger())) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_RESERVED_GESTURE;
            }
            if (newGesture.getTrigger() instanceof InputGestureData.KeyTrigger keyTrigger) {
                if (KeyEvent.isModifierKey(keyTrigger.getKeycode()) ||
                        !isKeyAllowedForCustomGesture(keyTrigger.getKeycode())) {
                    return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_RESERVED_GESTURE;
                }
            }
            if (!mCustomInputGestures.contains(userId)) {
                mCustomInputGestures.put(userId, new HashMap<>());
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures.containsKey(newGesture.getTrigger())) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_ALREADY_EXISTS;
            }
            customGestures.put(newGesture.getTrigger(), newGesture);
            return InputManager.CUSTOM_INPUT_GESTURE_RESULT_SUCCESS;
        }
    }

    @InputManager.CustomInputGestureResult
    public int removeCustomInputGesture(int userId, InputGestureData data) {
        synchronized (mGestureLock) {
            if (!mCustomInputGestures.contains(userId)) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_DOES_NOT_EXIST;
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            InputGestureData customGesture = customGestures.get(data.getTrigger());
            if (!Objects.equals(data, customGesture)) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_DOES_NOT_EXIST;
            }
            customGestures.remove(data.getTrigger());
            if (customGestures.isEmpty()) {
                mCustomInputGestures.remove(userId);
            }
            return InputManager.CUSTOM_INPUT_GESTURE_RESULT_SUCCESS;
        }
    }

    public void removeAllCustomInputGestures(int userId, @Nullable InputGestureData.Filter filter) {
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return;
            }
            if (filter == null) {
                mCustomInputGestures.remove(userId);
                return;
            }
            customGestures.entrySet().removeIf(entry -> filter.matches(entry.getValue()));
            if (customGestures.isEmpty()) {
                mCustomInputGestures.remove(userId);
            }
        }
    }

    @NonNull
    public List<InputGestureData> getCustomInputGestures(int userId,
            @Nullable InputGestureData.Filter filter) {
        synchronized (mGestureLock) {
            if (!mCustomInputGestures.contains(userId)) {
                return List.of();
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (filter == null) {
                return new ArrayList<>(customGestures.values());
            }
            List<InputGestureData> result = new ArrayList<>();
            for (InputGestureData customGesture : customGestures.values()) {
                if (filter.matches(customGesture)) {
                    result.add(customGesture);
                }
            }
            return result;
        }
    }

    @Nullable
    public InputGestureData getCustomGestureForKeyEvent(@UserIdInt int userId, KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return null;
            }
            int modifierState = event.getMetaState() & KEY_GESTURE_META_MASK;
            return customGestures.get(InputGestureData.createKeyTrigger(keyCode, modifierState));
        }
    }

    @Nullable
    public InputGestureData getCustomGestureForTouchpadGesture(@UserIdInt int userId,
            int touchpadGestureType) {
        if (touchpadGestureType == InputGestureData.TOUCHPAD_GESTURE_TYPE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return null;
            }
            return customGestures.get(InputGestureData.createTouchpadTrigger(touchpadGestureType));
        }
    }

    @Nullable
    public InputGestureData getSystemShortcutForKeyEvent(KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            int modifierState = event.getMetaState() & KEY_GESTURE_META_MASK;
            return mSystemShortcuts.get(InputGestureData.createKeyTrigger(keyCode, modifierState));
        }
    }

    private static InputGestureData createKeyGesture(int keycode, int modifierState,
            int keyGestureType, boolean allowCaptureByFocusedWindow) {
        return new InputGestureData.Builder()
                .setTrigger(createKeyTrigger(keycode, modifierState))
                .setKeyGestureType(keyGestureType)
                .setAllowCaptureByFocusedWindow(allowCaptureByFocusedWindow)
                .build();
    }

    private static boolean isKeyAllowedForCustomGesture(int keyCode) {
        // Don't allow system keys that are always (or conditionally) consumed in
        // interceptKeyBeforeQueueing, to be used for custom input gesture.
        // This is to ensure the custom gestures are predictable for the user.
        // If we want to allow custom key gesture using any of these keys, move them out of
        // {@link PhoneWindowManager#inteceptKeyBeforeQueueing} or make sure these keys always
        // reach the custom input gesture handling when they have an associated modifier state.
        switch (keyCode) {
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_ENDCALL:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT:
            case KeyEvent.KEYCODE_SLEEP:
            case KeyEvent.KEYCODE_SOFT_SLEEP:
            case KeyEvent.KEYCODE_WAKEUP:
            case KeyEvent.KEYCODE_MUTE:
            case KeyEvent.KEYCODE_CALL:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_STOP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_RECORD:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_ASSIST:
            case KeyEvent.KEYCODE_VOICE_ASSIST:
            case KeyEvent.KEYCODE_WINDOW:
            case KeyEvent.KEYCODE_STEM_PRIMARY:
            case KeyEvent.KEYCODE_VIDEO_APP_1:
            case KeyEvent.KEYCODE_VIDEO_APP_2:
            case KeyEvent.KEYCODE_VIDEO_APP_3:
            case KeyEvent.KEYCODE_VIDEO_APP_4:
            case KeyEvent.KEYCODE_VIDEO_APP_5:
            case KeyEvent.KEYCODE_VIDEO_APP_6:
            case KeyEvent.KEYCODE_VIDEO_APP_7:
            case KeyEvent.KEYCODE_VIDEO_APP_8:
            case KeyEvent.KEYCODE_FEATURED_APP_1:
            case KeyEvent.KEYCODE_FEATURED_APP_2:
            case KeyEvent.KEYCODE_FEATURED_APP_3:
            case KeyEvent.KEYCODE_FEATURED_APP_4:
            case KeyEvent.KEYCODE_DEMO_APP_1:
            case KeyEvent.KEYCODE_DEMO_APP_2:
            case KeyEvent.KEYCODE_DEMO_APP_3:
            case KeyEvent.KEYCODE_DEMO_APP_4:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL:
            case KeyEvent.KEYCODE_MACRO_1:
            case KeyEvent.KEYCODE_MACRO_2:
            case KeyEvent.KEYCODE_MACRO_3:
            case KeyEvent.KEYCODE_MACRO_4:
                return false;
            default:
                return true;
        }
    }

    /**
     * Generates a packed 64-bit key representing the given customization trigger.
     * <p>
     * This is a convenience helper that extracts the trigger type and code from the
     * trigger object and delegates to {@link #makePeripheralTriggerKey(int, int)}.
     *
     * @param trigger The customization trigger to generate the key for.
     * @return The packed 64-bit key representing this trigger.
     * @see #makePeripheralTriggerKey(int, int)
     */
    private static long makePeripheralTriggerKey(CustomizationTrigger trigger) {
        return makePeripheralTriggerKey(trigger.getAidlTrigger().mType,
            trigger.getAidlTrigger().mCode);
    }

    /**
     * Packs the trigger type and code into a single long key.
     *
     * @param type The trigger type (e.g., {@link CustomizationTrigger#TRIGGER_TYPE_BUTTON}).
     * @param code The trigger code (e.g., button code).
     * @return A packed long key.
     */
    private static long makePeripheralTriggerKey(int type, int code) {
        return ((long) type << 32) | (code & 0xFFFFFFFFL);
    }

    /**
     * Sets or updates all customizations for a specific peripheral device.
     * Any existing customizations for this device will be cleared.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     * @param customizations The map of customization triggers to actions.
     */
    public void setPeripheralCustomizations(@UserIdInt int userId, int deviceId,
            @NonNull Map<CustomizationTrigger, CustomizationAction> customizations) {
        synchronized (mGestureLock) {
            // Get or create the middle map (userCustomizations)
            SparseArray<LongSparseArray<CustomizationAction>> userCustomizations =
                    computeIfAbsent(mPeripheralCustomizations, userId, SparseArray::new);

            // Get or create the inner map (deviceCustomizations)
            LongSparseArray<CustomizationAction> deviceCustomizations =
                    new LongSparseArray<>();
            userCustomizations.put(deviceId, deviceCustomizations);
            for (Map.Entry<CustomizationTrigger, CustomizationAction> entry :
                    customizations.entrySet()) {
                deviceCustomizations.put(
                        makePeripheralTriggerKey(entry.getKey()),
                        entry.getValue());
            }
        }
    }

    /**
     * Sets or updates a single customization for a specific peripheral device.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     * @param trigger The customization trigger.
     * @param action The customization action.
     */
    public void setPeripheralCustomization(@UserIdInt int userId, int deviceId,
            @NonNull CustomizationTrigger trigger, @NonNull CustomizationAction action) {
        synchronized (mGestureLock) {
            // Get or create the middle map (userCustomizations)
            SparseArray<LongSparseArray<CustomizationAction>> userCustomizations =
                    computeIfAbsent(mPeripheralCustomizations, userId, SparseArray::new);

            // Get or create the inner map (deviceCustomizations)
            LongSparseArray<CustomizationAction> deviceCustomizations =
                    computeIfAbsent(userCustomizations, deviceId, LongSparseArray::new);

            deviceCustomizations.put(
                    makePeripheralTriggerKey(trigger),
                    action);
        }
    }

    /**
     * Clears a single customization for a specific peripheral device.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     * @param trigger The customization trigger to clear.
     */
    public void clearPeripheralCustomization(@UserIdInt int userId, int deviceId,
            @NonNull CustomizationTrigger trigger) {
        synchronized (mGestureLock) {
            SparseArray<LongSparseArray<CustomizationAction>> userCustomizations =
                    mPeripheralCustomizations.get(userId);
            if (userCustomizations == null) {
                return;
            }
            LongSparseArray<CustomizationAction> deviceCustomizations =
                    userCustomizations.get(deviceId);
            if (deviceCustomizations == null) {
                return;
            }
            deviceCustomizations.remove(
                    makePeripheralTriggerKey(trigger));
            if (deviceCustomizations.size() == 0) {
                userCustomizations.remove(deviceId);
            }
            if (userCustomizations.size() == 0) {
                mPeripheralCustomizations.remove(userId);
            }
        }
    }

    /**
     * Clears all customizations for a specific peripheral device.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     */
    public void clearPeripheralCustomizations(@UserIdInt int userId, int deviceId) {
        synchronized (mGestureLock) {
            computeIfPresent(mPeripheralCustomizations, userId, (uId, userCustomizations) -> {
                userCustomizations.remove(deviceId);
                // If this user has no more customized devices,
                // return null to remove the user entry.
                return userCustomizations.size() == 0 ? null : userCustomizations;
            });
        }
    }

    /**
     * Retrieves the customized action mapped to a peripheral button.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     * @param button The button code.
     * @return The customized action, or null if no customization exists.
     */
    @Nullable
    public CustomizationAction getActionForPeripheralButton(@UserIdInt int userId,
            int deviceId, int button) {
        synchronized (mGestureLock) {
            SparseArray<LongSparseArray<CustomizationAction>> userCustomizations =
                    mPeripheralCustomizations.get(userId);
            if (userCustomizations == null) {
                return null;
            }
            LongSparseArray<CustomizationAction> deviceCustomizations =
                    userCustomizations.get(deviceId);
            if (deviceCustomizations == null) {
                return null;
            }
            return deviceCustomizations.get(
                    makePeripheralTriggerKey(CustomizationTrigger.TRIGGER_TYPE_BUTTON, button));
        }
    }

    /**
     * Retrieves the customized action mapped to a peripheral key.
     *
     * @param userId The user ID.
     * @param deviceId The device ID.
     * @param keyCode The key code.
     * @return The customized action, or null if no customization exists.
     */
    @Nullable
    public CustomizationAction getActionForPeripheralKey(@UserIdInt int userId,
            int deviceId, int keyCode) {
        synchronized (mGestureLock) {
            var userCustomizations = mPeripheralCustomizations.get(userId);
            var deviceCustomizations = userCustomizations != null
                    ? userCustomizations.get(deviceId) : null;
            return deviceCustomizations != null ? deviceCustomizations.get(
                    makePeripheralTriggerKey(CustomizationTrigger.TRIGGER_TYPE_KEY, keyCode))
                    : null;
        }
    }

    public void dump(IndentingPrintWriter ipw) {
        ipw.println("InputGestureManager:");
        ipw.increaseIndent();
        synchronized (mGestureLock) {
            ipw.println("System Shortcuts:");
            ipw.increaseIndent();
            for (InputGestureData systemShortcut : mSystemShortcuts.values()) {
                ipw.println(systemShortcut);
            }
            ipw.decreaseIndent();
            ipw.println("Blocklisted Triggers:");
            ipw.increaseIndent();
            for (InputGestureData.Trigger blocklistedTrigger : mBlockListedTriggers) {
                ipw.println(blocklistedTrigger);
            }
            ipw.decreaseIndent();
            ipw.println("Custom Gestures:");
            ipw.increaseIndent();
            int size = mCustomInputGestures.size();
            for (int i = 0; i < size; i++) {
                Map<InputGestureData.Trigger, InputGestureData> customGestures =
                        mCustomInputGestures.valueAt(i);
                ipw.println("UserId = " + mCustomInputGestures.keyAt(i));
                ipw.increaseIndent();
                for (InputGestureData customGesture : customGestures.values()) {
                    ipw.println(customGesture);
                }
                ipw.decreaseIndent();
            }
            ipw.println("Peripheral Customizations:");
            ipw.increaseIndent();
            int pSize = mPeripheralCustomizations.size();
            for (int i = 0; i < pSize; i++) {
                int userId = mPeripheralCustomizations.keyAt(i);
                SparseArray<LongSparseArray<CustomizationAction>> userCustomizations =
                        mPeripheralCustomizations.valueAt(i);
                ipw.println("UserId = " + userId);
                ipw.increaseIndent();
                for (int j = 0; j < userCustomizations.size(); j++) {
                    int deviceId = userCustomizations.keyAt(j);
                    LongSparseArray<CustomizationAction> deviceCustomizations =
                            userCustomizations.valueAt(j);
                    ipw.println("DeviceId = " + deviceId);
                    ipw.increaseIndent();
                    for (int k = 0; k < deviceCustomizations.size(); k++) {
                        long packedKey = deviceCustomizations.keyAt(k);
                        CustomizationAction action = deviceCustomizations.valueAt(k);
                        int type = (int) (packedKey >> 32);
                        int code = (int) (packedKey & 0xFFFFFFFFL);
                        ipw.println("TriggerType = " + type + ", Code = " + code
                                + " -> Action = " + action);
                    }
                    ipw.decreaseIndent();
                }
                ipw.decreaseIndent();
            }
            ipw.decreaseIndent();
        }
        ipw.decreaseIndent();
    }

    /** Helper equivalent to Map.computeIfAbsent for SparseArray */
    private static <T> T computeIfAbsent(SparseArray<T> array, int key, Supplier<T> supplier) {
        T value = array.get(key);
        if (value == null) {
            value = supplier.get();
            array.put(key, value);
        }
        return value;
    }

    /** Helper equivalent to Map.computeIfAbsent for LongSparseArray */
    private static <T> T computeIfAbsent(LongSparseArray<T> array, long key, Supplier<T> supplier) {
        T value = array.get(key);
        if (value == null) {
            value = supplier.get();
            array.put(key, value);
        }
        return value;
    }

    /** Helper equivalent to Map.computeIfPresent for SparseArray */
    private static <T> void computeIfPresent(SparseArray<T> array, int key,
            BiFunction<Integer, T, T> remappingFunction) {

        T oldValue = array.get(key);
        if (oldValue != null) {
            T newValue = remappingFunction.apply(key, oldValue);
            if (newValue == null) {
                array.remove(key);
            } else {
                array.put(key, newValue);
            }
        }
    }
}
