/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.gesture;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.content.Context;
import android.os.PermissionEnforcer;
import android.os.RemoteException;
import android.util.Pair;
import android.util.Slog;
import android.view.gesture.AidlGestureIntentSubscriptionParams;
import android.view.gesture.AidlGestureIntentSupport;
import android.view.gesture.GestureIntentSubscriptionParams;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentDetector;
import android.view.gesture.IGestureIntentListener;
import android.view.gesture.IGestureIntentManager;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.SystemService;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Central service for handling gesture intent subscriptions and delegating to hardware-specific
 * detectors.
 */
public final class GestureIntentService extends IGestureIntentManager.Stub {
    private static final String TAG = "GestureIntentService";

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final DetectorRegistry mDetectors = new DetectorRegistry();

    @GuardedBy("mLock")
    private final ListenerRegistry mListeners =
            new ListenerRegistry() {
                @Override
                public void onCallbackDied(IGestureIntentListener listener, Object cookie) {
                    super.onCallbackDied(listener, cookie);
                    removeListenerFromDetectors(listener);
                }
            };

    public GestureIntentService(Context context) {
        this(PermissionEnforcer.fromContext(context));
    }

    @VisibleForTesting
    GestureIntentService(PermissionEnforcer enforcer) {
        super(enforcer);
    }

    @Override
    @EnforcePermission(android.Manifest.permission.INJECT_GESTURE_INTENTS)
    public void addGestureIntentDetector(
            @NonNull IGestureIntentDetector detector,
            @NonNull AidlGestureIntentSupport supportAidl) {
        addGestureIntentDetector_enforcePermission();
        Objects.requireNonNull(detector, "detector cannot be null");
        Objects.requireNonNull(supportAidl, "support cannot be null");

        GestureIntentSupport support = new GestureIntentSupport(supportAidl);
        List<Pair<IGestureIntentListener, GestureIntentSubscriptionParams>> listeners =
                new ArrayList<>();
        synchronized (mLock) {
            if (mDetectors.registerOrUpdate(detector, support)) {
                int n = mListeners.beginBroadcast();
                try {
                    for (int i = 0; i < n; i++) {
                        IGestureIntentListener listener = mListeners.getBroadcastItem(i);
                        ListenerRecord listenerRecord = mListeners.get(listener);
                        if (listenerRecord == null || !listenerRecord.isSupportedBy(support)) {
                            continue;
                        }
                        GestureIntentSubscriptionParams params = listenerRecord.getParams();
                        if (params == null) {
                            continue;
                        }
                        listeners.add(Pair.create(listener, params));
                    }
                } finally {
                    mListeners.finishBroadcast();
                }
            }
        }
        for (int i = 0; i < listeners.size(); i++) {
            Pair<IGestureIntentListener, GestureIntentSubscriptionParams> listenerRecord =
                    listeners.get(i);
            try {
                detector.addGestureIntentListener(
                        listenerRecord.first, listenerRecord.second.getAidlObject());
            } catch (RemoteException e) {
                Slog.e(TAG, "addGestureIntentDetector: failed", e);
            }
        }
    }

    @Override
    @EnforcePermission(android.Manifest.permission.INJECT_GESTURE_INTENTS)
    public void removeGestureIntentDetector(@NonNull IGestureIntentDetector detector) {
        removeGestureIntentDetector_enforcePermission();
        Objects.requireNonNull(detector, "detector cannot be null");
        synchronized (mLock) {
            mDetectors.unregisterKey(detector);
        }
    }

    // TODO(b/493654322): add logic to validate the params passed, including checking for the
    // validity of the window tokens.
    // TODO(b/469888622): serialize add/remove listener calls.
    @Override
    @RequiresNoPermission
    public void addGestureIntentListener(
            @NonNull IGestureIntentListener listener,
            @NonNull AidlGestureIntentSubscriptionParams aidlParams) {
        Objects.requireNonNull(listener, "listener cannot be null");
        Objects.requireNonNull(aidlParams, "aidlParams cannot be null");

        GestureIntentSubscriptionParams params = new GestureIntentSubscriptionParams(aidlParams);
        ListenerRecord registeredListener;
        List<Pair<IGestureIntentDetector, GestureIntentSupport>> detectors = new ArrayList<>();
        synchronized (mLock) {
            registeredListener = mListeners.registerOrUpdate(listener, params);
            if (registeredListener == null) {
                Slog.w(TAG, "addGestureIntentListener: failed to register listener");
                return;
            }
            int n = mDetectors.beginBroadcast();
            try {
                for (int i = 0; i < n; i++) {
                    IGestureIntentDetector detector = mDetectors.getBroadcastItem(i);
                    DetectorRecord detectorRecord = mDetectors.get(detector);
                    if (detectorRecord == null) {
                        continue;
                    }
                    GestureIntentSupport support = detectorRecord.getSupport();
                    if (support == null) {
                        continue;
                    }
                    detectors.add(Pair.create(detector, support));
                }
            } finally {
                mDetectors.finishBroadcast();
            }
        }
        for (int i = 0; i < detectors.size(); i++) {
            Pair<IGestureIntentDetector, GestureIntentSupport> detectorRecord = detectors.get(i);
            try {
                if (registeredListener.isSupportedBy(detectorRecord.second)) {
                    detectorRecord.first.addGestureIntentListener(listener, aidlParams);
                } else {
                    detectorRecord.first.removeGestureIntentListener(listener);
                }
            } catch (RemoteException e) {
                Slog.e(TAG, "addGestureIntentListener: failed to sync to detector", e);
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void removeGestureIntentListener(@NonNull IGestureIntentListener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        boolean removed;
        synchronized (mLock) {
            removed = mListeners.unregisterKey(listener);
        }
        if (removed) {
            removeListenerFromDetectors(listener);
        }
    }

    @Override
    @NonNull
    @RequiresNoPermission
    public AidlGestureIntentSupport getGestureIntentSupport() {
        GestureIntentSupport.Builder builder = new GestureIntentSupport.Builder();
        synchronized (mLock) {
            int n = mDetectors.beginBroadcast();
            try {
                for (int i = 0; i < n; i++) {
                    IGestureIntentDetector detector = mDetectors.getBroadcastItem(i);
                    DetectorRecord detectorRecord = mDetectors.get(detector);
                    if (detectorRecord != null) {
                        GestureIntentSupport support = detectorRecord.getSupport();
                        if (support != null) {
                            builder.merge(support);
                        }
                    }
                }
            } finally {
                mDetectors.finishBroadcast();
            }
        }
        return builder.build().getAidlObject();
    }

    private void removeListenerFromDetectors(IGestureIntentListener listener) {
        List<IGestureIntentDetector> detectors = new ArrayList<>();
        synchronized (mLock) {
            int n = mDetectors.beginBroadcast();
            try {
                for (int i = 0; i < n; i++) {
                    IGestureIntentDetector detector = mDetectors.getBroadcastItem(i);
                    detectors.add(detector);
                }
            } finally {
                mDetectors.finishBroadcast();
            }
        }
        for (int i = 0; i < detectors.size(); i++) {
            IGestureIntentDetector detector = detectors.get(i);
            try {
                detector.removeGestureIntentListener(listener);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to remove listener from detector.", e);
            }
        }
    }

    /** Lifecycle class for the {@link GestureIntentService}. */
    public static class Lifecycle extends SystemService {
        private final GestureIntentService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);
            mService = new GestureIntentService(context);
        }

        @Override
        public void onStart() {
            publishBinderService(Context.GESTURE_INTENT_SERVICE, mService);
        }
    }
}
