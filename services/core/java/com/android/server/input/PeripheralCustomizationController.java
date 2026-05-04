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
package com.android.server.input;

import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.Context;
import android.hardware.input.AidlCustomizationTrigger;
import android.hardware.input.AidlPeripheralCustomizationData;
import android.hardware.input.CustomizationAction;
import android.hardware.input.CustomizationTrigger;
import android.hardware.input.InputManager;
import android.hardware.input.SystemAction;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.server.input.data.PeripheralCustomizationRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A component of {@link InputManagerService} responsible for managing peripheral input device
 * customizations.
 *
 * @hide
 */
// TODO(b/494449948): Add validation and persistence.
// TODO(b/494451824): Enforce vendor restrictions.
final class PeripheralCustomizationController {
    private static final String TAG = "PeripheralCustomizationController";

    /**
     * Set of key codes that are allowed to be customized.
     */
    // TODO(b/494437593): Optimize this with IntDef
    private static final Set<Integer> CUSTOMIZABLE_KEY_CODES = Set.of(
            KeyEvent.KEYCODE_F1,
            KeyEvent.KEYCODE_F2,
            KeyEvent.KEYCODE_F3,
            KeyEvent.KEYCODE_F4,
            KeyEvent.KEYCODE_F5,
            KeyEvent.KEYCODE_F6,
            KeyEvent.KEYCODE_F7,
            KeyEvent.KEYCODE_F8,
            KeyEvent.KEYCODE_F9,
            KeyEvent.KEYCODE_F10,
            KeyEvent.KEYCODE_F11,
            KeyEvent.KEYCODE_F12,
            KeyEvent.KEYCODE_F13,
            KeyEvent.KEYCODE_F14,
            KeyEvent.KEYCODE_F15,
            KeyEvent.KEYCODE_F16,
            KeyEvent.KEYCODE_F17,
            KeyEvent.KEYCODE_F18,
            KeyEvent.KEYCODE_F19,
            KeyEvent.KEYCODE_F20,
            KeyEvent.KEYCODE_F21,
            KeyEvent.KEYCODE_F22,
            KeyEvent.KEYCODE_F23,
            KeyEvent.KEYCODE_F24,
            KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BOOKMARK,
            KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
            KeyEvent.KEYCODE_BRIGHTNESS_UP,
            KeyEvent.KEYCODE_CALCULATOR,
            KeyEvent.KEYCODE_CALENDAR,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_CONTACTS,
            KeyEvent.KEYCODE_DICTATE,
            KeyEvent.KEYCODE_ENVELOPE,
            KeyEvent.KEYCODE_EXPLORER,
            KeyEvent.KEYCODE_FORWARD,
            KeyEvent.KEYCODE_FULLSCREEN,
            KeyEvent.KEYCODE_MEDIA_EJECT,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MUSIC,
            KeyEvent.KEYCODE_NEW,
            KeyEvent.KEYCODE_SCREENSHOT,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_SYSRQ,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_VOLUME_UP
            );

    private final Object mUserLock = new Object();
    private final @NonNull Context mContext;
    private final @NonNull InputDeviceRemapper mInputDeviceRemapper;

    @UserIdInt
    @GuardedBy("mUserLock")
    private int mCurrentUserId = UserHandle.USER_SYSTEM;

    /**
     * A SparseArray where the index is the userId. Each entry is a Map containing
     * customization records for that user, keyed by a Pair of [VendorId, ProductId].
     * i.e. [UserId -> {Pair(VID, PID) -> PeripheralCustomizationRecord}].
     *
     * Getters must return a deep copy of the contained objects. While the data structure is
     * protected by a lock, the returned objects are not. Making a copy is crucial to prevent
     * concurrent modification issues and ensure thread safety.
     */
    @GuardedBy("mUserLock")
    private final SparseArray<Map<Pair<Integer, Integer>, PeripheralCustomizationRecord>>
            mPeripheralCustomizations = new SparseArray<>();

    private InputManager mInputManager;

    PeripheralCustomizationController(@NonNull Context context,
            @NonNull InputDeviceRemapper inputDeviceRemapper) {
        mContext = context;
        mInputDeviceRemapper = inputDeviceRemapper;
    }

    public void systemRunning() {
        mInputManager = Objects.requireNonNull(mContext.getSystemService(InputManager.class));
    }

    private static int getKeyCodeForActionType(@SystemAction.SystemActionType int action) {
        return switch (action) {
            case SystemAction.SYSTEM_ACTION_TYPE_BACK -> KeyEvent.KEYCODE_BACK;
            case SystemAction.SYSTEM_ACTION_TYPE_BRIGHTNESS_DOWN ->
                    KeyEvent.KEYCODE_BRIGHTNESS_DOWN;
            case SystemAction.SYSTEM_ACTION_TYPE_BRIGHTNESS_UP -> KeyEvent.KEYCODE_BRIGHTNESS_UP;
            case SystemAction.SYSTEM_ACTION_TYPE_CALCULATOR -> KeyEvent.KEYCODE_CALCULATOR;
            case SystemAction.SYSTEM_ACTION_TYPE_DICTATION -> KeyEvent.KEYCODE_DICTATE;
            case SystemAction.SYSTEM_ACTION_TYPE_EMOJI_MENU -> KeyEvent.KEYCODE_EMOJI_PICKER;
            case SystemAction.SYSTEM_ACTION_TYPE_FORWARD -> KeyEvent.KEYCODE_FORWARD;
            case SystemAction.SYSTEM_ACTION_TYPE_LOCK -> KeyEvent.KEYCODE_LOCK;
            case SystemAction.SYSTEM_ACTION_TYPE_MEDIA_NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT;
            case SystemAction.SYSTEM_ACTION_TYPE_MEDIA_PLAY_PAUSE ->
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            case SystemAction.SYSTEM_ACTION_TYPE_MEDIA_PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            case SystemAction.SYSTEM_ACTION_TYPE_PRINT_SCREEN -> KeyEvent.KEYCODE_SYSRQ;
            case SystemAction.SYSTEM_ACTION_TYPE_SCREEN_CAPTURE -> KeyEvent.KEYCODE_SCREENSHOT;
            case SystemAction.SYSTEM_ACTION_TYPE_SHOW_DESKTOP -> KeyEvent.KEYCODE_HOME;
            case SystemAction.SYSTEM_ACTION_TYPE_VOLUME_DOWN -> KeyEvent.KEYCODE_VOLUME_DOWN;
            case SystemAction.SYSTEM_ACTION_TYPE_VOLUME_MUTE -> KeyEvent.KEYCODE_VOLUME_MUTE;
            case SystemAction.SYSTEM_ACTION_TYPE_VOLUME_UP -> KeyEvent.KEYCODE_VOLUME_UP;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
    }

    @MainThread
    public void setCurrentUserId(@UserIdInt int userId) {
        synchronized (mUserLock) {
            mCurrentUserId = userId;
        }
    }

    @NonNull
    private List<InputDevice> validateAndGetDevices(int vendorId, int productId) {
        List<InputDevice> devices = new ArrayList<>();
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            if (device != null && device.getVendorId() == vendorId
                    && device.getProductId() == productId) {
                devices.add(device);
            }
        }
        if (devices.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "Device '%04x:%04x' is not connected",
                    vendorId,
                    productId));
        }
        return devices;
    }

    private void validateTrigger(int vendorId, int productId,
            @NonNull AidlCustomizationTrigger trigger) {
        if (trigger.mType == CustomizationTrigger.TRIGGER_TYPE_KEY) {
            if (!isKeyAllowedForCustomization(vendorId, productId, trigger.mCode)) {
                throw new IllegalArgumentException(
                        KeyEvent.keyCodeToString(trigger.mCode)
                                + " is not allowed for customization");
            }
        } else {
            throw new IllegalArgumentException("Unsupported trigger type: " + trigger.mType);
        }
    }

    public void addPeripheralCustomization(@UserIdInt int userId,
                                           AidlPeripheralCustomizationData data) {
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Persist customization once persistence is implemented.
                return;
            }
        }
        AidlCustomizationTrigger aidlTrigger = data.trigger;
        List<InputDevice> devices = validateAndGetDevices(data.vendorId, data.productId);
        validateTrigger(data.vendorId, data.productId, aidlTrigger);

        int toKey = getKeyCodeForActionType(data.systemAction.actionType);
        if (toKey != KeyEvent.KEYCODE_UNKNOWN) {
            CustomizationTrigger trigger =
                    CustomizationTrigger.createTriggerForKey(aidlTrigger.mCode);
            synchronized (mUserLock) {
                PeripheralCustomizationRecord pData =
                        getOrCreateLocalCustomizationDataLocked(userId, data.vendorId,
                                data.productId);
                pData.keyRemappingMap().put(trigger,
                        new SystemAction(data.systemAction.actionType));
            }
            for (InputDevice device : devices) {
                mInputDeviceRemapper.remapKey(userId, device.getIdentifier(),
                        aidlTrigger.mCode,
                        toKey);
            }
        } else {
            throw new IllegalArgumentException("Unsupported system action type: "
                    + data.systemAction.actionType);
        }
    }

    @GuardedBy("mUserLock")
    private PeripheralCustomizationRecord getOrCreateLocalCustomizationDataLocked(
            @UserIdInt int userId, int vendorId, int productId) {

        Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                mPeripheralCustomizations.get(userId);
        if (userMap == null) {
            userMap = new ArrayMap<>();
            mPeripheralCustomizations.put(userId, userMap);
        }

        Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
        PeripheralCustomizationRecord record = userMap.get(modelKey);
        if (record == null) {
            record = new PeripheralCustomizationRecord(vendorId, productId, new ArrayMap<>());
            userMap.put(modelKey, record);
        }
        return record;
    }

    public void removePeripheralCustomization(@UserIdInt int userId, int vendorId, int productId,
                                              @NonNull AidlCustomizationTrigger trigger) {
        List<InputDevice> devices = validateAndGetDevices(vendorId, productId);
        validateTrigger(vendorId, productId, trigger);

        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap != null) {
                Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
                PeripheralCustomizationRecord record = userMap.get(modelKey);
                if (record != null) {
                    record.keyRemappingMap()
                            .remove(CustomizationTrigger.createTriggerForKey(trigger.mCode));
                    if (record.keyRemappingMap().isEmpty()) {
                        userMap.remove(modelKey);
                    }
                }

                if (userMap.isEmpty()) {
                    mPeripheralCustomizations.remove(userId);
                }
            }
        }

        for (InputDevice device : devices) {
            mInputDeviceRemapper.removeKeyRemapping(userId, device.getIdentifier(), trigger.mCode);
        }
    }

    public void removeAllPeripheralCustomizations(@UserIdInt int userId, int vendorId,
                                                  int productId) {
        List<InputDevice> devices = validateAndGetDevices(vendorId, productId);
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap != null) {
                userMap.remove(new Pair<>(vendorId, productId));

                if (userMap.isEmpty()) {
                    mPeripheralCustomizations.remove(userId);
                }
            }
        }

        for (InputDevice device : devices) {
            mInputDeviceRemapper.clearAllKeyRemappings(userId, device.getIdentifier());
        }
    }

    public boolean isKeyAllowedForCustomization(int vendorId, int productId,
            @CustomizationTrigger.CustomizableKeyCode int keyCode) {
        if (!CUSTOMIZABLE_KEY_CODES.contains(keyCode)) {
            return false;
        }
        List<InputDevice> devices = validateAndGetDevices(vendorId, productId);
        for (InputDevice device : devices) {
            if (device.hasKeys(keyCode)[0]) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public AidlPeripheralCustomizationData getPeripheralCustomization(@UserIdInt int userId,
            int vendorId, int productId, @NonNull AidlCustomizationTrigger trigger) {
        validateAndGetDevices(vendorId, productId);
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return null;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap == null) {
                return null;
            }

            Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
            PeripheralCustomizationRecord record = userMap.get(modelKey);
            if (record == null) {
                return null;
            }

            CustomizationTrigger searchTrigger =
                    CustomizationTrigger.createTriggerForKey(trigger.mCode);
            CustomizationAction action = record.keyRemappingMap().get(searchTrigger);
            if (action == null) {
                return null;
            }

            return switch (action) {
                case SystemAction systemAction -> {
                    AidlPeripheralCustomizationData data = new AidlPeripheralCustomizationData();
                    data.vendorId = vendorId;
                    data.productId = productId;
                    data.trigger = trigger;
                    data.systemAction = systemAction.getAidlSystemAction();
                    yield data;
                }
                default -> {
                    Slog.w(TAG, "Unknown CustomizationAction type: " + action.getClass());
                    yield null;
                }
            };
        }
    }

    @NonNull
    public List<AidlPeripheralCustomizationData> getAllPeripheralCustomizations(
            @UserIdInt int userId, int vendorId, int productId) {
        validateAndGetDevices(vendorId, productId);
        List<AidlPeripheralCustomizationData> customizations = new ArrayList<>();

        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return customizations;
            }

            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap == null) {
                return customizations;
            }

            PeripheralCustomizationRecord record = userMap.get(new Pair<>(vendorId, productId));
            if (record == null || record.keyRemappingMap() == null) {
                return customizations;
            }

            for (Map.Entry<CustomizationTrigger, CustomizationAction> entry :
                    record.keyRemappingMap().entrySet()) {
                CustomizationAction action = entry.getValue();
                if (action == null) {
                    continue;
                }

                AidlPeripheralCustomizationData data = switch (action) {
                    case SystemAction systemAction -> {
                        AidlPeripheralCustomizationData aidlData =
                                new AidlPeripheralCustomizationData();
                        aidlData.vendorId = vendorId;
                        aidlData.productId = productId;
                        aidlData.trigger = entry.getKey().getAidlTrigger();
                        aidlData.systemAction = systemAction.getAidlSystemAction();
                        yield aidlData;
                    }
                    default -> throw new IllegalArgumentException(
                            "Unknown CustomizationAction type: " + action.getClass().getName());
                };

                if (data != null) {
                    customizations.add(data);
                }
            }
        }
        return customizations;
    }
}
