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
package com.android.server.devicepolicy;

import android.app.admin.IDevicePolicyValueCallback;
import android.app.admin.PolicyIdentifier;
import android.app.admin.PolicyValue;
import android.app.admin.metadata.PolicyTransportValueConvertor;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

class PolicyCallbackManager implements DevicePolicyEngine.PolicyChangeListener {
    private static final String TAG = "PolicyCallbackManager";

    private final Map<PolicyIdentifier<?>, Set<IDevicePolicyValueCallback>>
            mDeviceWidePolicyCallbacks = new HashMap<>();
    private final Map<IBinder, DeviceWideDeathRecipient> mDeathRecipients = new HashMap<>();
    private final Handler mHandler;

    PolicyCallbackManager(Handler handler) {
        mHandler = handler;
    }

    private final class DeviceWideDeathRecipient implements IBinder.DeathRecipient {
        private final PolicyIdentifier<?> mPolicyIdentifier;
        private final IDevicePolicyValueCallback mCallback;

        DeviceWideDeathRecipient(
                PolicyIdentifier<?> policyIdentifier, IDevicePolicyValueCallback callback) {
            mPolicyIdentifier = policyIdentifier;
            mCallback = callback;
        }

        @Override
        public void binderDied() {
            removeResolvedDeviceWidePolicyCallback(mPolicyIdentifier, mCallback);
            mCallback.asBinder().unlinkToDeath(this, 0);
        }
    }

    public void addResolvedDeviceWidePolicyCallback(
            PolicyIdentifier<?> policyIdentifier, IDevicePolicyValueCallback callback) {
        var deathRecipient = new DeviceWideDeathRecipient(policyIdentifier, callback);
        try {
            callback.asBinder().linkToDeath(deathRecipient, 0);
        } catch (RemoteException e) {
            Log.w(TAG, "Cannot add callback: linkToDeath to listener failed", e);
            return;
        }

        synchronized (mDeviceWidePolicyCallbacks) {
            mDeviceWidePolicyCallbacks
                    .computeIfAbsent(policyIdentifier, k -> new HashSet<>())
                    .add(callback);
            mDeathRecipients.put(callback.asBinder(), deathRecipient);
        }
    }

    public void removeResolvedDeviceWidePolicyCallback(
            PolicyIdentifier<?> policyIdentifier, IDevicePolicyValueCallback callback) {
        synchronized (mDeviceWidePolicyCallbacks) {
            var callbacks = mDeviceWidePolicyCallbacks.get(policyIdentifier);

            if (callbacks == null || !callbacks.remove(callback)) {
                return;
            }

            if (callbacks.isEmpty()) {
                mDeviceWidePolicyCallbacks.remove(policyIdentifier);
            }

            var deathRecipient = mDeathRecipients.remove(callback.asBinder());
            if (deathRecipient != null) {
                callback.asBinder().unlinkToDeath(deathRecipient, 0);
            }
        }
    }

    private <T> void sendDeviceWidePolicyChangedNotifications(
            PolicyIdentifier<T> policyIdentifier,
            PolicyValue<T> newPolicyValue,
            PolicyValue<T> oldPolicyValue) {

        Set<IDevicePolicyValueCallback> callbacks;

        // Copy the callbacks to avoid holding the lock while sending notifications.
        synchronized (mDeviceWidePolicyCallbacks) {
            var registeredCallbacks = mDeviceWidePolicyCallbacks.get(policyIdentifier);
            if (registeredCallbacks == null || registeredCallbacks.isEmpty()) {
                return;
            }
            callbacks = registeredCallbacks.stream().collect(Collectors.toUnmodifiableSet());
        }

        var convertor = PolicyTransportValueConvertor.getInstance(policyIdentifier);
        var newPolicyTransport =
                (newPolicyValue != null) ? convertor.toTransport(newPolicyValue.getValue()) : null;
        var oldPolicyTransport =
                (oldPolicyValue != null) ? convertor.toTransport(oldPolicyValue.getValue()) : null;
        mHandler.post(
                () -> {
                    for (IDevicePolicyValueCallback callback : callbacks) {
                        try {
                            callback.onPolicyValueUpdated(
                                    /* identifier= */ policyIdentifier.getId(),
                                    /* newValue= */ newPolicyTransport,
                                    /* oldValue= */ oldPolicyTransport);
                        } catch (Exception e) {
                            Log.w(TAG, "IDevicePolicyValueCallback threw an exception", e);
                        }
                    }
                });
    }

    @Override
    public <T> void onPolicyChanged(
            PolicyDefinition<T> policyDefinition,
            int userId,
            PolicyValue<T> newPolicyValue,
            PolicyValue<T> oldPolicyValue) {
        PolicyIdentifier<T> policyIdentifier = policyDefinition.getPolicyIdentifier();
        if (policyIdentifier == null) {
            return;
        }

        if (userId == UserHandle.USER_ALL) {
            sendDeviceWidePolicyChangedNotifications(
                    policyIdentifier, newPolicyValue, oldPolicyValue);
        }

        // TODO(b/455548894): Add support for per-user policies.
    }
}
