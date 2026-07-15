/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.app.appfunctions;

import static android.app.appfunctions.AppFunctionException.ERROR_DISABLED;
import static android.app.appfunctions.AppFunctionException.ERROR_SYSTEM_ERROR;
import static android.app.appfunctions.AppFunctionManagerHelper.buildCancellationSignal;
import static android.app.appfunctions.AppFunctionManagerHelper.executionExceptionToErrorCode;
import static android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_FUNCTION_MANAGER;
import static android.app.appfunctions.flags.Flags.FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS;

import android.app.AppInteractionSession;
import android.Manifest;
import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.annotation.UserHandleAware;
import android.app.Activity;
import android.app.Service;
import android.app.appfunctions.AppFunctionManagerHelper.AppFunctionNotFoundException;
import android.app.appsearch.AppSearchManager;
import android.content.Context;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.OutcomeReceiver;
import android.os.ParcelableException;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Provides access to App Functions.
 *
 * <p>See {@link android.app.appfunctions} for a comprehensive overview of App Functions.
 */
@FlaggedApi(FLAG_ENABLE_APP_FUNCTION_MANAGER)
@SystemService(Context.APP_FUNCTION_SERVICE)
public final class AppFunctionManager {
    private static final String TAG = "AppFunctionManager";

    /**
     * Application level {@link android.content.pm.PackageManager.Property} tag that informs the
     * system whether the app supports runtime user control when invoking app functions.
     *
     * <p>Setting this property to {@code true} indicates that the app supports runtime user
     * control. Therefore, the system will no longer automatically grant "always allow" access to
     * the caller at package installation time.
     *
     * <p>Setting this property to {@code false} (or leaving it unset) indicates that the app has
     * not migrated to runtime user control. To maintain compatibility, the system will grant the
     * caller "always allow" access by default. However, users can still manually adjust the
     * permission in system settings to restrict or block this access.
     *
     * <p>This property will stop being respected in a future Android release.
     *
     * <p><b>Syntax:</b>
     *
     * <pre>
     * &lt;application&gt;
     *   &lt;property
     *     android:name="android.app.appfunctions.PROPERTY_SUPPORTS_APP_FUNCTION_USER_CONTROL"
     *     android:value="true|false"/&gt;
     * &lt;/application&gt;
     * </pre>
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
    public static final String PROPERTY_SUPPORT_APP_FUNCTION_USER_CONTROL =
            "android.app.appfunctions.PROPERTY_SUPPORTS_APP_FUNCTION_USER_CONTROL";

    /**
     * The default state of the app function.
     *
     * <p>To reset the enabled state to the default value, call {@link #setAppFunctionEnabled} with
     * this value.
     */
    public static final int APP_FUNCTION_STATE_DEFAULT = 0;

    /**
     * The app function is enabled.
     *
     * <p>To enable an app function, call {@link #setAppFunctionEnabled} with this value.
     */
    public static final int APP_FUNCTION_STATE_ENABLED = 1;

    /**
     * The app function is disabled.
     *
     * <p>To disable an app function, call {@link #setAppFunctionEnabled} with this value.
     */
    public static final int APP_FUNCTION_STATE_DISABLED = 2;

    private final IAppFunctionManager mService;
    private final Context mContext;

    /** The enabled state of the app function. */
    @Hide
    @IntDef(
            prefix = {"APP_FUNCTION_STATE_"},
            value = {
                APP_FUNCTION_STATE_DEFAULT,
                APP_FUNCTION_STATE_ENABLED,
                APP_FUNCTION_STATE_DISABLED
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface EnabledState {}

    private final Object mRegistryLock = new Object();

    @GuardedBy("mRegistryLock")
    @Nullable
    private AppFunctionRegistry mRegistry;

    /**
     * Creates an instance.
     *
     * @param service An interface to the backing service.
     * @param context A {@link Context}.
     */
    @Hide
    public AppFunctionManager(IAppFunctionManager service, Context context) {
        mService = service;
        mContext = context;
    }

    @NonNull
    private AppFunctionRegistry ensureRegistry() {
        synchronized (mRegistryLock) {
            if (mRegistry == null) {
                mRegistry = new AppFunctionRegistry(mContext);
            }
            return mRegistry;
        }
    }

    /**
     * Executes the app function.
     *
     * <p>Applications can execute functions they define. To execute functions defined in another
     * component, the caller must have the {@link Manifest.permission#EXECUTE_APP_FUNCTIONS} or
     * {@link Manifest.permission#EXECUTE_APP_FUNCTIONS_SYSTEM} permissions.
     *
     * <p>A function can only be executed while its {@link AppFunctionState#isEnabled} is true.
     *
     * <p>See {@link AppFunctionException} for possible failures.
     *
     * @param request the request to execute the app function
     * @param executor the executor to run the callback
     * @param cancellationSignal the cancellation signal to cancel the execution.
     * @param callback the callback to receive the function execution result or error.
     */
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM
            },
            conditional = true)
    @UserHandleAware
    public void executeAppFunction(
            @NonNull ExecuteAppFunctionRequest request,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull CancellationSignal cancellationSignal,
            @NonNull OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        ExecuteAppFunctionAidlRequest aidlRequest =
                new ExecuteAppFunctionAidlRequest(
                        request,
                        mContext.getUser(),
                        mContext.getPackageName(),
                        /* requestTime= */ SystemClock.elapsedRealtime(),
                        /* requestWallTime= */ System.currentTimeMillis());
        executeAppFunction(aidlRequest, executor, cancellationSignal, callback);
    }

    /**
     * Executes the app function with an {@link AppInteractionSession}.
     *
     * <p>Applications can execute functions they define. To execute functions defined in another
     * component, the caller must have the {@link Manifest.permission#EXECUTE_APP_FUNCTIONS} or
     * {@link Manifest.permission#EXECUTE_APP_FUNCTIONS_SYSTEM} permissions.
     *
     * <p>A function can only be executed while its {@link AppFunctionState#isEnabled} is true.
     *
     * <p>See {@link AppFunctionException} for possible failures.
     *
     * @see android.app.AppInteractionManager#createSession
     * @param appInteractionSession the app interaction session to associate with the function
     *     execution.
     * @param request the request to execute the app function
     * @param executor the executor to run the callback
     * @param cancellationSignal the cancellation signal to cancel the execution.
     * @param callback the callback to receive the function execution result or error.
     */
    @FlaggedApi(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM
            },
            conditional = true)
    @UserHandleAware
    public void executeAppFunction(
            @NonNull AppInteractionSession appInteractionSession,
            @NonNull ExecuteAppFunctionRequest request,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull CancellationSignal cancellationSignal,
            @NonNull OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        Objects.requireNonNull(appInteractionSession);
        Objects.requireNonNull(request);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        ExecuteAppFunctionAidlRequest aidlRequest =
                new ExecuteAppFunctionAidlRequest(
                        request,
                        mContext.getUser(),
                        mContext.getPackageName(),
                        /* requestTime= */ SystemClock.elapsedRealtime(),
                        /* requestWallTime= */ System.currentTimeMillis(),
                        appInteractionSession.getInterface());
        executeAppFunction(aidlRequest, executor, cancellationSignal, callback);
    }

    private void executeAppFunction(
            @NonNull ExecuteAppFunctionAidlRequest aidlRequest,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull CancellationSignal cancellationSignal,
            @NonNull OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        try {
            ICancellationSignal cancellationTransport =
                    mService.executeAppFunction(
                            aidlRequest,
                            new IExecuteAppFunctionCallback.Stub() {
                                @Override
                                public void onSuccess(ExecuteAppFunctionResponse result) {
                                    try {
                                        executor.execute(
                                                () -> {
                                                    callback.onResult(result);
                                                });
                                    } catch (RuntimeException e) {
                                        // Ideally shouldn't happen since errors are wrapped into
                                        // the response, but we catch it here for additional safety.
                                        executor.execute(
                                                () ->
                                                        callback.onError(
                                                                new AppFunctionException(
                                                                        ERROR_SYSTEM_ERROR,
                                                                        e.getMessage())));
                                    }
                                }

                                @Override
                                public void onError(AppFunctionException exception) {
                                    executor.execute(() -> callback.onError(exception));
                                }
                            });
            if (cancellationTransport != null) {
                cancellationSignal.setRemote(cancellationTransport);
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the runtime state of the specified app functions.
     *
     * <p>This includes runtime-changing properties such as whether the functions are currently
     * enabled or disabled. Functions that do not exist or are not visible to the calling
     * application will be silently omitted from the result list.
     *
     * <p>This method follows the same permission rules as {@link #searchAppFunctions}.
     *
     * <p>See {@link #getAppFunctionActivityStates} for retrieving the states of app functions
     * associated with a specific activity.
     *
     * <p>See {@link #searchAppFunctions} on how to retrieve the {@link AppFunctionMetadata} of app
     * functions.
     *
     * <p>See {@link #observeAppFunctions} for observing changes to app functions' {@link
     * AppFunctionMetadata} and {@link AppFunctionState}s.
     *
     * @param appFunctionNames The names of the app functions to request the state for.
     * @param executor The executor to run the callback.
     * @param callback The callback to receive the function state result.
     */
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    @UserHandleAware
    public void getAppFunctionStates(
            @NonNull List<AppFunctionName> appFunctionNames,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<List<AppFunctionState>, Exception> callback) {
        Objects.requireNonNull(appFunctionNames);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mService.getAppFunctionStates(
                    appFunctionNames,
                    mContext.getPackageName(),
                    mContext.getUserId(),
                    new IGetAppFunctionStatesCallback.Stub() {
                        @Override
                        public void onSuccess(AppFunctionStateList states) {
                            executor.execute(
                                    () -> {
                                        callback.onResult(states.getList());
                                    });
                        }

                        @Override
                        public void onError(ParcelableException exception) {
                            executor.execute(
                                    () -> {
                                        if (exception.getCause() == null) {
                                            callback.onError(
                                                    new RuntimeException(
                                                            "Unknown remote failure."));
                                        } else {
                                            callback.onError(
                                                    new RuntimeException(exception.getCause()));
                                        }
                                    });
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the registered app functions for the specified activities.
     *
     * <p>Each {@link AppFunctionActivityState} contains the set of registered {@link
     * AppFunctionName}s associated with a requested {@link AppFunctionActivityId}.
     *
     * <p>Functions that do not exist or are not visible to the calling application will be silently
     * omitted from the result. Requested activities that have no registered functions will be
     * omitted from the result.
     *
     * <p>See {@link AppFunctionActivityId} for potential usages, including conversion from {@link
     * android.service.voice.VoiceInteractionSession.ActivityId}.
     *
     * <p>This method follows the same permission rules as {@link #searchAppFunctions}.
     *
     * <p>See {@link #getAppFunctionStates} for retrieving the runtime state of app functions based
     * on their names.
     *
     * <p>See {@link #searchAppFunctions} on how to retrieve the {@link AppFunctionMetadata} of app
     * functions.
     *
     * <p>See {@link #observeAppFunctions} for observing changes to app functions' {@link
     * AppFunctionMetadata} and {@link AppFunctionState}s.
     *
     * @param activityIds The set of activity IDs to retrieve function states for.
     * @param executor The executor to run the callback.
     * @param callback The callback to receive the list of activity states.
     * @see android.service.voice.VoiceInteractionSession#getAppFunctionActivityId
     */
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    @UserHandleAware
    public void getAppFunctionActivityStates(
            @NonNull Set<AppFunctionActivityId> activityIds,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<List<AppFunctionActivityState>, Exception> callback) {
        Objects.requireNonNull(activityIds);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mService.getAppFunctionActivityStates(
                    new ArrayList<>(activityIds),
                    mContext.getPackageName(),
                    mContext.getUserId(),
                    new IGetAppFunctionActivityStatesCallback.Stub() {
                        @Override
                        public void onSuccess(AppFunctionActivityStateList states) {
                            executor.execute(
                                    () -> {
                                        callback.onResult(states.getList());
                                    });
                        }

                        @Override
                        public void onError(ParcelableException exception) {
                            executor.execute(
                                    () -> {
                                        if (exception.getCause() == null) {
                                            callback.onError(
                                                    new RuntimeException(
                                                            "Unknown remote failure."));
                                        } else {
                                            callback.onError(
                                                    new RuntimeException(exception.getCause()));
                                        }
                                    });
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Searches app function {@link AppFunctionMetadata}s.
     *
     * <p>Note that the state is not guaranteed to be the latest, as metadata can change between
     * request and execute times when apps are updated.
     *
     * <p>The calling app can search for:
     *
     * <ul>
     *   <li>Functions in its own package (no permission required).
     *   <li>Functions in other packages that it is allowed to query via {@link
     *       android.content.pm.PackageManager#canPackageQuery} when holding the {@link
     *       android.Manifest.permission#EXECUTE_APP_FUNCTIONS} permission.
     *   <li>Functions in other packages that it is allowed to query via {@link
     *       android.content.pm.PackageManager#canPackageQuery} when holding either the {@code
     *       android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM} or {@code
     *       android.permission.DISCOVER_APP_FUNCTIONS} permission on API level 37 and above.
     * </ul>
     *
     * <p>See {@link #getAppFunctionStates} and {@link #getAppFunctionActivityStates} on how to
     * retrieve the runtime state of app functions.
     *
     * <p>See {@link #observeAppFunctions} for observing changes to app functions' {@link
     * AppFunctionMetadata} and {@link AppFunctionState}s.
     *
     * @param searchSpec The spec of app functions to search for.
     * @param executor The executor to run the callback.
     * @param callback The callback to receive the search results.
     */
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    @UserHandleAware
    public void searchAppFunctions(
            @NonNull AppFunctionSearchSpec searchSpec,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<List<AppFunctionMetadata>, Exception> callback) {
        Objects.requireNonNull(searchSpec);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        AppFunctionAidlSearchSpec aidlSearchSpec =
                new AppFunctionAidlSearchSpec(
                        mContext.getPackageName(), searchSpec, mContext.getUserId());

        AppSearchManager appSearchManager = mContext.getSystemService(AppSearchManager.class);
        if (appSearchManager == null) {
            executor.execute(
                    () ->
                            callback.onError(
                                    new IllegalStateException("Failed to get AppSearchManager.")));
            return;
        }

        AppFunctionManagerHelper.searchAppFunctions(
                        mContext, appSearchManager, searchSpec, executor)
                .whenCompleteAsync(
                        (result, cause) -> {
                            if (cause != null) {
                                if (cause instanceof Exception exception) {
                                    callback.onError(exception);
                                } else {
                                    callback.onError(new RuntimeException(cause));
                                }
                            } else {
                                callback.onResult(result);
                            }
                        },
                        executor);
    }

    /**
     * Registers an observer to monitor changes to app functions within packages that the caller can
     * query.
     *
     * <p>The caller should retain a reference to the returned {@link AppFunctionObservation}, and
     * call {@link AppFunctionObservation#cancel} when observation is no longer required.
     *
     * <p>The callback is only triggered by changes after its registration. Any changes that occur
     * before the registration are not reported.
     *
     * <p>An example usage flow is:
     *
     * <ol>
     *   <li>Call {@link #observeAppFunctions}, to start monitoring app function changes, using the
     *       {@link AppFunctionObserver}.
     *   <li>Call {@link #searchAppFunctions} and {@link #getAppFunctionStates} to get the initial
     *       list of app functions and their states.
     *   <li>In {@link AppFunctionObserver#onAppFunctionMetadataChanged}, call {@link
     *       #searchAppFunctions} with a {@link AppFunctionSearchSpec} that matches the changed
     *       packages to get the updated metadata.
     *   <li>In {@link AppFunctionObserver#onAppFunctionStatesChanged}, call {@link
     *       #getAppFunctionStates} with the list of {@link AppFunctionName}s that matches the
     *       changed functions to get the updated states.
     *       <p>Note that this is guaranteed to trigger after {@link
     *       AppFunctionObserver#onAppFunctionMetadataChanged} for new functions or functions that
     *       also changed states, so there's no need to call {@link #getAppFunctionStates} in {@link
     *       AppFunctionObserver#onAppFunctionMetadataChanged}.
     * </ol>
     *
     * @param executor the executor to run the {@link AppFunctionObserver} callbacks.
     * @param appFunctionObserver the observer to receive updates to registered app functions.
     * @return An {@link AppFunctionObservation} used to cancel this observation.
     */
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    @UserHandleAware
    @NonNull
    public AppFunctionObservation observeAppFunctions(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull AppFunctionObserver appFunctionObserver) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(appFunctionObserver);

        AppFunctionAidlSearchSpec aidlSearchSpec =
                new AppFunctionAidlSearchSpec(
                        mContext.getPackageName(),
                        new AppFunctionSearchSpec.Builder().build(),
                        mContext.getUserId());

        IObserveAppFunctionChangesCallback internalCallback =
                new IObserveAppFunctionChangesCallback.Stub() {
                    @Override
                    public void onPackagesChanged(List<String> packageNames) {
                        executor.execute(
                                () ->
                                        appFunctionObserver.onAppFunctionMetadataChanged(
                                                new ArraySet<>(packageNames)));
                    }

                    @Override
                    public void onAppFunctionStatesChanged(
                            List<AppFunctionName> changedFunctionNames) {
                        executor.execute(
                                () ->
                                        appFunctionObserver.onAppFunctionStatesChanged(
                                                new ArraySet<>(changedFunctionNames)));
                    }
                };

        final AppFunctionObservation observation =
                () -> {
                    try {
                        mService.unregisterAppFunctionObserver(
                                mContext.getPackageName(), mContext.getUser(), internalCallback);
                    } catch (RemoteException e) {
                        throw e.rethrowFromSystemServer();
                    }
                };

        try {
            mService.observeAppFunctions(aidlSearchSpec, internalCallback);
            return observation;
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves whether an app function is enabled (allows execution).
     *
     * <p>This is equivalent to calling {@link #getAppFunctionStates} and checking the {@link
     * AppFunctionState#isEnabled} property of the result. Consider using {@link
     * #getAppFunctionStates} to get the full state of the app function.
     *
     * <p>If the operation fails, the callback's {@link OutcomeReceiver#onError} is called with
     * errors:
     *
     * <ul>
     *   <li>{@link IllegalArgumentException}, if the function is not found or the caller does not
     *       have access to it.
     * </ul>
     *
     * @param functionIdentifier the identifier of the app function to check (unique within the
     *     target package)
     * @param targetPackage the package name of the app function's owner
     * @param executor the executor to run the request
     * @param callback the callback to receive the function enabled check result
     * @see AppFunctionState#isEnabled
     */
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.DISCOVER_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    public void isAppFunctionEnabled(
            @NonNull String functionIdentifier,
            @NonNull String targetPackage,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Boolean, Exception> callback) {
        isAppFunctionEnabledInternal(functionIdentifier, targetPackage, executor, callback);
    }

    /**
     * Registers a runtime implementation for an app function, that can be executed using {@link
     * #executeAppFunction}.
     *
     * <p>{@link #executeAppFunction} targeting an app function provided by this method will trigger
     * the {@link AppFunction#onExecute} method of the provided implementation, as long as the
     * process registering it is not frozen, and the {@link Context} registering it is not destroyed
     * (at which point the registration will be removed).
     *
     * <p>You must declare the app function in your {@code AndroidManifest.xml} using an
     * application-level {@code <property>} named {@code android.app.appfunctions}. See {@link
     * AppFunctionMetadata} for details on the XML schema ({@code your_app_functions.xml} in the
     * example below).
     *
     * <p><b>Example manifest declaration:</b>
     *
     * <pre>{@code
     * <application ...>
     *   <property
     *       android:name="android.app.appfunctions"
     *       android:value="your_app_functions.xml" />
     *   ...
     * </application>
     * }</pre>
     *
     * <p>Function implementations can only be registered from {@link android.app.Activity} or
     * {@link android.app.Service} contexts. If registering from an {@link android.app.Activity},
     * strongly consider {@link AppFunctionMetadata#SCOPE_ACTIVITY} for your function definition.
     *
     * <p>The {@code functionIdentifier} must correspond to an app function declared in your app's
     * application-level XML assets. If the identifier is not found, this method will throw an
     * {@link IllegalArgumentException}. Attempting to register a duplicate function based on the
     * rules of {@link AppFunctionMetadata#getScope} will throw an {@link IllegalStateException}.
     *
     * <p>To register multiple functions at once, consider using {@link #registerAppFunctions} as a
     * more efficient alternative.
     *
     * <p>The system holds a strong reference to the provided {@link AppFunction} implementation as
     * long as it is registered. To prevent memory leaks and ensure the system is aware that the
     * function is no longer available, you must explicitly call {@link
     * AppFunctionRegistration#unregister} when the function is no longer relevant (e.g., in {@link
     * android.app.Activity#onStop} or before {@link android.app.Service#stopForeground}).
     *
     * @param functionIdentifier The unique identifier for the function, which must match an entry
     *     in the app's XML resource declarations.
     * @param executor The {@link Executor} on which the function will be invoked.
     * @param appFunction The {@link AppFunction} implementation to be executed when the function is
     *     triggered.
     * @return A {@link AppFunctionRegistration} object that can be used to unregister the function.
     * @throws IllegalStateException if a duplicate function is already registered (see {@link
     *     AppFunctionMetadata#getScope}), or if not called from {@link android.app.Activity} or
     *     {@link android.app.Service} contexts.
     * @throws IllegalArgumentException if the provided {@code functionIdentifier} is not declared
     *     in the app's application-level XML resources or if an activity-scoped function is
     *     registered from a non-Activity context.
     */
    @NonNull
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    public AppFunctionRegistration registerAppFunction(
            @NonNull String functionIdentifier,
            @NonNull Executor executor,
            @NonNull AppFunction appFunction) {
        return ensureRegistry()
                .register(
                        List.of(
                                new RegisterAppFunctionRequest(
                                        functionIdentifier, executor, appFunction)));
    }

    /**
     * Registers several {@link AppFunction} implementations at once, sharing a single lifecycle.
     *
     * <p>This is a more efficient alternative to calling {@link #registerAppFunction} multiple
     * times.
     *
     * <h3>Behavior and Lifecycle</h3>
     *
     * <p>Each function registered through this method follows the same execution and lifecycle
     * rules as those registered with {@link #registerAppFunction}.
     *
     * <h3>Batch Operation and Atomicity</h3>
     *
     * <p>The registration is atomic: either all functions in the provided list are registered
     * successfully, or none are. If any function in the list fails validation (e.g., its is already
     * registered or not declared in the manifest), this method will throw an exception, and no
     * functions from the batch will be registered. Each function in the request follows the scoping
     * rules declared in the app's XML resources.
     *
     * <p>A single {@link AppFunctionRegistration} object is returned, which can be used to
     * unregister the entire batch of functions with one call.
     *
     * @param requests A list of {@link RegisterAppFunctionRequest} objects, each specifying a
     *     function to be registered.
     * @return A single {@link AppFunctionRegistration} object that can be used to unregister all
     *     the functions in the batch with one call.
     * @throws IllegalStateException if any function in the {@code requests} list is already
     *     registered by this app.
     * @throws IllegalArgumentException if any {@link
     *     RegisterAppFunctionRequest#getFunctionIdentifier} is not declared in the app's
     *     application-level XML assets or the {@code requests} list is empty.
     */
    @NonNull
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    public AppFunctionRegistration registerAppFunctions(
            @NonNull List<RegisterAppFunctionRequest> requests) {
        if (requests.isEmpty()) {
            throw new IllegalArgumentException("No functions provided.");
        }
        return ensureRegistry().register(requests);
    }

    /**
     * Retrieves whether an app function owned by the calling package is enabled (allows execution).
     *
     * <p>Same as {@link #isAppFunctionEnabled(String, String, Executor, OutcomeReceiver)} but only
     * for checking functions owned by the calling package.
     *
     * <p>This is equivalent to calling {@link #getAppFunctionStates} and checking the {@link
     * AppFunctionState#isEnabled} property of the result. Consider using {@link
     * #getAppFunctionStates} to get the full state of the app function.
     *
     * @param functionIdentifier the identifier of the app function to check (unique within the
     *     target package)
     * @param executor the executor to run the request
     * @param callback the callback to receive the function enabled check result
     */
    public void isAppFunctionEnabled(
            @NonNull String functionIdentifier,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Boolean, Exception> callback) {
        isAppFunctionEnabledInternal(
                functionIdentifier, mContext.getPackageName(), executor, callback);
    }

    /**
     * Sets the enabled state of the app function owned by the calling package.
     *
     * <p><b>Important:</b> This method only applies to functions backed by an {@link
     * AppFunctionService}. It cannot be used to modify the state of functions registered at
     * runtime. For runtime-registered app functions, use {@link #registerAppFunction} to register
     * them and {@link AppFunctionRegistration#unregister} to unregister them instead.
     *
     * @param functionIdentifier the identifier of the app function to enable (unique within the
     *     calling package).
     * @param newEnabledState the new state of the app function
     * @param executor the executor to run the callback
     * @param callback the callback to receive the result of the function enablement. Can return
     *     {@link IllegalArgumentException} if the function is not found or the caller does not have
     *     access to it.
     * @throws IllegalArgumentException if the function is runtime-registered.
     */
    @UserHandleAware
    public void setAppFunctionEnabled(
            @NonNull String functionIdentifier,
            @EnabledState int newEnabledState,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Void, Exception> callback) {
        Objects.requireNonNull(functionIdentifier);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);
        CallbackWrapper callbackWrapper = new CallbackWrapper(executor, callback);
        try {
            mService.setAppFunctionEnabled(
                    mContext.getPackageName(),
                    functionIdentifier,
                    mContext.getUser(),
                    newEnabledState,
                    callbackWrapper);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Creates an app function session.
     *
     * @param executor The executor to run the callbacks on.
     * @param callback The callback to receive the session creation results.
     */
    @Hide
    @FlaggedApi(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
    @RequiresPermission(
            anyOf = {
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
                Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM,
            },
            conditional = true)
    @UserHandleAware
    public void createSession(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull AppFunctionSessionLifecycleCallback callback) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mService.createSession(
                    mContext.getPackageName(),
                    mContext.getUserId(),
                    new IAppFunctionSessionLifecycleCallback.Stub() {
                        @Override
                        public void onSessionCreated(IAppFunctionSession session) {
                            executor.execute(
                                    () ->
                                            callback.onSessionCreated(
                                                    new AppFunctionSession(session)));
                        }

                        @Override
                        public void onError(ParcelableException exception) {
                            executor.execute(
                                    () -> {
                                        Throwable cause = exception.getCause();
                                        if (cause instanceof Exception) {
                                            callback.onError((Exception) cause);
                                        } else if (cause != null) {
                                            callback.onError(new RuntimeException(cause));
                                        } else {
                                            callback.onError(exception);
                                        }
                                    });
                        }

                        @Override
                        public void onSessionClosed() {
                            executor.execute(() -> callback.onSessionClosed());
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void isAppFunctionEnabledInternal(
            @NonNull String functionIdentifier,
            @NonNull String targetPackage,
            @NonNull Executor executor,
            @NonNull OutcomeReceiver<Boolean, Exception> callback) {
        Objects.requireNonNull(functionIdentifier);
        Objects.requireNonNull(targetPackage);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mService.isAppFunctionEnabled(
                    mContext.getPackageName(),
                    targetPackage,
                    functionIdentifier,
                    mContext.getUser(),
                    new IIsAppFunctionEnabledCallback.Stub() {
                        @Override
                        public void onSuccess(boolean isEnabled) {
                            executor.execute(() -> callback.onResult(isEnabled));
                        }

                        @Override
                        public void onError(ParcelableException exception) {
                            executor.execute(
                                    () -> {
                                        Throwable cause =
                                                (exception.getCause() == null)
                                                        ? exception
                                                        : exception.getCause();
                                        if (cause instanceof AppFunctionNotFoundException) {
                                            callback.onError(new IllegalArgumentException(cause));
                                        } else {
                                            callback.onError(new RuntimeException(cause));
                                        }
                                    });
                        }
                    });
        } catch (RemoteException re) {
            re.rethrowFromSystemServer();
        }
    }

    /**
     * Unregisters all app functions that were registered through this {@code AppFunctionManager}
     * instance.
     *
     * <p>This method should be called to clean up all registrations when the associated {@link
     * Context} is destroyed.
     *
     * @param callerDescription A description of the caller, used for logging.
     */
    @Hide
    @FlaggedApi(FLAG_ENABLE_DYNAMIC_APP_FUNCTIONS)
    public void unregisterAllAppFunctions(@NonNull String callerDescription) {
        Objects.requireNonNull(callerDescription);
        AppFunctionRegistry registry;
        synchronized (mRegistryLock) {
            registry = mRegistry;
        }
        if (registry != null) {
            registry.unregisterAllAppFunctions(callerDescription);
        }
    }

    private class AppFunctionRegistry {
        private final Object mLock = new Object();

        private final IBinder mActivityToken;

        private final boolean mIsAllowedContext;

        @GuardedBy("mLock")
        private final ArrayMap<String, RegistrationRecord> mRegistrations = new ArrayMap<>();

        private final IAppFunctionExecutor.Stub mExecutor =
                new IAppFunctionExecutor.Stub() {
                    @Override
                    public void execute(
                            ExecuteAppFunctionRequest request,
                            ICancellationCallback cancellationCallback,
                            IExecuteAppFunctionCallback callback)
                            throws RemoteException {
                        RegistrationRecord registration;
                        synchronized (mLock) {
                            registration = mRegistrations.get(request.getFunctionIdentifier());
                        }
                        if (registration == null) {
                            callback.onError(
                                    new AppFunctionException(
                                            ERROR_DISABLED,
                                            "Function with id "
                                                    + request.getFunctionIdentifier()
                                                    + " is not registered"));
                        } else {
                            registration.onExecuteFunction(
                                    request,
                                    buildCancellationSignal(cancellationCallback),
                                    callback);
                        }
                    }
                };

        AppFunctionRegistry(Context context) {
            if (context instanceof Activity) {
                mIsAllowedContext = true;
                mActivityToken = context.getActivityToken();
            } else {
                mIsAllowedContext = (context instanceof Service);
                mActivityToken = null;
            }
        }

        AppFunctionRegistration register(List<RegisterAppFunctionRequest> requests) {
            if (!mIsAllowedContext) {
                throw new IllegalStateException(
                        "AppFunction registration is restricted to AppFunctionManager instances "
                                + "obtained from either an Activity or a Service context.");
            }

            // This lock is held during the IPC call to the system server. This is a deliberate
            // choice to synchronize registration requests from multiple threads within this
            // process. The server-side implementation is also synchronized, preventing deadlocks
            // and ensuring that registrations are handled atomically across the entire system.
            synchronized (mLock) {
                ArrayMap<String, RegistrationRecord> batchRegistration =
                        new ArrayMap<>(requests.size());
                ArrayList<String> functionIds = new ArrayList<>(requests.size());
                for (RegisterAppFunctionRequest request : requests) {
                    if (mRegistrations.containsKey(request.getFunctionIdentifier())) {
                        throw new IllegalStateException(
                                "Function id "
                                        + request.getFunctionIdentifier()
                                        + " is already registered");
                    }
                    if (batchRegistration.containsKey(request.getFunctionIdentifier())) {
                        throw new IllegalArgumentException(
                                "Function ids must be unique in the registration requests list.");
                    }
                    batchRegistration.put(
                            request.getFunctionIdentifier(), new RegistrationRecord(request));
                    functionIds.add(request.getFunctionIdentifier());
                }

                try {
                    mService.registerAppFunctions(
                            mContext.getPackageName(), functionIds, mExecutor, mActivityToken);
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
                mRegistrations.putAll(batchRegistration);
                return () -> unregister(batchRegistration);
            }
        }

        void unregister(@NonNull ArrayMap<String, RegistrationRecord> batchRegistrations) {
            synchronized (mLock) {
                List<String> functionIdsToUnregister = new ArrayList<>(batchRegistrations.size());
                for (Map.Entry<String, RegistrationRecord> entry : batchRegistrations.entrySet()) {
                    String functionId = entry.getKey();
                    if (mRegistrations.get(functionId) != entry.getValue()) {
                        continue;
                    }
                    functionIdsToUnregister.add(functionId);
                }
                try {
                    mService.unregisterAppFunctions(
                            mContext.getPackageName(), functionIdsToUnregister, mExecutor);
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
                mRegistrations.removeAll(functionIdsToUnregister);
            }
        }

        void unregisterAllAppFunctions(@NonNull String callerDescription) {
            synchronized (mLock) {
                if (mRegistrations.isEmpty()) {
                    return;
                }
                Slog.e(
                        TAG,
                        "Leaked AppFunction registrations detected from "
                                + callerDescription
                                + ". Functions: ["
                                + String.join(", ", mRegistrations.keySet())
                                + "]. Ensure AppFunctionRegistration.unregister() is called to"
                                + " prevent memory leaks.");
                try {
                    mService.unregisterAppFunctions(
                            mContext.getPackageName(),
                            new ArrayList<>(mRegistrations.keySet()),
                            mExecutor);
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
                mRegistrations.clear();
            }
        }

        private static class RegistrationRecord {
            private final AppFunction mAppFunction;
            private final Executor mExecutor;

            RegistrationRecord(RegisterAppFunctionRequest request) {
                mAppFunction = request.getAppFunction();
                mExecutor = request.getExecutor();
            }

            void onExecuteFunction(
                    ExecuteAppFunctionRequest request,
                    CancellationSignal cancelSignal,
                    IExecuteAppFunctionCallback callback) {
                SafeOneTimeExecuteAppFunctionCallback safeCallback =
                        new SafeOneTimeExecuteAppFunctionCallback(callback);
                mExecutor.execute(
                        () -> {
                            try {
                                mAppFunction.onExecuteAppFunction(
                                        request,
                                        cancelSignal,
                                        new OutcomeReceiver<>() {
                                            @Override
                                            public void onResult(
                                                    ExecuteAppFunctionResponse result) {
                                                safeCallback.onResult(result);
                                            }

                                            @Override
                                            public void onError(
                                                    @NonNull AppFunctionException exception) {
                                                safeCallback.onError(exception);
                                            }
                                        });
                            } catch (Exception ex) {
                                safeCallback.onError(
                                        new AppFunctionException(
                                                executionExceptionToErrorCode(ex),
                                                ex.getMessage()));
                            }
                        });
            }
        }
    }

    private static class CallbackWrapper extends ISetAppFunctionEnabledCallback.Stub {

        private final OutcomeReceiver<Void, Exception> mCallback;
        private final Executor mExecutor;

        CallbackWrapper(
                @NonNull Executor callbackExecutor,
                @NonNull OutcomeReceiver<Void, Exception> callback) {
            mCallback = callback;
            mExecutor = callbackExecutor;
        }

        @Override
        public void onSuccess() {
            mExecutor.execute(() -> mCallback.onResult(null));
        }

        @Override
        public void onError(@NonNull ParcelableException exception) {
            mExecutor.execute(
                    () -> {
                        if (IllegalArgumentException.class.isAssignableFrom(
                                exception.getCause().getClass())) {
                            mCallback.onError((IllegalArgumentException) exception.getCause());
                        } else if (SecurityException.class.isAssignableFrom(
                                exception.getCause().getClass())) {
                            mCallback.onError((SecurityException) exception.getCause());
                        } else {
                            mCallback.onError(exception);
                        }
                    });
        }
    }
}
