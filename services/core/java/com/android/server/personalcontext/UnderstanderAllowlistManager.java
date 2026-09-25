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

package com.android.server.personalcontext;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.service.personalcontext.Flags;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Wraps access to {@link AllowlistManager} specifically for Personal Context Agent Understanders
 * ({@link AllowlistManager#ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS}).
 *
 * <p>Provides:
 * <ul>
 *   <li>On-demand asynchronous fetching of the allowlist for a given user ID, serving
 *       implicitly from cache when an active listener is registered for that user and cached
 *       data is present.</li>
 *   <li>Per-user listener registration and unregistration for allowlist change notifications.</li>
 *   <li>Automatic cache clearing when there are no active listeners for a user.</li>
 * </ul>
 *
 * <p>Under the hood, this manager registers a single device-wide listener with
 * {@link AllowlistManager} using an empty bundle (to catch system-wide change broadcasts from the
 * allowlist provider), and routes change notifications to the appropriate per-user listeners by
 * fetching the updated allowlist for affected users.
 */
public class UnderstanderAllowlistManager {
    private static final String TAG = "UnderstanderAllowlist";

    /**
     * Listener interface to be notified when the agent understander allowlist changes for a user.
     */
    @FunctionalInterface
    public interface Listener {
        /**
         * Invoked when the allowlist changes for the specified user.
         *
         * @param userId The ID of the user whose allowlist changed.
         * @param allowedPackages The updated set of allowed packages for this user.
         */
        void onAllowlistChanged(int userId, @NonNull Set<SignedPackage> allowedPackages);
    }

    @Nullable
    private final AllowlistManager mAllowlistManager;
    private final Executor mExecutor;

    private final SparseArray<ArraySet<Listener>> mUserListeners = new SparseArray<>();
    private final SparseArray<Set<SignedPackage>> mCachedAllowlists = new SparseArray<>();
    private boolean mIsRemoteListenerRegistered = false;

    private final Consumer<AllowlistRequest> mRemoteAllowlistListener =
            this::handleRemoteAllowlistChanged;

    public UnderstanderAllowlistManager(@NonNull Context context, @NonNull Executor executor) {
        this(context.getSystemService(AllowlistManager.class), executor);
    }

    @VisibleForTesting
    public UnderstanderAllowlistManager(
            @Nullable AllowlistManager allowlistManager,
            @NonNull Executor executor) {
        mAllowlistManager = allowlistManager;
        mExecutor = Objects.requireNonNull(executor, "executor cannot be null");
    }

    /**
     * Fetches the allowlist on-demand for the specified user, invoking the callback on the
     * executor. If an active listener exists for the user and cached data is present, the cached
     * allowlist is returned immediately.
     *
     * @param userId The ID of the user whose allowlist to fetch.
     * @param callback Callback invoked with the set of allowed packages (empty if query fails or is
     *                 empty).
     */
    public void fetchAllowlistForUser(int userId, @NonNull Consumer<Set<SignedPackage>> callback) {
        Objects.requireNonNull(callback, "callback cannot be null");

        mExecutor.execute(() -> {
            final ArraySet<Listener> listeners = mUserListeners.get(userId);
            if (listeners != null && !listeners.isEmpty()) {
                final Set<SignedPackage> cached = mCachedAllowlists.get(userId);
                if (cached != null) {
                    callback.accept(cached);
                    return;
                }
            }

            if (!Flags.allowUnderstanderRegistration() || mAllowlistManager == null) {
                callback.accept(Collections.emptySet());
                return;
            }

            final Bundle requestData = new Bundle();
            requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
            requestData.putParcelable(AllowlistManager.REQUEST_KEY_USER, UserHandle.of(userId));

            final AllowlistRequest request = new AllowlistRequest(
                    AllowlistManager.ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS,
                    requestData);

            try {
                mAllowlistManager.queryAllowlist(
                        request,
                        mExecutor,
                        response -> handleAllowlistResponse(userId, response, callback));
            } catch (Exception e) {
                Slog.w(TAG, "Failed to query AllowlistManager for user " + userId, e);
                callback.accept(Collections.emptySet());
            }
        });
    }

    /**
     * Registers a listener for allowlist changes for the specified user, executing callbacks on
     * the executor.
     *
     * @param userId The user ID to listen for.
     * @param listener The listener to register.
     */
    public void registerListener(int userId, @NonNull Listener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        mExecutor.execute(() -> {
            ArraySet<Listener> listeners = mUserListeners.get(userId);
            if (listeners == null) {
                listeners = new ArraySet<>();
                mUserListeners.put(userId, listeners);
            }
            listeners.add(listener);

            ensureRemoteListenerRegistered();
        });
    }


    /**
     * Unregisters the listener across all registered users. For any users that have no remaining
     * listeners, their cached allowlist is cleared.
     *
     * @param listener The listener to unregister.
     */
    public void unregisterListener(@NonNull Listener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        mExecutor.execute(() -> {
            for (int i = mUserListeners.size() - 1; i >= 0; i--) {
                final int userId = mUserListeners.keyAt(i);
                final ArraySet<Listener> listeners = mUserListeners.valueAt(i);
                listeners.remove(listener);
                if (listeners.isEmpty()) {
                    mUserListeners.removeAt(i);
                    mCachedAllowlists.remove(userId);
                }
            }
            checkAndUnregisterRemoteListener();
        });
    }

    /**
     * Clears all cached state and listeners for the specified user.
     *
     * @param userId The user ID to cleanup.
     */
    public void cleanupUser(int userId) {
        mExecutor.execute(() -> {
            mCachedAllowlists.remove(userId);
            mUserListeners.remove(userId);
            checkAndUnregisterRemoteListener();
        });
    }

    private void ensureRemoteListenerRegistered() {
        if (mIsRemoteListenerRegistered || mAllowlistManager == null) {
            return;
        }
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }

        final AllowlistRequest request = new AllowlistRequest(
                AllowlistManager.ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS,
                Bundle.EMPTY);
        try {
            mAllowlistManager.addOnAllowlistChangedListener(
                    request,
                    mExecutor,
                    mRemoteAllowlistListener);
            mIsRemoteListenerRegistered = true;
        } catch (Exception e) {
            Slog.w(TAG, "Failed to register allowlist changed listener with AllowlistManager", e);
        }
    }

    private void checkAndUnregisterRemoteListener() {
        if (!mIsRemoteListenerRegistered || mAllowlistManager == null) {
            return;
        }
        if (mUserListeners.size() > 0) {
            return;
        }

        try {
            mAllowlistManager.removeOnAllowlistChangedListener(mRemoteAllowlistListener);
            mIsRemoteListenerRegistered = false;
        } catch (Exception e) {
            Slog.w(TAG, "Failed to remove allowlist changed listener from AllowlistManager", e);
        }
    }

    private void handleRemoteAllowlistChanged(@NonNull AllowlistRequest request) {
        if (request.getAllowlistId()
                != AllowlistManager.ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS) {
            return;
        }

        final UserHandle user = request.getData().getParcelable(
                AllowlistManager.REQUEST_KEY_USER, UserHandle.class);

        final List<Integer> targetUserIds = new ArrayList<>();
        if (user != null && user.getIdentifier() != UserHandle.USER_ALL) {
            final int userId = user.getIdentifier();
            if (mUserListeners.contains(userId)) {
                targetUserIds.add(userId);
                mCachedAllowlists.remove(userId);
            }
        } else {
            for (int i = 0; i < mUserListeners.size(); i++) {
                final int userId = mUserListeners.keyAt(i);
                targetUserIds.add(userId);
                mCachedAllowlists.remove(userId);
            }
        }

        for (int userId : targetUserIds) {
            fetchAllowlistForUser(userId, allowedPackages -> {
                dispatchAllowlistChangedToListeners(userId, allowedPackages);
            });
        }
    }

    private void handleAllowlistResponse(
            int userId,
            @Nullable AllowlistResponse response,
            @NonNull Consumer<Set<SignedPackage>> callback) {
        final Set<SignedPackage> allowedPackages = parseAllowedPackages(userId, response);
        final ArraySet<Listener> listeners = mUserListeners.get(userId);
        if (listeners != null && !listeners.isEmpty()) {
            mCachedAllowlists.put(userId, allowedPackages);
        } else {
            mCachedAllowlists.remove(userId);
        }
        callback.accept(allowedPackages);
    }

    private void dispatchAllowlistChangedToListeners(
            int userId,
            @NonNull Set<SignedPackage> allowedPackages) {
        final ArraySet<Listener> listeners = mUserListeners.get(userId);
        if (listeners == null || listeners.isEmpty()) {
            return;
        }
        final ArraySet<Listener> listenersCopy = new ArraySet<>(listeners);
        for (int i = 0; i < listenersCopy.size(); i++) {
            final Listener listener = listenersCopy.valueAt(i);
            listener.onAllowlistChanged(userId, allowedPackages);
        }
    }

    @NonNull
    private static Set<SignedPackage> parseAllowedPackages(
            int userId,
            @Nullable AllowlistResponse response) {
        if (response == null || response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
            Slog.w(TAG, "Failed allowlist response for user " + userId + ": status="
                    + (response == null ? "null" : response.getStatus()));
            return Collections.emptySet();
        }

        final Bundle data = response.getData();
        final List<SignedPackage> packages = data.getParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES,
                SignedPackage.class);
        final List<SignedPackageWithMetadata> packagesWithMetadata = data.getParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                SignedPackageWithMetadata.class);

        final Set<SignedPackage> allowedPackages = new LinkedHashSet<>();
        if (packages != null) {
            allowedPackages.addAll(packages);
        }
        if (packagesWithMetadata != null) {
            for (SignedPackageWithMetadata spwm : packagesWithMetadata) {
                if (spwm != null && spwm.getSignedPackage() != null) {
                    allowedPackages.add(spwm.getSignedPackage());
                }
            }
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Parsed " + allowedPackages.size()
                    + " allowed packages for user " + userId);
        }

        return Collections.unmodifiableSet(allowedPackages);
    }
}
