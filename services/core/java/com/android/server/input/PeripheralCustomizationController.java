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
import android.annotation.UserIdInt;
import android.content.Context;
import android.hardware.input.CustomizationTrigger;
import android.hardware.input.InputManager;
import android.hardware.input.PeripheralCustomizationData;
import android.hardware.input.SystemAction;
import android.os.UserHandle;
import android.view.InputDevice;
import android.view.KeyEvent;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.List;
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
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN
            // TODO(b/494437593): Need to add remaining customizable keycodes
    );

    private final Object mUserLock = new Object();
    private final @NonNull Context mContext;
    private final @NonNull InputDeviceRemapper mInputDeviceRemapper;

    @UserIdInt
    @GuardedBy("mUserLock")
    private int mCurrentUserId = UserHandle.USER_SYSTEM;

    private InputManager mInputManager;

    PeripheralCustomizationController(@NonNull Context context,
            @NonNull InputDeviceRemapper inputDeviceRemapper) {
        mContext = context;
        mInputDeviceRemapper = inputDeviceRemapper;
    }

    public void systemRunning() {
        mInputManager = Objects.requireNonNull(mContext.getSystemService(InputManager.class));
    }

    @CustomizationTrigger.CustomizableKeyCode
    private static int getKeyCodeForActionType(@SystemAction.SystemActionType int action) {
        return switch (action) {
            // TODO(b/494437593): Need to add remaining actions
            case SystemAction.PERIPHERAL_CUSTOMIZATION_ACTION_TYPE_VOLUME_DOWN ->
                    KeyEvent.KEYCODE_VOLUME_DOWN;
            case SystemAction.PERIPHERAL_CUSTOMIZATION_ACTION_TYPE_VOLUME_UP ->
                    KeyEvent.KEYCODE_VOLUME_UP;
            case SystemAction.PERIPHERAL_CUSTOMIZATION_ACTION_TYPE_VOLUME_MUTE ->
                    KeyEvent.KEYCODE_VOLUME_MUTE;
            default ->
                    KeyEvent.KEYCODE_UNKNOWN;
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
            throw new IllegalArgumentException(String.format(
                    "Device '%04x:%04x' is not connected",
                    vendorId,
                    productId));
        }
        return devices;
    }

    private void validateTrigger(int vendorId, int productId,
            @NonNull CustomizationTrigger trigger) {
        if (trigger.getType() == CustomizationTrigger.TRIGGER_TYPE_KEY) {
            if (!isKeyAllowedForCustomization(vendorId, productId, trigger.getCode())) {
                throw new IllegalArgumentException(
                        KeyEvent.keyCodeToString(trigger.getCode())
                                + " is not allowed for customization");
            }
        } else {
            throw new IllegalArgumentException("Unsupported trigger type");
        }
    }

    public void addPeripheralCustomization(PeripheralCustomizationData data) {
        CustomizationTrigger trigger = data.getTrigger();
        List<InputDevice> devices = validateAndGetDevices(data.getVendorId(), data.getProductId());
        validateTrigger(data.getVendorId(), data.getProductId(), trigger);

        int currentUserId;
        synchronized (mUserLock) {
            currentUserId = mCurrentUserId;
        }

        int toKey = getKeyCodeForActionType(data.getSystemAction().getSystemActionType());
        if (toKey != KeyEvent.KEYCODE_UNKNOWN) {
            for (InputDevice device : devices) {
                mInputDeviceRemapper.remapKey(currentUserId, device.getIdentifier(),
                        trigger.getCode(),
                        toKey);
            }
        } else {
            throw new IllegalArgumentException("Unsupported system action type: "
                    + data.getSystemAction().getSystemActionType());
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
}
