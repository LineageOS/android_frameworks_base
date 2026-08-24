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
package android.hardware.input;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledRawMethod;

import static com.android.ravenwood.common.RavenwoodInternalUtils.getRavenwoodRuntimePath;

import android.platform.test.ravenwood.RavenwoodNativeLoader;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.View;
import android.view.WindowManagerGlobal;

import java.nio.file.Path;

/**
 * Minimal implementation of {@link IInputManager} for Ravenwood.
 */
public class IInputManager_ravenwood extends IInputManager.Default {

    private final InputDevice mFakeInputDevice;

    public IInputManager_ravenwood() {
        var keyMapFile = Path.of(getRavenwoodRuntimePath(), "keymaps", "Virtual.kcm");
        var virtualKcm = RavenwoodNativeLoader.createKeyCharacterMap(
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                keyMapFile.toAbsolutePath().toString());
        mFakeInputDevice = new InputDevice.Builder()
                .setId(KeyCharacterMap.VIRTUAL_KEYBOARD)
                .setKeyCharacterMap(virtualKcm)
                .build();
    }

    @Override
    public int[] getInputDeviceIds() {
        return new int[]{KeyCharacterMap.VIRTUAL_KEYBOARD};
    }

    @Override
    public InputDevice getInputDevice(int deviceId) {
        if (deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) {
            return mFakeInputDevice;
        }
        return null;
    }

    @Override
    public String getVelocityTrackerStrategy() {
        return null;
    }

    @Override
    public boolean injectInputEventToTarget(InputEvent ev, int mode, int targetUid) {
        onExperimentalApiCalledRawMethod();
        var wmg = WindowManagerGlobal.getInstance();
        var names = wmg.getViewRootNames();
        View targetView = null;
        for (int i = names.length - 1; i >= 0; i--) {
            var view = wmg.getRootView(names[i]);
            if (view != null && view.getViewRootImpl() != null) {
                if (view.hasWindowFocus() || targetView == null) {
                    targetView = view;
                    if (view.hasWindowFocus()) {
                        break;
                    }
                }
            }
        }
        if (targetView != null) {
            var root = targetView.getViewRootImpl();
            if (root != null) {
                InputEvent eventCopy = ev.copy();
                root.enqueueInputEvent(eventCopy);
                if (mode != 0 /* INJECT_INPUT_EVENT_MODE_ASYNC */) {
                    android.platform.test.ravenwood.RavenwoodUtils.runOnHandlerAsAsyncAndWait(
                            targetView.getHandler(), () -> {
                            });
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean hasKeys(int deviceId, int sourceMask, int[] keyCodes, boolean[] results) {
        onExperimentalApiCalledRawMethod();
        if (keyCodes != null && results != null) {
            int len = Math.min(keyCodes.length, results.length);
            for (int i = 0; i < len; i++) {
                results[i] = true;
            }
            return true;
        }
        return false;
    }

    @Override
    public void enableInputDevice(int deviceId) {
        onExperimentalApiCalledRawMethod();
        throw new SecurityException("Requires DISABLE_INPUT_DEVICE permission");
    }

    @Override
    public void disableInputDevice(int deviceId) {
        onExperimentalApiCalledRawMethod();
        throw new SecurityException("Requires DISABLE_INPUT_DEVICE permission");
    }

    @Override
    public void registerInputDevicesChangedListener(IInputDevicesChangedListener listener) {
    }

    @Override
    public boolean setPointerIcon(android.view.PointerIcon icon, int displayId, int deviceId,
            int pointerId, android.os.IBinder windowToken) {
        return true;
    }
}
