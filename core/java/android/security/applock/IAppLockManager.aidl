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

package android.security.applock;

import android.security.applock.IPackageLockedStateListener;

/**
 * Interface for communicating with the App Lock service.
 *
 * @hide
 */
interface IAppLockManager {
    /**
     * @see AppLockManager#isPackageLocked(String, int)
     */
    @PermissionManuallyEnforced
    boolean isPackageLocked(String packageName, int userId);

    /**
     * @see AppLockManager#setAppLockEnabledPackageSuccessfullyAuthenticated(String, int)
     */
    @PermissionManuallyEnforced
    void setAppLockEnabledPackageSuccessfullyAuthenticated(String packageName, int userId);

    /**
     * @see AppLockManager#registerPackageLockedStateListener(
     *      java.util.concurrent.Executor, PackageLockedStateListener)
     */
    @PermissionManuallyEnforced
    void registerPackageLockedStateListener(IPackageLockedStateListener listener);

    /**
     * @see AppLockManager#unregisterPackageLockedStateListener(PackageLockedStateListener)
     */
    @PermissionManuallyEnforced
    void unregisterPackageLockedStateListener(IPackageLockedStateListener listener);

    /**
     * @see AppLockManager#isAppLockSupportedForDevice()
     */
    @RequiresNoPermission
    boolean isAppLockSupportedForDevice();

    /**
     * @see AppLockManager#isAppLockSupportedForUser(int)
     */
    @PermissionManuallyEnforced
    boolean isAppLockSupportedForUser(int userId);

    /**
     * @see AppLockManager#getPackagesWithVisibleAppLockOverlay(int)
     */
    @PermissionManuallyEnforced
    List<String> getPackagesWithVisibleAppLockOverlay(int userId);
}
