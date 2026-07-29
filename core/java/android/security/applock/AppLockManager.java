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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.Build;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Interface for communicating with the App Lock service.
 */
@Hide
public final class AppLockManager {
    private static final String TAG = "AppLockManager";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    @NonNull
    private final IAppLockManager mService;
    private final ArrayMap<PackageLockedStateListener, IPackageLockedStateListener> mListeners =
            new ArrayMap<>();

    public AppLockManager(IAppLockManager service) {
        Objects.requireNonNull(service, "AppLockManager service is null");
        mService = service;
    }

    /**
     * Queries whether the given package is currently in a locked state.
     *
     * <p>A package is considered locked if App Lock is enabled for it and the conditions for being
     * unlocked are not met. After a successful user authentication (with device credentials or
     * Class 3 biometrics) to bypass App Lock, an unlocked state can be granted while the
     * package is in the foreground, or within a short grace period after the package's
     * foreground state is changed due to quick app switching.
     *
     * <p><b>Important</b>: This method holds the ActivityManagerService lock. Callers should be
     * mindful of not causing a deadlock.
     *
     * @param packageName the package name to check for App Lock locked state.
     * @param userId the user Id to check the package for App Lock locked state.
     * @return {@code true} if the package is currently locked by App Lock, {@code false} otherwise.
     */
    public boolean isPackageLocked(@NonNull String packageName, int userId) {
        try {
            return mService.isPackageLocked(packageName, userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Reports a successful user authentication for an App Lock enabled package, which transitions
     * the package to an unlocked state.
     *
     * <p>This method should be called after a user successfully authenticates using their device
     * credentials or Class 3 biometrics to bypass App Lock for a specific package. This allows the
     * package to be considered unlocked while it is in the foreground, or for a short grace period
     * after it is no longer in the foreground.
     *
     * <p>To improve user experience in multi-window scenarios, e.g. split screen and freeform
     * windows, this method also retrieves all packages that have currently visible App Lock
     * overlays and marks them as successfully authenticated. This prevents the user from having to
     * authenticate multiple times for packages that are on the screen simultaneously.
     *
     * @param packageName the name of the package that was successfully authenticated.
     * @param userId the user Id for whom the authentication occurred.
     * @throws SecurityException if the caller is not the system.
     */
    public void setAppLockEnabledPackageSuccessfullyAuthenticated(
            @NonNull String packageName, int userId) {
        try {
            mService.setAppLockEnabledPackageSuccessfullyAuthenticated(packageName, userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a {@link PackageLockedStateListener} for changes in the current App Lock locked
     * state of packages.
     *
     * @param executor the {@link Executor} on which to invoke the listener
     * @param listener {@link PackageLockedStateListener} to register
     */
    public void registerPackageLockedStateListener(
            @NonNull Executor executor, @NonNull PackageLockedStateListener listener) {
        Objects.requireNonNull(executor, "executor must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        synchronized (mListeners) {
            if (mListeners.containsKey(listener)) {
                return;
            }
            IPackageLockedStateListener ipcListener = new IPackageLockedStateListener.Stub() {
                private final WeakReference<PackageLockedStateListener> mListenerRef =
                        new WeakReference<>(listener);
                @Override
                public void onPackageLockedStateChanged(
                        String packageName, int userId, boolean locked) {
                    executor.execute(() -> {
                        PackageLockedStateListener listener = mListenerRef.get();
                        if (listener == null) {
                            return;
                        }
                        if (DEBUG) {
                            Log.d(TAG, "onPackageLockedStateChanged (IPC): packageName="
                                    + packageName + ", userId=" + userId + ", locked=" + locked);
                        }
                        listener.onPackageLockedStateChanged(packageName, userId, locked);
                    });
                }
            };
            mListeners.put(listener, ipcListener);
            try {
                mService.registerPackageLockedStateListener(ipcListener);
            } catch (RemoteException e) {
                mListeners.remove(listener);
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Unregisters a {@link PackageLockedStateListener} for changes in the current App Lock locked
     * state of packages.
     *
     * @param listener {@link PackageLockedStateListener} to unregister
     */
    public void unregisterPackageLockedStateListener(
            @NonNull PackageLockedStateListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        synchronized (mListeners) {
            IPackageLockedStateListener ipcListener = mListeners.remove(listener);
            if (ipcListener != null) {
                try {
                    mService.unregisterPackageLockedStateListener(ipcListener);
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
            }
        }
    }

    /** Listener for changes in the App Lock locked state of packages. */
    public interface PackageLockedStateListener {

        /**
         * Callback for when the App Lock locked state of a package changes
         *
         * @param packageName the package whose App Lock locked state has changed.
         * @param userId the user Id whose App Lock locked state has changed.
         * @param locked the new locked state of App Lock for the package.
         */
        void onPackageLockedStateChanged(@NonNull String packageName, int userId, boolean locked);
    }

    /**
     * Returns whether App Lock is supported on the device.
     */
    public boolean isAppLockSupportedForDevice() {
        try {
            return mService.isAppLockSupportedForDevice();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns whether App Lock is supported for the given user.
     *
     * @param userId the user ID to check support for.
     * @return {@code true} if App Lock is supported for the user, {@code false} otherwise.
     * @throws SecurityException if the caller queries a different user ID and does not hold
     *                           {@link android.Manifest.permission#INTERACT_ACROSS_USERS}.
     */
    public boolean isAppLockSupportedForUser(int userId) {
        try {
            return mService.isAppLockSupportedForUser(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns a set of package names that currently have a visible App Lock overlay for the
     * specified user.
     *
     * <p>This is used in multi-window scenarios to identify all apps that are pending
     * authentication. When a user authenticates one app, this list can be used to simultaneously
     * authenticate all other visible locked apps, reducing user friction.
     *
     * @param userId the user ID to check.
     * @return a set of package names corresponding to the visible App Lock overlay.
     * @throws SecurityException if the caller is not the system.
     * @see ActivityTaskManagerInternal#getPackagesWithVisibleAppLockOverlay(int)
     */
    @NonNull
    public Set<String> getPackagesWithVisibleAppLockOverlay(int userId) {
        try {
            final List<String> packages = mService.getPackagesWithVisibleAppLockOverlay(userId);
            return packages != null ? new ArraySet<>(packages) : Collections.emptySet();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
