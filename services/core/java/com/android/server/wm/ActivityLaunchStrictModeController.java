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

import static com.android.server.wm.ActivityTaskManagerDebugConfig.TAG_ATM;
import static com.android.server.wm.ActivityTaskManagerDebugConfig.TAG_WITH_CLASS_NAME;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.IActivityLaunchStrictModeCallback;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;

/**
 * Controller for managing strict mode callbacks and dispatching activity launch violations.
 */
class ActivityLaunchStrictModeController {
    private static final String TAG = TAG_WITH_CLASS_NAME
            ? "ActivityLaunchStrictModeController" : TAG_ATM;

    private final ActivityTaskManagerService mService;
    private final ActivityTaskSupervisor mSupervisor;

    private final int mCallbackMapSizeLimit = 10;

    record StrictModeCallback(IActivityLaunchStrictModeCallback callback,
                              IBinder.DeathRecipient deathRecipient) {}

    @GuardedBy("mCallbacks")
    private final SparseArray<ArrayMap<IBinder, StrictModeCallback>> mCallbacks =
            new SparseArray<>();

    ActivityLaunchStrictModeController(ActivityTaskManagerService service,
            ActivityTaskSupervisor supervisor) {
        mService = service;
        mSupervisor = supervisor;
    }

    private class StrictModeDeathRecipient implements IBinder.DeathRecipient {
        final int mUid;
        final IBinder mCallback;

        StrictModeDeathRecipient(int uid, IBinder callback) {
            mUid = uid;
            mCallback = callback;
        }

        @Override
        public void binderDied() {
            unregisterCallback(mUid, mCallback);
        }
    }

    /**
     * Registers an app callback for activity launch strict mode violations.
     *
     * @param uid the UID for which the callback is registered.
     * @param callback the {@link IActivityLaunchStrictModeCallback} binder to register.
     * @return {@code true} if the callback has been successfully added.
     */
    boolean registerCallback(int uid, @NonNull IActivityLaunchStrictModeCallback callback) {
        if (callback == null) {
            return false;
        }
        IBinder binder = callback.asBinder();
        StrictModeDeathRecipient deathRecipient = new StrictModeDeathRecipient(uid, binder);
        synchronized (mCallbacks) {
            ArrayMap<IBinder, StrictModeCallback> callbackMap = mCallbacks.get(uid);
            if (callbackMap == null) {
                callbackMap = new ArrayMap<>();
                mCallbacks.put(uid, callbackMap);
            } else {
                if (callbackMap.containsKey(binder)) {
                    return false;
                }
                if (callbackMap.size() >= mCallbackMapSizeLimit) {
                    Slog.wtf(TAG,
                            "Too many (" + callbackMap.size() + ") callbacks registered for uid "
                                    + uid + "; " + createPackageCountMap(mCallbacks));
                    return false;
                }
            }
            callbackMap.put(binder, new StrictModeCallback(callback, deathRecipient));
        }
        try {
            binder.linkToDeath(deathRecipient, 0);
        } catch (RemoteException e) {
            unregisterCallback(uid, binder);
            return false;
        }
        return true;
    }

    /**
     * Unregisters a callback for activity launch strict mode violations.
     *
     * @param uid the UID for which the callback is registered.
     * @param callback the {@link IActivityLaunchStrictModeCallback} binder to unregister.
     */
    void unregisterCallback(int uid, @NonNull IActivityLaunchStrictModeCallback callback) {
        if (callback != null) {
            unregisterCallback(uid, callback.asBinder());
        }
    }

    private void unregisterCallback(int uid, IBinder binder) {
        if (binder == null) {
            return;
        }
        StrictModeCallback removed;
        synchronized (mCallbacks) {
            ArrayMap<IBinder, StrictModeCallback> callbackMap = mCallbacks.get(uid);
            if (callbackMap == null || !callbackMap.containsKey(binder)) {
                return;
            }
            removed = callbackMap.remove(binder);
            if (callbackMap.isEmpty()) {
                mCallbacks.remove(uid);
            }
        }
        if (removed != null) {
            try {
                binder.unlinkToDeath(removed.deathRecipient, 0);
            } catch (NoSuchElementException ignored) {
                // Recipient was already unlinked or linkToDeath failed.
            }
        }
    }

    @Nullable
    private Map<IBinder, StrictModeCallback> getCallbacks(int uid) {
        synchronized (mCallbacks) {
            ArrayMap<IBinder, StrictModeCallback> callbackMap = mCallbacks.get(uid);
            if (callbackMap == null) {
                return null;
            }
            return new ArrayMap<>(callbackMap);
        }
    }

    /**
     * Notifies registered callbacks for the given UID about a background activity launch strict
     * mode violation.
     */
    void notifyBackgroundActivityLaunchViolation(int uid, @NonNull String message) {
        Map<IBinder, StrictModeCallback> callbacks = getCallbacks(uid);
        if (callbacks == null) {
            return;
        }
        for (Map.Entry<IBinder, StrictModeCallback> callbackEntry : callbacks.entrySet()) {
            try {
                callbackEntry.getValue().callback.onBackgroundActivityLaunchViolation(message);
            } catch (RemoteException e) {
                unregisterCallback(uid, callbackEntry.getKey());
            }
        }
    }

    /**
     * Notifies registered callbacks for the given UID about a task trampoline strict mode
     * violation.
     */
    void notifyTaskTrampolineViolation(int uid, @NonNull String message) {
        Map<IBinder, StrictModeCallback> callbacks = getCallbacks(uid);
        if (callbacks == null) {
            return;
        }
        for (Map.Entry<IBinder, StrictModeCallback> callbackEntry : callbacks.entrySet()) {
            try {
                callbackEntry.getValue().callback.onTaskTrampolineViolation(message);
            } catch (RemoteException e) {
                unregisterCallback(uid, callbackEntry.getKey());
            }
        }
    }

    private Map<String, Integer> createPackageCountMap(
            SparseArray<ArrayMap<IBinder, StrictModeCallback>> callbacks) {
        Map<String, Integer> result = new TreeMap<>();
        for (int i = callbacks.size(); i-- > 0; ) {
            result.put(Integer.toString(callbacks.keyAt(i)), callbacks.valueAt(i).size());
        }
        return result;
    }
}
