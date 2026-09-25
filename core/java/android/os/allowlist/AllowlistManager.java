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

package android.os.allowlist;

import static android.Manifest.permission.QUERY_ALLOWLIST;
import static android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED;

import android.annotation.CurrentTimeMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.annotation.TestApi;
import android.app.appfunctions.flags.Flags;
import android.content.Context;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.os.Binder;
import android.os.Bundle;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.SparseBooleanArray;

import com.android.internal.annotations.GuardedBy;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * This class provides access to the system allowlist service. It gives system components the
 * ability to query an allowlist and to listen for changes to an allowlist.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
public final class AllowlistManager {

    /**
     *  An allowlist ID used exclusively for testing.
     */
    @TestApi
    public static final int ALLOWLIST_ID_TEST = 1;
    /** An allowlist ID representing the AppFunctions allowlist */
    public static final int ALLOWLIST_ID_APP_FUNCTION = 2;
    /** An allowlist ID representing the Computer Control target apps allowlist */
    public static final int ALLOWLIST_ID_COMPUTER_CONTROL = 3;
    /** An allowlist ID representing the Computer Control interactor allowlist. */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final int ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR = 4;
    /** An allowlist ID representing the Computer Control target apps denylist */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final int ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS = 5;
    /** An allowlist ID representing the Registered Stores allowlist */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final int ALLOWLIST_ID_REGISTERED_STORE = 6;
    /** An allowlist ID representing the search engine allowlist */
    @FlaggedApi(android.permission.flags.Flags.FLAG_SEARCH_ENGINE_ROLE_ENABLED)
    public static final int ALLOWLIST_ID_SEARCH_ENGINE = 7;

    /**
     * An allowlist ID representing companion cross device authentication allowlist
     */
    @FlaggedApi(android.hardware.biometrics.Flags.FLAG_AGENT_AUTH_XDEVICE_TOKEN)
    public static final int ALLOWLIST_ID_COMPANION_CROSS_DEVICE_AUTHENTICATION = 8;

    /**
     * An allowlist ID representing the agent understanders that can participate in personal context
     * on device.
     */
    @FlaggedApi(
            android.service.personalcontext.Flags
                    .FLAG_ALLOWLIST_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS)
    public static final int ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS = 9;

    @Hide
    @IntDef(prefix = { "ALLOWLIST_ID" }, value = {
            ALLOWLIST_ID_TEST,
            ALLOWLIST_ID_APP_FUNCTION,
            ALLOWLIST_ID_COMPUTER_CONTROL,
            ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR,
            ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS,
            ALLOWLIST_ID_REGISTERED_STORE,
            ALLOWLIST_ID_SEARCH_ENGINE,
            ALLOWLIST_ID_COMPANION_CROSS_DEVICE_AUTHENTICATION,
            ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface AllowlistId {}

    /** A response code indicating the request was successful. */
    public static final int RESPONSE_STATUS_SUCCESS = 0;
    /**
     * A response code indicating the request was unsuccessful, because there was an unknown error.
     */
    public static final int RESPONSE_STATUS_ERROR_UNKNOWN = 1;
    /**
     * A response code indicating the request was unsuccessful, because the remote allowlist
     * provider service couldn't be reached or thrown an error.
     */
    public static final int RESPONSE_STATUS_ERROR_PROVIDER = 2;
    /**
     * A response code indicating the request was unsuccessful, because the request was invalid
     */
    public static final int RESPONSE_STATUS_ERROR_INVALID_REQUEST = 3;
    /**
     * A response code indicating the request was unsuccessful, because there was a network error
     * occurred.
     */
    public static final int RESPONSE_STATUS_ERROR_NETWORK = 4;


    @Hide
    public static final int[] ALLOWLIST_IDS = {
            ALLOWLIST_ID_TEST,
            ALLOWLIST_ID_APP_FUNCTION,
            ALLOWLIST_ID_COMPUTER_CONTROL,
            ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR,
            ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS,
            ALLOWLIST_ID_REGISTERED_STORE,
            ALLOWLIST_ID_SEARCH_ENGINE,
            ALLOWLIST_ID_COMPANION_CROSS_DEVICE_AUTHENTICATION,
            ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS,
    };

    @Hide
    public static final SparseBooleanArray SHELL_DEBUGGABLE_ALLOWLISTS = new SparseBooleanArray();
    static {
        SHELL_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_TEST, true);
        SHELL_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_APP_FUNCTION, true);
        SHELL_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_REGISTERED_STORE, true);
        SHELL_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_SEARCH_ENGINE, true);
        SHELL_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_PERSONAL_CONTEXT_AGENT_UNDERSTANDERS, true);
    }

    @Hide
    public static final SparseBooleanArray ROOT_DEBUGGABLE_ALLOWLISTS = new SparseBooleanArray();
    static {
        ROOT_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_COMPUTER_CONTROL, true);
        ROOT_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_COMPUTER_CONTROL_INTERACTOR, true);
        ROOT_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_COMPUTER_CONTROL_DENIED_TARGETS, true);
        ROOT_DEBUGGABLE_ALLOWLISTS.put(ALLOWLIST_ID_COMPANION_CROSS_DEVICE_AUTHENTICATION, true);
    }

    @Hide
    @IntDef(prefix = { "RESPONSE_STATUS " }, value = {
            RESPONSE_STATUS_SUCCESS,
            RESPONSE_STATUS_ERROR_PROVIDER,
            RESPONSE_STATUS_ERROR_INVALID_REQUEST,
            RESPONSE_STATUS_ERROR_NETWORK,
            RESPONSE_STATUS_ERROR_UNKNOWN
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ResponseStatus {}

    /**
     * {@link AllowlistRequest} data bundle key used to specify a list of packages to query against
     * the allowlist. The value associated with this key must be a list of {@link SignedPackage}.
     *
     * <p>If this key is provided, the query result will be filtered to include only information
     * pertaining to the specified packages.
     *
     * <p>When the allowlist is in the format of a list of packages, the response will contain
     * {@link #RESPONSE_KEY_ALLOWED_PACKAGES} with the filtered list of packages.
     *
     * <p>When the allowlist is in the format of a mapping from packages to
     * target apps, this key can be used either independently or together with
     * {@link #REQUEST_KEY_FILTER_TARGETS}, and the response
     * will contain {@link #RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP} with the filtered mapping.
     */
    public static final String REQUEST_KEY_FILTER_PACKAGES =
            "android.allowlist.request.key.FILTER_PACKAGES";

    /**
     * {@link AllowlistRequest} data bundle key used to specify a list of target apps for each agent
     * to query against the allowlist. The value associated with this key must be a list of
     * {@link SignedPackage}.
     *
     * <p>This key should only be used when the allowlist is in the format of a mapping from
     * packages to target apps. If this key is provided, the query result will be filtered to
     * include only information pertaining to the specified target apps.
     *
     * <p>This key can be used independently or together with {@link #REQUEST_KEY_FILTER_PACKAGES},
     * and the response will contain {@link #RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP} with the
     * filtered mapping.
     */
    public static final String REQUEST_KEY_FILTER_TARGETS =
            "android.allowlist.request.key.FILTER_TARGETS";

    /**
     * {@link AllowlistRequest} data bundle key. It specifies whether to return allowlist info only
     * for installed packages.
     * The value should be a boolean.
     */
    public static final String REQUEST_KEY_INSTALLED_PACKAGES_ONLY =
            "android.allowlist.request.key.INSTALLED_PACKAGES_ONLY";

    /**
     * {@link AllowlistRequest} data bundle key. The value associated with this key is a {@link
     * android.os.UserHandle} specifying the Android device user the request originated from.
     *
     * <p>If absent, the request is assumed to be user independent.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String REQUEST_KEY_USER = "android.allowlist.request.key.USER";

    /**
     * Key for the data in the request for the test provider to specify the response status
     */
    @TestApi
    public static final String REQUEST_KEY_TEST_RESPONSE_STATUS =
            "android.allowlist.request.key.TEST_RESPONSE_STATUS";

    // =============================================================================================
    // PACKAGE LIST DATA KEYS
    // =============================================================================================

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a list of
     * {@link SignedPackage}.
     *
     * <p>When the allowlist is in the format of a list of packages, this key holds the result of an
     * allowlist query.
     *
     * <p>A {@link SignedPackage} in the response list with a package name of "*" indicates that all
     * packages are allowed for the given context.
     */
    public static final String RESPONSE_KEY_ALLOWED_PACKAGES =
            "android.allowlist.response.key.ALLOWED_PACKAGES";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a
     * {@link SignedPackageMultiMap}, which maps each package to a list of its allowed target apps.
     *
     * <p>When the allowlist is in the format of a mapping from packages to target apps. This key
     * holds the result of an allowlist query.
     *
     * <p>A {@link SignedPackage} in the keys of the multimap with a package name of "*" indicates
     * that all packages are allowed for the associated targets.
     *
     * <p>A {@link SignedPackage} in the values of the multimap with a package name of "*" indicates
     * that all packages are allowed as targets for the associated key package.
     */
    public static final String RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP =
            "android.allowlist.response.key.ALLOWED_PACKAGE_MULTI_MAP";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a list of
     * {@link SignedPackageWithMetadata}.
     */
    @FlaggedApi(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA =
            "android.allowlist.response.key.ALLOWED_PACKAGES_WITH_METADATA";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a
     * {@link SignedPackageWithMetadataMultiMap}, which maps each package to a list of its allowed
     * target apps, all with metadata.
     */
    @FlaggedApi(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP =
            "android.allowlist.response.key.ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP";

    // =============================================================================================
    // LIST-LEVEL METADATA KEYS
    // =============================================================================================

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the region is overall supported for the Registered Store
     * allowlist.
     *
     * <p>If absent, the region is assumed to be unsupported (defaults to {@code false}).
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String RESPONSE_KEY_REGISTERED_STORE_REGION_SUPPORTED =
            "android.allowlist.response.key.REGISTERED_STORE_REGION_SUPPORTED";

    // =============================================================================================
    // ENTRY-LEVEL METADATA KEYS
    // =============================================================================================

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is type preinstalled.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_APP_FUNCTION_TYPE_PREINSTALLED =
            "android.allowlist.metadata.key.APP_FUNCTION_TYPE_PREINSTALLED";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is type downloaded.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED =
            "android.allowlist.metadata.key.APP_FUNCTION_TYPE_DOWNLOADED";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is type development.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_COMPUTER_CONTROL_TYPE_DEVELOPMENT =
            "android.allowlist.metadata.key.COMPUTER_CONTROL_TYPE_DEVELOPMENT";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is type preinstalled.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_COMPUTER_CONTROL_TYPE_PREINSTALLED =
            "android.allowlist.metadata.key.COMPUTER_CONTROL_TYPE_PREINSTALLED";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is type downloaded.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_COMPUTER_CONTROL_TYPE_DOWNLOADED =
            "android.allowlist.metadata.key.COMPUTER_CONTROL_TYPE_DOWNLOADED";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * long} indicating the expiration time of an allowlist entry in milliseconds since epoch.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    @CurrentTimeMillisLong
    public static final String METADATA_KEY_COMPUTER_CONTROL_EXPIRATION_TIME_MILLIS =
            "android.allowlist.metadata.key.COMPUTER_CONTROL_EXPIRATION_TIME_MILLIS";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * String} indicating the developer name for the Registered Store allowlist.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_REGISTERED_STORE_DEVELOPER_NAME =
            "android.allowlist.metadata.key.REGISTERED_STORE_DEVELOPER_NAME";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * String} indicating the developer URL for the Registered Store allowlist.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_REGISTERED_STORE_DEVELOPER_URL =
            "android.allowlist.metadata.key.REGISTERED_STORE_DEVELOPER_URL";

    /**
     * {@link AllowlistResponse} data bundle key. The value associated with this key is a {@code
     * boolean} indicating whether the package is restricted due to not following the Registered
     * Store policy; non-compliant packages remain on the allowlist with limited capabilities.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    public static final String METADATA_KEY_REGISTERED_STORE_IS_RESTRICTED =
            "android.allowlist.metadata.key.REGISTERED_STORE_IS_RESTRICTED";

    /**
     * A set of all allowlist response keys representing allowed packages or package mappings.
     */
    @Hide
    public static final Set<String> ALLOWED_PACKAGES_RESPONSE_KEYS = Set.of(
            RESPONSE_KEY_ALLOWED_PACKAGES,
            RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
            RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
            RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP
    );

    @Hide
    public static final String KEY_ALLOWLIST_RESPONSE = "allowlist_response";

    private final Context mContext;
    private final IAllowlistService mService;

    @GuardedBy("mRemoteListeners")
    private final ArrayMap<Consumer<AllowlistRequest>, IOnAllowlistChangedListener>
            mRemoteListeners = new ArrayMap<>();

    @Hide
    public AllowlistManager(@NonNull Context context, @NonNull IAllowlistService service) {
        mContext = context;
        mService = service;
    }

    /**
     * Sends a query to the allowlist, and gets the result back in a callback.
     *
     * @param request A request containing the query for the allowlist
     * @param executor The executor on which the callback will be run
     * @param responseConsumer A consumer to receive the query response from the allowlist
     *
     * @see AllowlistRequest
     * @see AllowlistResponse
     */
    @RequiresPermission(QUERY_ALLOWLIST)
    public void queryAllowlist(@NonNull AllowlistRequest request, @NonNull Executor executor,
            @NonNull Consumer<AllowlistResponse> responseConsumer) {
        Objects.requireNonNull(request, "request cannot be null");
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(responseConsumer, "responseConsumer cannot be null");

        RemoteCallback remoteCallback = new RemoteCallback(result ->
                executor.execute(() -> {
                    if (result == null || !result.containsKey(KEY_ALLOWLIST_RESPONSE)) {
                        responseConsumer.accept(
                                new AllowlistResponse(RESPONSE_STATUS_ERROR_PROVIDER,
                                        Bundle.EMPTY));
                        return;
                    }
                    AllowlistResponse response = result.getParcelable(
                            KEY_ALLOWLIST_RESPONSE, AllowlistResponse.class);
                    responseConsumer.accept(response);
                }));

        try {
            mService.queryAllowlist(request, remoteCallback);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Add a listener for changes to a given allowlist.
     * <p>Note: A listener can be added with different allowlist requests to listen for different
     * allowlist changes.
     *
     * @param request Specify the changes to the allowlist to listen for
     * @param executor The executor on which the callback will be run
     * @param listener A listener for allowlist changes
     */
    @RequiresPermission(QUERY_ALLOWLIST)
    public void addOnAllowlistChangedListener(@NonNull AllowlistRequest request,
            @NonNull Executor executor, @NonNull Consumer<AllowlistRequest> listener) {
        Objects.requireNonNull(request, "request cannot be null");
        Objects.requireNonNull(executor, "executor cannot be null");
        Objects.requireNonNull(listener, "listener cannot be null");

        synchronized (mRemoteListeners) {
            IOnAllowlistChangedListener remoteListener = mRemoteListeners.get(listener);

            if (remoteListener == null) {
                remoteListener = new IOnAllowlistChangedListener.Stub() {
                    @Override
                    public void onAllowlistChanged(@NonNull AllowlistRequest request) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            executor.execute(() -> listener.accept(request));
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                    }
                };
                mRemoteListeners.put(listener, remoteListener);
            }

            try {
                mService.addOnAllowlistChangedListener(request, remoteListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Remove a previously registered listener for an allowlist
     * <p>Note: If a listener has been added with multiple allowlist requests, removing it will stop
     * listening for changes represented by all those allowlist requests.
     *
     * <p>If a listener has not been added, this method will be a no-op.
     *
     * @param listener The listener to remove
     */
    @RequiresPermission(QUERY_ALLOWLIST)
    public void removeOnAllowlistChangedListener(@NonNull Consumer<AllowlistRequest> listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        synchronized (mRemoteListeners) {
            IOnAllowlistChangedListener remoteListener = mRemoteListeners.remove(listener);
            if (remoteListener == null) {
                return;
            }
            try {
                mService.removeOnAllowlistChangedListener(remoteListener);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Enable or disable the test AllowlistProviderService. This no-op provider is only used for
     * CTS tests.
     * @deprecated Use {@link #setTestAllowlistProvider(String)} instead
     */
    @TestApi
    @Deprecated
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_TEST_PROVIDER_ENABLED)
    @RequiresPermission(QUERY_ALLOWLIST)
    public void setTestProviderEnabled(boolean enabled) {
        try {
            mService.setTestProviderEnabled(enabled);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notify listeners currently registered with the test provider, filtered by the requests.
     * This method has no effect on other providers.
     *
     * @param requests The allowlist requests that are registered with listeners
     * @throws IllegalStateException If the test provider isn't currently enabled.
     * @deprecated Use {@link #setTestAllowlistProvider(String)} instead
     */
    @TestApi
    @Deprecated
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_TEST_PROVIDER_ENABLED)
    @RequiresPermission(QUERY_ALLOWLIST)
    public void notifyAllowlistChangedListenersForTestProvider(
            @NonNull List<AllowlistRequest> requests) {
        try {
            mService.notifyAllowlistChangedListenersForTestProvider(requests);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Set the test package name of the allowlist provider service.
     * This is only used for testing.
     */
    @TestApi
    @FlaggedApi(android.permission.flags.Flags.FLAG_ALLOWLIST_TEST_PROVIDER_ENABLED)
    @RequiresPermission(android.Manifest.permission.QUERY_ALLOWLIST)
    public void setTestAllowlistProvider(@Nullable String packageName) {
        try {
            mService.setTestAllowlistProvider(packageName);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
