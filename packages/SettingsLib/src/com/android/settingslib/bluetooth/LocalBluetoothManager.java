/*
 * Copyright (C) 2011 The Android Open Source Project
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

package com.android.settingslib.bluetooth;

import android.content.Context;
import android.os.Handler;
import android.os.UserHandle;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresPermission;

import java.lang.ref.WeakReference;

/**
 * LocalBluetoothManager provides a simplified interface on top of a subset of the Bluetooth API.
 * Note that {@link #getInstance} will return null if there is no Bluetooth adapter on this device,
 * and callers must be prepared to handle this case.
 */
public class LocalBluetoothManager {
    private static final String TAG = "LocalBluetoothManager";

    /** Singleton instance. */
    private static LocalBluetoothManager sInstance;

    private final Context mContext;

    /** If a BT-related activity is in the foreground, this will be it. */
    private WeakReference<Context> mForegroundActivity;

    private final LocalBluetoothAdapter mLocalAdapter;

    private final CachedBluetoothDeviceManager mCachedDeviceManager;

    /** The Bluetooth profile manager. */
    private final LocalBluetoothProfileManager mProfileManager;

    /** The broadcast receiver event manager. */
    private final BluetoothEventManager mEventManager;

    private int mCachedFocusedDisplayId = -1;

    /**
     * Returns the singleton instance of {@link LocalBluetoothManager}, initializing it with default
     * parameters (null Handler and null UserHandle) if it has not been initialized yet.
     *
     * <p>If your process requires a custom configuration (e.g., SystemUI requiring a background
     * Handler and UserHandle.ALL), you MUST call {@link #create} first to initialize the manager.
     * Calling {@code getInstance} before {@code create} will initialize the manager with default
     * parameters, and subsequent calls to {@code create} will ignore the custom parameters.
     */
    @Nullable
    public static synchronized LocalBluetoothManager getInstance(
            Context context, BluetoothManagerCallback onInitCallback) {
        if (sInstance == null) {
            LocalBluetoothAdapter adapter =
                    LocalBluetoothAdapter.getInstance(context, context.getUser());
            if (adapter == null) {
                return null;
            }
            // This will be around as long as this process is
            sInstance =
                    new LocalBluetoothManager(
                            adapter, context, /* handler= */ null, /* userHandle= */ null);
            if (onInitCallback != null) {
                onInitCallback.onBluetoothManagerInitialized(
                        context.getApplicationContext(), sInstance);
            }
        }

        return sInstance;
    }

    /**
     * Returns the existing instance of {@link LocalBluetoothManager} if already initialized, or
     * creates a new one if not. Returns null if Bluetooth is not supported for this hardware.
     *
     * <p>If this manager has already been initialized (e.g. via {@link #getInstance} or another
     * {@link #create} call), the existing instance is returned and the passed parameters are
     * ignored.
     */
    @Nullable
    public static LocalBluetoothManager create(Context context, Handler handler) {
        synchronized (LocalBluetoothManager.class) {
            if (sInstance != null) {
                Log.w(
                        TAG,
                        "LocalBluetoothManager is already initialized. "
                                + "The passed Handler will be ignored.");
                return sInstance;
            }
            LocalBluetoothAdapter adapter = LocalBluetoothAdapter.getInstance(context);
            if (adapter == null) {
                return null;
            }
            sInstance =
                    new LocalBluetoothManager(
                            adapter, context, handler, /* userHandle= */ null);
            return sInstance;
        }
    }

    /**
     * Returns the existing instance of {@link LocalBluetoothManager} if already initialized, or
     * creates a new one if not. Returns null if Bluetooth is not supported for this hardware.
     *
     * <p>Allows to specify a {@link UserHandle} for which to receive bluetooth events.
     *
     * <p>Requires {@link android.Manifest.permission#INTERACT_ACROSS_USERS_FULL} permission.
     *
     * <p>If this manager has already been initialized (e.g. via {@link #getInstance} or another
     * {@link #create} call), the existing instance is returned and the passed parameters are
     * ignored.
     */
    @Nullable
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    public static LocalBluetoothManager create(
            Context context, Handler handler, UserHandle userHandle) {
        synchronized (LocalBluetoothManager.class) {
            if (sInstance != null) {
                Log.w(
                        TAG,
                        "LocalBluetoothManager is already initialized. "
                                + "The passed Handler and UserHandle will be ignored.");
                return sInstance;
            }
            LocalBluetoothAdapter adapter = LocalBluetoothAdapter.getInstance(context, userHandle);
            if (adapter == null) {
                return null;
            }
            sInstance = new LocalBluetoothManager(adapter, context, handler, userHandle);
            return sInstance;
        }
    }

    private LocalBluetoothManager(
            LocalBluetoothAdapter adapter,
            Context context,
            Handler handler,
            UserHandle userHandle) {
        mContext = context.getApplicationContext();
        mLocalAdapter = adapter;
        mCachedDeviceManager = new CachedBluetoothDeviceManager(mContext, this);
        mEventManager =
                new BluetoothEventManager(
                        mLocalAdapter, this, mCachedDeviceManager, mContext, handler, userHandle);
        mProfileManager =
                new LocalBluetoothProfileManager(
                        mContext, mLocalAdapter, mCachedDeviceManager, mEventManager);

        mProfileManager.updateLocalProfiles();
        mEventManager.readPairedDevices();
    }

    public LocalBluetoothAdapter getBluetoothAdapter() {
        return mLocalAdapter;
    }

    public Context getContext() {
        return mContext;
    }

    public Context getForegroundActivity() {
        return mForegroundActivity == null ? null : mForegroundActivity.get();
    }

    public boolean isForegroundActivity() {
        return mForegroundActivity != null && mForegroundActivity.get() != null;
    }

    public synchronized void setForegroundActivity(Context context) {
        if (context != null) {
            Log.d(TAG, "setting foreground activity to non-null context");
            mForegroundActivity = new WeakReference<>(context);
            mCachedFocusedDisplayId = context.getDisplayId();
        } else {
            if (mForegroundActivity != null) {
                Log.d(TAG, "setting foreground activity to null");
                mForegroundActivity = null;
            }
        }
    }

    public CachedBluetoothDeviceManager getCachedDeviceManager() {
        return mCachedDeviceManager;
    }

    public BluetoothEventManager getEventManager() {
        return mEventManager;
    }

    public LocalBluetoothProfileManager getProfileManager() {
        return mProfileManager;
    }

    /** The displayId cached from the latest focussed display. */
    public int getCachedFocussedDisplayId() {
        return mCachedFocusedDisplayId;
    }

    /** Callback interface for being notified when the LocalBluetoothManager is initialized. */
    public interface BluetoothManagerCallback {
        /**
         * Called when the LocalBluetoothManager has been initialized.
         *
         * @param appContext the application context
         * @param bluetoothManager the initialized LocalBluetoothManager instance
         */
        void onBluetoothManagerInitialized(
                Context appContext, LocalBluetoothManager bluetoothManager);
    }
}
