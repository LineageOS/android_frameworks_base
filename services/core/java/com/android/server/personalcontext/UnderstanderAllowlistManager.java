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
import android.content.res.Resources;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.provider.DeviceConfig;
import android.service.personalcontext.Flags;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Manages access to the Personal Context Agent Understanders allowlist, abstracting away multiple
 * sources (primary {@link AllowlistManager}, fallback {@link DeviceConfig}, and platform resource
 * configuration defaults).
 */
public class UnderstanderAllowlistManager {
    private static final String TAG = "UnderstanderAllowlist";

    /**
     * Injector interface for providing dependencies, enabling testing.
     */
    @VisibleForTesting
    public interface Injector {
        /** Get {@link AllowlistManager}. */
        @NonNull
        AllowlistManager getAllowlistManager();

        /** Get {@link Resources}. */
        @NonNull
        Resources getResources();

        /** Get DeviceConfig allowlist string. */
        @Nullable
        default String getDeviceConfigAllowlist(@Nullable String defaultValue) {
            return DeviceConfig.getString(
                    FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                    FeatureConstants.KEY_AGENT_UNDERSTANDER_ALLOWLIST,
                    defaultValue);
        }

        /** Register an OnPropertiesChangedListener with DeviceConfig. */
        default void addDeviceConfigPropertiesChangedListener(
                @NonNull Executor executor,
                @NonNull DeviceConfig.OnPropertiesChangedListener listener) {
            DeviceConfig.addOnPropertiesChangedListener(
                    FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                    executor,
                    listener);
        }

        /** Unregister an OnPropertiesChangedListener from DeviceConfig. */
        default void removeDeviceConfigPropertiesChangedListener(
                @NonNull DeviceConfig.OnPropertiesChangedListener listener) {
            DeviceConfig.removeOnPropertiesChangedListener(listener);
        }
    }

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

    @NonNull
    private final AllowlistManager mAllowlistManager;
    @NonNull
    private final Set<SignedPackage> mDefaultResourceAllowlist;
    private final Executor mExecutor;
    private final Injector mInjector;

    private final SparseArray<ArraySet<Listener>> mUserListeners = new SparseArray<>();
    private final SparseArray<Set<SignedPackage>> mCachedAllowlists = new SparseArray<>();

    @Nullable
    private Set<SignedPackage> mDeviceConfigAllowlist = null;
    private boolean mIsRemoteListenerRegistered = false;
    private boolean mIsDeviceConfigListenerRegistered = false;

    private final Consumer<AllowlistRequest> mRemoteAllowlistListener =
            this::handleRemoteAllowlistChanged;

    private final DeviceConfig.OnPropertiesChangedListener mDeviceConfigListener =
            this::handleDeviceConfigPropertiesChanged;

    public UnderstanderAllowlistManager(@NonNull Context context, @NonNull Executor executor) {
        this(new Injector() {
            @Override
            @NonNull
            public AllowlistManager getAllowlistManager() {
                return Objects.requireNonNull(
                        context.getSystemService(AllowlistManager.class),
                        "AllowlistManager service not found");
            }

            @Override
            @NonNull
            public Resources getResources() {
                return Objects.requireNonNull(
                        context.getResources(),
                        "Resources cannot be null");
            }
        }, executor);
    }

    @VisibleForTesting
    public UnderstanderAllowlistManager(
            @NonNull Injector injector,
            @NonNull Executor executor) {
        mInjector = Objects.requireNonNull(injector, "injector cannot be null");
        mAllowlistManager = Objects.requireNonNull(
                injector.getAllowlistManager(), "allowlistManager cannot be null");
        final Resources resources = Objects.requireNonNull(
                injector.getResources(), "resources cannot be null");
        mDefaultResourceAllowlist = loadDefaultResourceAllowlist(resources);
        mExecutor = Objects.requireNonNull(executor, "executor cannot be null");
        updateDeviceConfigAllowlist();
    }

    /**
     * Returns the effective set of allowed packages for the specified user based on the cached
     * allowlists.
     *
     * @param userId The ID of the user.
     * @return The effective set of allowed packages.
     */
    @NonNull
    private Set<SignedPackage> getEffectiveAllowlistForUser(int userId) {
        final Set<SignedPackage> cached = mCachedAllowlists.get(userId);
        if (cached != null) {
            return cached;
        }
        if (mDeviceConfigAllowlist != null) {
            return mDeviceConfigAllowlist;
        }
        return mDefaultResourceAllowlist;
    }




    /**
     * Fetches the allowlist on-demand for the specified user, invoking the callback on the
     * executor. If an active listener exists for the user and cached data is present from a
     * successful primary query, the cached allowlist is returned immediately.
     *
     * @param userId The ID of the user whose allowlist to fetch.
     * @param callback Callback invoked with the set of allowed packages.
     */
    public void fetchAllowlistForUser(int userId, @NonNull Consumer<Set<SignedPackage>> callback) {
        Objects.requireNonNull(callback, "callback cannot be null");

        mExecutor.execute(() -> {
            final ArraySet<Listener> listeners = mUserListeners.get(userId);
            if (listeners != null && !listeners.isEmpty()) {
                final Set<SignedPackage> cachedPrimary = mCachedAllowlists.get(userId);
                if (cachedPrimary != null) {
                    callback.accept(cachedPrimary);
                    return;
                }
            }

            if (!Flags.allowUnderstanderRegistration()) {
                callback.accept(getEffectiveAllowlistForUser(userId));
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
                mCachedAllowlists.remove(userId);
                callback.accept(getEffectiveAllowlistForUser(userId));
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
            ensureDeviceConfigListenerRegistered();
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
            checkAndUnregisterDeviceConfigListener();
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
            checkAndUnregisterDeviceConfigListener();
        });
    }

    private void updateDeviceConfigAllowlist() {
        final String allowlistString = mInjector.getDeviceConfigAllowlist(null);
        if (allowlistString == null) {
            mDeviceConfigAllowlist = null;
        } else {
            mDeviceConfigAllowlist = parseAllowlistString(allowlistString);
        }
    }

    @NonNull
    private static Set<SignedPackage> loadDefaultResourceAllowlist(@NonNull Resources resources) {
        try {
            final String[] defaultArray = resources.getStringArray(
                    R.array.config_allowlistPersonalContextAgentUnderstanders);
            if (defaultArray != null && defaultArray.length > 0) {
                final Set<SignedPackage> result = new LinkedHashSet<>();
                for (String pkg : defaultArray) {
                    if (pkg != null) {
                        final String trimmed = pkg.trim();
                        if (!trimmed.isEmpty()) {
                            result.add(new SignedPackage(trimmed, (byte[]) null));
                        }
                    }
                }
                return Collections.unmodifiableSet(result);
            }
        } catch (Resources.NotFoundException e) {
            Slog.w(TAG, "Failed to load config_allowlistPersonalContextAgentUnderstanders", e);
        }
        return Collections.emptySet();
    }

    private void ensureDeviceConfigListenerRegistered() {
        if (mIsDeviceConfigListenerRegistered) {
            return;
        }
        mInjector.addDeviceConfigPropertiesChangedListener(
                mExecutor,
                mDeviceConfigListener);
        mIsDeviceConfigListenerRegistered = true;
    }

    private void checkAndUnregisterDeviceConfigListener() {
        if (!mIsDeviceConfigListenerRegistered) {
            return;
        }
        if (mUserListeners.size() > 0) {
            return;
        }
        mInjector.removeDeviceConfigPropertiesChangedListener(mDeviceConfigListener);
        mIsDeviceConfigListenerRegistered = false;
    }

    private void ensureRemoteListenerRegistered() {
        if (mIsRemoteListenerRegistered) {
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
        if (!mIsRemoteListenerRegistered) {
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

    private void handleDeviceConfigPropertiesChanged(@NonNull DeviceConfig.Properties properties) {
        if (!FeatureConstants.NAMESPACE_PERSONAL_CONTEXT.equals(properties.getNamespace())) {
            return;
        }
        if (!properties.getKeyset().contains(FeatureConstants.KEY_AGENT_UNDERSTANDER_ALLOWLIST)) {
            return;
        }

        updateDeviceConfigAllowlist();

        final List<Integer> usersToNotify = new ArrayList<>();
        for (int i = 0; i < mUserListeners.size(); i++) {
            final int userId = mUserListeners.keyAt(i);
            if (mCachedAllowlists.get(userId) == null) {
                usersToNotify.add(userId);
            }
        }

        for (int userId : usersToNotify) {
            dispatchAllowlistChangedToListeners(userId, getEffectiveAllowlistForUser(userId));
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
        if (allowedPackages != null) {
            mCachedAllowlists.put(userId, allowedPackages);
        } else {
            mCachedAllowlists.remove(userId);
        }
        callback.accept(getEffectiveAllowlistForUser(userId));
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
    private static Set<SignedPackage> parseAllowlistString(@Nullable String allowlistString) {
        if (TextUtils.isEmpty(allowlistString)) {
            return Collections.emptySet();
        }
        final String[] packages = allowlistString.split(",");
        final Set<SignedPackage> result = new LinkedHashSet<>();
        for (String pkg : packages) {
            final String trimmed = pkg.trim();
            if (!trimmed.isEmpty()) {
                result.add(new SignedPackage(trimmed, (byte[]) null));
            }
        }
        return Collections.unmodifiableSet(result);
    }

    @Nullable
    private static Set<SignedPackage> parseAllowedPackages(
            int userId,
            @Nullable AllowlistResponse response) {
        if (response == null || response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
            Slog.w(TAG, "Failed allowlist response for user " + userId + ": status="
                    + (response == null ? "null" : response.getStatus()));
            return null;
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

    /**
     * Dumps the effective allowlists.
     *
     * @param fout The print writer to dump to.
     */
    public void dump(@NonNull PrintWriter fout) {
        fout.println("Agent allowlists");
        fout.println("================");
        final ArraySet<Integer> userIds = new ArraySet<>();
        for (int i = 0; i < mCachedAllowlists.size(); i++) {
            userIds.add(mCachedAllowlists.keyAt(i));
        }
        for (int i = 0; i < mUserListeners.size(); i++) {
            userIds.add(mUserListeners.keyAt(i));
        }

        for (int i = 0; i < userIds.size(); i++) {
            final int userId = userIds.valueAt(i);
            final Set<SignedPackage> allowlist = getEffectiveAllowlistForUser(userId);
            fout.println("  User " + userId + ":");
            if (allowlist.isEmpty()) {
                fout.println("    [empty]");
            } else {
                for (SignedPackage sp : allowlist) {
                    fout.println("    " + formatSignedPackage(sp));
                }
            }
        }
        fout.println();
    }

    @NonNull
    private static String formatSignedPackage(@NonNull SignedPackage sp) {
        if (sp.isWildcardPackageName()) {
            return "*";
        }
        if (sp.hasCertificateDigest()) {
            return sp.toString();
        }
        return sp.getPackageName();
    }
}
