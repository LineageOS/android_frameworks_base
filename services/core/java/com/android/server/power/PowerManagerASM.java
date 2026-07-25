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

package com.android.server.power;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.ApplicationSharedMemory;

/**
 * Helper class to manage Application Shared Memory (ASM) bit flags and listeners
 * for PowerManager state updates, keeping PowerManagerService clean and readable.
 *
 * @hide
 */
public class PowerManagerASM {
    private final PowerManagerService mService;
    private final ApplicationSharedMemory mAsm;

    /**
     * Creates a new PowerManagerASM helper.
     *
     * @param service the PowerManagerService instance
     */
    public PowerManagerASM(PowerManagerService service) {
        this(service, ApplicationSharedMemory.getInstance());
    }

    /**
     * Creates a new PowerManagerASM helper with a custom ApplicationSharedMemory instance
     * for testing.
     */
    @VisibleForTesting
    PowerManagerASM(PowerManagerService service, ApplicationSharedMemory asm) {
        mService = service;
        mAsm = asm;
    }

    /**
     * Initializes the ASM flags on system ready.
     */
    public void systemReady() {
        // Initialize FLAG_PM_IS_DEVICE_IDLE_MODE on boot
        if (mAsm != null && mAsm.isMutable()) {
            mAsm.setBitFlag(ApplicationSharedMemory.FLAG_PM_IS_DEVICE_IDLE_MODE,
                    mService.isDeviceIdleModeInternal());
            // Initialize FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE on boot
            mAsm.setBitFlag(ApplicationSharedMemory.FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE,
                    mService.isLightDeviceIdleModeInternal());
        }
    }

    /**
     * Called when device idle mode changes.
     */
    public void onDeviceIdleModeChanged(boolean enabled) {
        if (mAsm != null && mAsm.isMutable()) {
            mAsm.setBitFlag(ApplicationSharedMemory.FLAG_PM_IS_DEVICE_IDLE_MODE, enabled);
        }
    }

    /**
     * Called when light device idle mode changes.
     */
    public void onLightDeviceIdleModeChanged(boolean enabled) {
        if (mAsm != null && mAsm.isMutable()) {
            mAsm.setBitFlag(ApplicationSharedMemory.FLAG_PM_IS_LIGHT_DEVICE_IDLE_MODE, enabled);
        }
    }
}
