/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.customization.clock;

import static android.app.Flags.FLAG_CLOCK_MANAGER_SERVICE;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.DeadSystemException;
import android.os.ParcelFileDescriptor;
import android.os.ParcelFileDescriptor.AutoCloseOutputStream;
import android.os.RemoteException;
import android.util.Log;
import android.util.SparseArray;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Provides access to the system clock. With ClockManager, you can get the current clock, set the
 * clock, and more.
 */
@Hide
@SystemService(Context.CLOCK_MANAGER_SERVICE)
@FlaggedApi(FLAG_CLOCK_MANAGER_SERVICE)
public class ClockManager {

    private static final String TAG = "ClockManager";

    private static final Object sSync = new Object[0];
    private static Globals sGlobals;

    private final Context mContext;

    public interface OnClockChangedListener {
        void onClockChanged();
    }

    private static class Globals extends IClockManagerCallback.Stub {
        private final IClockManagerService mService;

        // Tracks local app listeners by User ID
        private final SparseArray<List<OnClockChangedListener>> mLocalListenersByUser =
                new SparseArray<>();

        Globals(IClockManagerService service) {
            mService = service;
        }

        @Override
        public void onClockChanged() {
            // Fired via IPC from the system server.
            // Dispatches to all local app-level listeners across all active user contexts
            // inside this process.
            synchronized (this) {
                for (int i = 0; i < mLocalListenersByUser.size(); i++) {
                    List<OnClockChangedListener> listeners = mLocalListenersByUser.valueAt(i);
                    for (OnClockChangedListener listener : listeners) {
                        listener.onClockChanged();
                    }
                }
            }
        }

        void addListener(OnClockChangedListener listener, int userId) {
            synchronized (this) {
                List<OnClockChangedListener> listeners = mLocalListenersByUser.get(userId);
                if (listeners == null) {
                    listeners = new ArrayList<>();
                    mLocalListenersByUser.put(userId, listeners);

                    // Register with system server only the first time this user starts listening
                    try {
                        mService.registerClockChangedListener(this, userId);
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                }
                if (!listeners.contains(listener)) {
                    listeners.add(listener);
                }
            }
        }

        void removeListener(OnClockChangedListener listener, int userId) {
            synchronized (this) {
                List<OnClockChangedListener> listeners = mLocalListenersByUser.get(userId);
                if (listeners != null) {
                    listeners.remove(listener);
                    if (listeners.isEmpty()) {
                        mLocalListenersByUser.remove(userId);

                        // Unregister from system server when the last listener for this user drops
                        try {
                            mService.unregisterClockChangedListener(this, userId);
                        } catch (RemoteException e) {
                            throw e.rethrowFromSystemServer();
                        }
                    }
                }
            }
        }
    }

    static void initGlobals(IClockManagerService service) {
        synchronized (sSync) {
            if (sGlobals == null) {
                sGlobals = new Globals(service);
            }
        }
    }

    @Hide
    public ClockManager(IClockManagerService service, Context context) {
        if (service != null) {
            initGlobals(service);
        }
        mContext = context;
    }

    /** Retrieve a ClockManager associated with the given Context. */
    @Hide
    public static ClockManager getInstance(Context context) {
        return context.getSystemService(ClockManager.class);
    }

    /** Returns the clock instance of the currently selected clock for the current user. */
    @Hide
    @RequiresNoPermission
    @Nullable
    public ClockInstance getClockInstance() {
        return getClockInstanceAsUser(mContext.getUserId());
    }

    /**
     * Returns the clock instance of the currently selected clock for the specified user.
     *
     * @param userId The user ID for which to retrieve the clock instance.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    @Nullable
    public ClockInstance getClockInstanceAsUser(int userId) {
        verifyServiceRunning();
        try {
            return sGlobals.mService.getClockInstance(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the clock with the given description and assets for the current user.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    public void setClock(
            ClockDescription description,
            Map<String, Bitmap> assets,
            IClockManagerCallback completion)
            throws IOException {
        setClockAsUser(description, assets, completion, mContext.getUserId());
    }

    /**
     * Sets the clock with the given description and assets for the specified user.
     *
     * @param description The configuration and metadata for the new clock.
     * @param assets A map associating asset names to their raw Bitmap data.
     * @param completion A callback invoked by the system server when the atomic commit is complete.
     * @param userId The user ID for which to set the clock.
     * @throws IOException If the system fails to compress a bitmap or if the disk is full.
     * @throws IllegalArgumentException If an asset declared in the description is missing.
     */
    @Hide
    @RequiresPermission(allOf = {
            android.Manifest.permission.WRITE_SECURE_SETTINGS,
            android.Manifest.permission.INTERACT_ACROSS_USERS_FULL
    })
    public void setClockAsUser(
            ClockDescription description,
            Map<String, Bitmap> assets,
            IClockManagerCallback completion,
            int userId)
            throws IOException {
        verifyServiceRunning();

        Map<String, ParcelFileDescriptor> assetPipes = null;
        try {
            assetPipes =
                    sGlobals.mService.setClockWithAssets(
                            description, new Bundle(), completion, userId);

            // If there are no assets required, no further action is needed.
            if (assetPipes == null || assetPipes.isEmpty()) {
                return;
            }

            List<String> assetNames = description.getAssetNames();
            if (assetNames == null) {
                return;
            }

            // Iterate over description.getAssetNames() to ensure writing order matches
            // the system server's sequential reading order, preventing IPC pipe deadlock.
            for (String assetName : assetNames) {
                ParcelFileDescriptor writePipe = assetPipes.get(assetName);
                if (writePipe == null) continue;
                Bitmap bitmap = assets.get(assetName);

                if (bitmap == null) {
                    throw new IllegalArgumentException(
                            "Missing bitmap in assets map for: " + assetName);
                }

                try (AutoCloseOutputStream fos = new AutoCloseOutputStream(writePipe)) {
                    boolean compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    if (!compressed) {
                        throw new IOException("Failed to compress bitmap for asset: " + assetName);
                    }
                    // Ensure all bytes are pushed through the pipe
                    fos.flush();
                }
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        } finally {
            // Ensure every all pipes are closed, regardless of the status of the writes.
            if (assetPipes != null) {
                for (ParcelFileDescriptor pfd : assetPipes.values()) {
                    closeQuietly(pfd);
                }
            }
        }
    }

    /** Get the clock description of the currently selected clock for the current user. */
    @Hide
    @RequiresNoPermission
    @Nullable
    public ClockDescription getClockDescription() {
        return getClockDescriptionAsUser(mContext.getUserId());
    }

    /**
     * Get the clock description of the currently selected clock for the specified user.
     *
     * @param userId The user ID for which to retrieve the description.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    @Nullable
    public ClockDescription getClockDescriptionAsUser(int userId) {
        verifyServiceRunning();
        try {
            return sGlobals.mService.getClockDescription(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get an open, readable file descriptor for the file that contains metadata about the current
     * user's clock.
     */
    @Hide
    @RequiresNoPermission
    @Nullable
    public ParcelFileDescriptor getClockDescriptionFile() {
        return getClockDescriptionFileAsUser(mContext.getUserId());
    }

    /**
     * Get an open, readable file descriptor for the file that contains metadata about the specified
     * user's clock.
     *
     * <p>The caller is responsible for closing the file descriptor when done ingesting the file.
     *
     * @param userId The user ID for which to retrieve the clock description file.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    @Nullable
    public ParcelFileDescriptor getClockDescriptionFileAsUser(int userId) {
        verifyServiceRunning();
        try {
            return sGlobals.mService.getClockDescriptionFile(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /** Registers a listener to be notified when the current user changes the system clock. */
    @Hide
    @RequiresNoPermission
    public void addOnClockChangedListener(OnClockChangedListener listener) {
        addOnClockChangedListenerAsUser(listener, mContext.getUserId());
    }

    /**
     * Registers a listener to be notified when the specified user changes the system clock.
     *
     * @param userId The user ID for which to register the listener.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    public void addOnClockChangedListenerAsUser(OnClockChangedListener listener, int userId) {
        verifyServiceRunning();
        sGlobals.addListener(listener, userId);
    }

    /** Unregisters a previously registered clock change listener for the current user. */
    @Hide
    @RequiresNoPermission
    public void removeOnClockChangedListener(OnClockChangedListener listener) {
        removeOnClockChangedListenerAsUser(listener, mContext.getUserId());
    }

    /**
     * Unregisters a previously registered clock change listener for the specified user.
     *
     * @param userId The user ID for which to unregister the listener.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    public void removeOnClockChangedListenerAsUser(OnClockChangedListener listener, int userId) {
        verifyServiceRunning();
        sGlobals.removeListener(listener, userId);
    }

    private void closeQuietly(ParcelFileDescriptor pfd) {
        if (pfd != null) {
            try {
                pfd.close();
            } catch (IOException e) {
                // Ignore quietly
            }
        }
    }

    private void verifyServiceRunning() {
        if (sGlobals == null || sGlobals.mService == null) {
            Log.w(TAG, "ClockManagerService not running");
            throw new RuntimeException(new DeadSystemException());
        }
    }
}
