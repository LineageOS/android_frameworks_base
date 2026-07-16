/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.app;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.security.applock.IPackageLockedStateListener;
import android.util.SparseArray;

import java.util.List;
import java.util.Set;

/**
 * App Lock local system service interface.
 */
@Hide
public interface AppLockInternal {

    /**
     * Returns a {@link SparseArray} where the key is the userId and the value is a {@link Set}
     * of package names for which App Lock is enabled. The data returned by this method is only
     * reliable after {@link com.android.server.SystemService#PHASE_SYSTEM_SERVICES_READY}, as the
     * initial list of App Lock enabled packages is populated during that phase.
     */
    @NonNull
    SparseArray<Set<String>> getAppLockEnabledPackages();

    /**
     * Returns a {@link Set} of package names for which App Lock is enabled. The data returned by
     * this method is only reliable after
     * {@link com.android.server.SystemService#PHASE_SYSTEM_SERVICES_READY}, as the initial list of
     * App Lock enabled packages is populated during that phase.
     */
    @NonNull
    Set<String> getAppLockEnabledPackagesForUser(int userId);

    /**
     * Queries whether App Lock is enabled for the given package.
     *
     * @param packageName the package name to check for App Lock enabled state.
     * @param userId      the user Id to check the package for App Lock enabled state.
     * @return {@code true} if App Lock is enabled, {@code false} otherwise.
     */
    boolean isPackageAppLockEnabled(@NonNull String packageName, int userId);

    /**
     * Queries whether the given package is currently in a locked state.
     *
     * <p>A package is considered locked if App Lock is enabled for it and the conditions for being
     * unlocked are not met. After a successful user authentication (with device credentials or
     * Class 3 biometrics) to bypass App Lock, an unlocked state can be granted while the
     * application is in the foreground, or within a short grace period after the application's
     * foreground state is changed due to quick app switching.
     *
     * <p><b>Important</b>: This method holds the ActivityManagerService lock. Callers should be
     * mindful of not causing a deadlock.
     *
     * @param packageName the package name to check for App Lock locked state.
     * @param userId      the user Id to check the package for App Lock locked state.
     * @return {@code true} if the package is currently locked by App Lock, {@code false} otherwise.
     */
    boolean isPackageLocked(@NonNull String packageName, int userId);

    /**
     * Handle changes to the visibility of tasks.
     *
     * <p>When a task's visibility changes, the packages of the activities within the task
     * must be reevaluated to determine if their App Lock locked state has changed.
     *
     * <p><b>Important</b>: This method is often called from WindowManager, so callers must ensure
     * they are not holding any WindowManager locks to prevent deadlocks.
     *
     * @param packages the list of packages that are in the task
     * @param userId   the userId of the task owner
     * @param isVisibleRequested {@code true} if the task is visible, {@code false} otherwise
     */
    void handleTaskVisibilityChanged(List<String> packages, int userId, boolean isVisibleRequested);

    /**
     * Reports a successful user authentication for an App Lock enabled package, which transitions
     * the package to an unlocked state.
     *
     * <p>This method should be called after a user successfully authenticates using their device
     * credentials or Class 3 biometrics to bypass App Lock for a specific package. This allows
     * the package to be considered unlocked while it is in the foreground, or for a short grace
     * period after it is no longer in the foreground.
     *
     * <p>To improve user experience in multi-window scenarios, e.g. split screen and freeform
     * windows, this method also retrieves all packages that have currently visible App Lock
     * overlays and marks them as successfully authenticated. This prevents the user from having to
     * authenticate multiple times for apps that are on the screen simultaneously.
     *
     * @param packageName the name of the package that was successfully authenticated.
     * @param userId      the user Id for whom the authentication occurred.
     * @throws SecurityException if the caller is not the system.
     */
    void setAppLockEnabledPackageSuccessfullyAuthenticated(@NonNull String packageName, int userId);

    /**
     * Registers a local {@link PackageLockedStateListener} for in-process callbacks about changes
     * in the App Lock locked state of packages.
     *
     * <p>This listener is for use only within the system server. For cross-process (remote)
     * listeners, use {@link #registerPackageLockedStateListener(IPackageLockedStateListener)}
     *
     * @param listener {@link PackageLockedStateListener} to register.
     */
    void registerPackageLockedStateListener(@NonNull PackageLockedStateListener listener);

    /**
     * Unregisters a local {@link PackageLockedStateListener} for changes in the current App Lock
     * locked state of packages.
     *
     * @param listener {@link PackageLockedStateListener} to unregister.
     */
    void unregisterPackageLockedStateListener(@NonNull PackageLockedStateListener listener);

    /**
     * Registers a remote {@link IPackageLockedStateListener} for cross-process callbacks about
     * changes in the App Lock locked state of packages.
     *
     * <p>For in-process listeners within the system server, use
     * {@link #registerPackageLockedStateListener(PackageLockedStateListener)}.
     *
     * @param listener {@link IPackageLockedStateListener} to register.
     */
    void registerPackageLockedStateListener(@NonNull IPackageLockedStateListener listener);

    /**
     * Unregisters a remote {@link IPackageLockedStateListener} for changes in the current App Lock
     * locked state of packages.
     *
     * @param listener {@link IPackageLockedStateListener} to unregister.
     */
    void unregisterPackageLockedStateListener(@NonNull IPackageLockedStateListener listener);

    /**
     * Listener for changes in the App Lock locked state of packages.
     */
    interface PackageLockedStateListener {

        /**
         * Callback for when the App Lock locked state of a package changes
         *
         * @param packageName the package whose App Lock locked state has changed.
         * @param userId      the user Id whose App Lock locked state has changed.
         * @param locked      the new locked state of App Lock for the package.
         */
        void onPackageLockedStateChanged(@NonNull String packageName, int userId, boolean locked);
    }

    /**
     * Checks if App Lock is supported on the device.
     */
    boolean isAppLockSupportedForDevice();

    /**
     * Checks if App Lock is supported for the given user.
     *
     * @param userId the user ID to check support for.
     * @return {@code true} if App Lock is supported for the user, {@code false} otherwise.
     */
    boolean isAppLockSupportedForUser(int userId);
}
