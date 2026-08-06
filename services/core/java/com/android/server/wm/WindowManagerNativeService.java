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
import android.view.IFocusListener;
import android.view.IWindowManagerNative;

/**
 * Service that exposes native-friendly Window Manager APIs to clients.
 * Hosted in WindowManagerService.
 *
 * <p>NOTE: This service is registered as a standalone "window_native" service in
 * ServiceManager rather than being integrated into IWindowManager. This is designed
 * to accommodate APIs that require lightweight native and Rust service clients
 * without introducing dependencies on the large IWindowManager interface.
 */
class WindowManagerNativeService extends IWindowManagerNative.Stub {
    public static final String SERVICE_NAME = "window_native";

    private final WindowManagerService mService;

    WindowManagerNativeService(WindowManagerService service) {
        mService = service;
    }

    @Override
    public void registerFocusListener(@NonNull IFocusListener listener) {
        mService.mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MONITOR_INPUT, "registerFocusListener");
        mService.mFocusNotificationController.registerFocusListener(listener);
    }

    @Override
    public void unregisterFocusListener(@NonNull IFocusListener listener) {
        mService.mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MONITOR_INPUT, "unregisterFocusListener");
        mService.mFocusNotificationController.unregisterFocusListener(listener);
    }
}
