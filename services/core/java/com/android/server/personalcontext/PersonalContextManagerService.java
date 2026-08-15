/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static java.util.Collections.emptySet;

import android.Manifest;
import android.annotation.EnforcePermission;
import android.annotation.Hide;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityOptions;
import android.app.BroadcastOptions;
import android.app.PendingIntent;
import android.app.assist.ActivityId;
import android.app.personalcontext.understander.RegistrationRequest;
import android.app.personalcontext.understander.RegistrationResponse;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IServiceManager;
import android.os.ParcelUuid;
import android.os.ParcelableException;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.ShellCommand;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.Flags;
import android.service.personalcontext.IPersonalContextManager;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.PersonalContextManagerMetadata;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.Token;
import android.service.personalcontext.UnderstanderSettings;
import android.service.personalcontext.builtin.InlineAutofillData;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.hint.AutofillInlineRequestHint;
import android.service.personalcontext.hint.ContentCaptureConversationEvent;
import android.service.personalcontext.hint.ContentCaptureConversationHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.ConversationData;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.NotificationEvent;
import android.service.personalcontext.hint.NotificationHint;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.hint.PublishedContextHintWrapper;
import android.service.personalcontext.hint.TextClassificationHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.PromptRequest;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.interaction.AttributionDetails;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;
import android.view.autofill.AutofillId;
import android.view.textclassifier.TextClassification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.internal.content.PackageMonitor;
import com.android.internal.util.DumpUtils;
import com.android.server.SystemService;
import com.android.server.contentcapture.ContentCaptureManagerInternal;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.personalcontext.autofill.AugmentedAutofillRenderer;
import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.builtin.CatchAllRenderer;
import com.android.server.personalcontext.component.builtin.HintInvalidationUnderstander;
import com.android.server.personalcontext.component.builtin.HintInvalidationUnderstanderLegacy;
import com.android.server.personalcontext.component.builtin.ScreenWhisperRenderer;
import com.android.server.personalcontext.embedded.EmbeddedContextSurface;
import com.android.server.personalcontext.embedded.EmbeddedInsightRenderer;
import com.android.server.personalcontext.embedded.SurfaceEmbeddedInsightRenderer;
import com.android.server.personalcontext.notifications.ContextActionResolver;
import com.android.server.personalcontext.notifications.NotificationActionFactory;
import com.android.server.personalcontext.notifications.NotificationActionRenderer;
import com.android.server.personalcontext.notifications.NotificationActionRendererWithSurface;
import com.android.server.personalcontext.textclassifier.TextClassificationActionRenderer;
import com.android.server.personalcontext.util.ExecutorUtils;
import com.android.server.textclassifier.personalcontext.PersonalContextBridge;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.crypto.spec.SecretKeySpec;

/**
 * The system service that manages personal context components and workflows.
 *
 * <p>This service is responsible for discovering and managing the lifecycle of various components
 * (Refiners, Understanders, Renderers) on a per-user basis. It handles incoming contextual data
 * (hints) and routes them through a processing workflow to generate and display actionable insights
 * to the user.
 */
@Hide
public class PersonalContextManagerService extends SystemService {
    private static final String TAG = "PersonalContext";
    protected static final String SYSTEM_PACKAGE = "android";

    @VisibleForTesting
    static final String ROLE_SYSTEM_UI_INTELLIGENCE = "android.app.role.SYSTEM_UI_INTELLIGENCE";

    /**
     * Default value for the per-app personal context mode setting, if
     * {@link Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT} is not present and the app's
     * setting value has not been manually changed.
     *
     * <p>0 means disabled, 1 means enabled.
     *
     * @see PersonalContextManager#isPersonalContextModeEnabled(String)
     */
    public static final int PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT_VALUE = 0;

    static final SecretKeySpec HINT_SIGNING_KEY;

    static {
        // Generate a new random signing key on each system start.
        final byte[] key = new byte[64];
        new SecureRandom().nextBytes(key);
        HINT_SIGNING_KEY = new SecretKeySpec(key, PublishedContextHint.HMAC_ALGORITHM);
    }

    private static class SettingObserver extends ContentObserver {
        private final Context mContext;
        private final Runnable mEnabledChangedAction;

        SettingObserver(
                @NonNull Context context,
                @Nullable Executor executor,
                @NonNull Runnable enabledChangedAction,
                int unused) {
            super(executor, unused);
            mContext = context;
            mEnabledChangedAction = enabledChangedAction;
        }

        @Override
        public void onChange(boolean selfChange) {
            mContext.sendBroadcastAsUser(
                    new Intent(PersonalContextManager.ACTION_PERSONAL_CONTEXT_ENABLED_CHANGED)
                            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
                    UserHandle.ALL);
            mEnabledChangedAction.run();
        }

        public void register() {
            mContext.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.PERSONAL_CONTEXT_ENABLED), false,
                    this, UserHandle.USER_ALL);
        }

        public void unregister() {
            mContext.getContentResolver().unregisterContentObserver(this);
        }
    }

    /** Encapsulates all state associated with a specific user. */
    private record UserState(
            @NonNull OperatingModeProvider operatingModeProvider,
            @NonNull ContextComponentManager componentManager,
            @NonNull ContextComponentMonitor monitor,
            @NonNull HintInvalidationUnderstander hintInvalidationUnderstander,
            @NonNull HintInvalidationUnderstanderLegacy hintInvalidationUnderstanderLegacy,
            @NonNull NotificationActionRenderer notificationActionRenderer,
            @NonNull NotificationActionRendererWithSurface notificationSurfaceRenderer,
            @NonNull EmbeddedInsightRenderer embeddedInsightRenderer,
            @Nullable SurfaceEmbeddedInsightRenderer surfaceEmbeddedInsightRenderer,
            @Nullable TextClassificationActionRenderer textClassificationActionRenderer,
            @NonNull CatchAllRenderer catchAllRenderer,
            @Nullable AugmentedAutofillRenderer augmentedAutofillRenderer,
            @Nullable ScreenWhisperRenderer screenWhisperRenderer,
            @NonNull SettingObserver observer,
            @NonNull AccessController accessController) {
        /** Unregisters the monitor and setting observer, cleaning up the user state. */
        void cleanup() {
            monitor.unregister();
            observer.unregister();
        }

        Set<PackageMonitor> monitors() {
            return Flags.useSharedPackageMonitorInEmbeddedRenderer()
                    ? Set.of(monitor, embeddedInsightRenderer.getPackageMonitor())
                    : Set.of(monitor);
        }
    }

    /**
     * Factory interface for creating {@link EmbeddedInsightRenderer} instances.
     */
    public interface EmbeddedInsightRendererFactory {
        /**
         * Create an {@link EmbeddedInsightRenderer} instance.
         *
         * @param userContext the context for the user
         * @param operatingModeProvider operating mode provider for the user
         * @param accessController access controller for checking permissions
         * @param executor the executor to use to execute embedded renderer tasks
         * @return A new {@link EmbeddedInsightRenderer} instance.
         */
        EmbeddedInsightRenderer createEmbeddedInsightRenderer(
                Context userContext,
                OperatingModeProvider operatingModeProvider,
                AccessController accessController,
                Executor executor);
    }

    /** Factory interface for creating {@link SurfaceEmbeddedInsightRenderer} instances. */
    public interface SurfaceEmbeddedInsightRendererFactory {
        /** Create a {@link SurfaceEmbeddedInsightRenderer} instance. */
        SurfaceEmbeddedInsightRenderer createSurfaceEmbeddedInsightRenderer(
                Context userContext, ExecutorService executor);
    }

    /** Factory interface for creating {@link AccessController} instances. */
    public interface AccessControllerFactory {
        /** Create an {@link AccessController} instance. */
        AccessController createAccessController(
                Context context, AccessController.EventListener eventListener, UserHandle user);
    }

    /** Factory interface for creating {@link UnderstanderSettings} instances. */
    public interface UnderstanderSettingsFactory {
        /** Get an {@link UnderstanderSettings} instance for the user. */
        UnderstanderSettings getSettingsForUser(int userId);
    }

    // TODO(b/454430085): Inject these fields.
    private final ScheduledExecutorService mExecutor;
    private final SparseArray<UserState> mUserStates = new SparseArray<>();
    private final ContextLogger mLogger;
    private final RoleManager mRoleManager;
    private final PackageManagerInternal mPackageManager;
    private final ContentCaptureManagerInternal mContentCaptureManagerInternal;
    private final EmbeddedInsightRendererFactory mEmbeddedInsightRendererFactory;
    private final SurfaceEmbeddedInsightRendererFactory mSurfaceEmbeddedInsightRendererFactory;
    private final AccessControllerFactory mAccessControllerFactory;

    private final PackageMonitorProxy mPackageMonitorProxy;
    private final UnderstanderSettingsFactory mUnderstanderSettingsFactory;
    private final PersonalContextManagerInternal mInternalService = new LocalService();
    private @PersonalContextManager.OperatingMode int mCurrentOperatingMode =
            PersonalContextManager.OPERATING_MODE_DEFAULT;

    private final PackageMonitorProxy.PackageMonitorProvider mPackageMonitorProxyProvider = uid -> {
        final int userId = UserHandle.getUserId(uid);
        return mUserStates.contains(userId) ? mUserStates.get(userId).monitors() : Set.of();
    };

    private final SparseArray<OperatingModeProvider> mOperatingModeProviders = new SparseArray<>();

    private final OperationGovernor mOperationGovernor;

    public PersonalContextManagerService(Context context) {
        this(
                context,
                Flags.serviceExecutor() ? ExecutorUtils.createNewExecutor()
                        : Executors.newSingleThreadScheduledExecutor(),
                EmbeddedInsightRenderer::new,
                SurfaceEmbeddedInsightRenderer::new,
                AccessController::new,
                new PackageMonitorProxy(context),
                userId -> new UnderstanderSettings(
                        context.createContextAsUser(UserHandle.of(userId), 0)),
                new OperationGovernorImpl());
    }

    protected PersonalContextManagerService(
            Context context,
            ScheduledExecutorService executor,
            EmbeddedInsightRendererFactory embeddedInsightRendererFactory,
            SurfaceEmbeddedInsightRendererFactory surfaceEmbeddedInsightRendererFactory,
            AccessControllerFactory accessControllerFactory,
            PackageMonitorProxy packageMonitorProxy,
            UnderstanderSettingsFactory understanderSettingsFactory) {
        this(
                context,
                executor,
                embeddedInsightRendererFactory,
                surfaceEmbeddedInsightRendererFactory,
                accessControllerFactory,
                packageMonitorProxy,
                understanderSettingsFactory,
                new OperationGovernorImpl());
    }

    @VisibleForTesting
    protected PersonalContextManagerService(
            Context context,
            ScheduledExecutorService executor,
            EmbeddedInsightRendererFactory embeddedInsightRendererFactory,
            SurfaceEmbeddedInsightRendererFactory surfaceEmbeddedInsightRendererFactory,
            AccessControllerFactory accessControllerFactory,
            PackageMonitorProxy packageMonitorProxy,
            UnderstanderSettingsFactory understanderSettingsFactory,
            OperationGovernor operationGovernor) {
        super(context);

        mOperationGovernor = operationGovernor;
        mExecutor = executor;
        mLogger = new ContextLogger(mExecutor);
        mRoleManager = context.getSystemService(RoleManager.class);
        mPackageManager = getLocalService(PackageManagerInternal.class);
        mContentCaptureManagerInternal = getLocalService(ContentCaptureManagerInternal.class);
        mEmbeddedInsightRendererFactory = embeddedInsightRendererFactory;
        mSurfaceEmbeddedInsightRendererFactory = surfaceEmbeddedInsightRendererFactory;
        mAccessControllerFactory = accessControllerFactory;
        mPackageMonitorProxy = packageMonitorProxy;
        mUnderstanderSettingsFactory = understanderSettingsFactory;
    }

    private UnderstanderSettings getSettingsForUser(int userId) {
        return mUnderstanderSettingsFactory.getSettingsForUser(userId);
    }

    private boolean areOperatingModePropertyFlagsPresentForUser(int userId,
            @OperatingModeProvider.OperatingPropertyFlag int propertyFlags) {
        return getOperatingModeProvider(userId).hasProperties(propertyFlags);
    }

    private void checkPackageAccess(
            UserState userState,
            int userId,
            String packageName,
            @AccessController.Access int accessFlags) {
        if (!userState.accessController.isPackageAllowed(
                packageName,
                getOperatingModeProvider(userId).filterAccessFlags(accessFlags))) {
            throw new SecurityException(
                    "Package " + packageName + " not allowed to perform operation");
        }
    }

    @Override
    public void onStart() {
        publishBinderService(
                Context.PERSONAL_CONTEXT_SERVICE,
                new BinderService(this, mPackageManager),
                /* allowIsolated= */ false,
                IServiceManager.DUMP_FLAG_PRIORITY_NORMAL);
        publishLocalService(PersonalContextManagerInternal.class, mInternalService);
        Slog.i(TAG, "Personal Context Service started");
        mPackageMonitorProxy.addProvider(mPackageMonitorProxyProvider);
        registerRoleHolderListener();
        mOperationGovernor.start();
    }

    private void registerRoleHolderListener() {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        if (mRoleManager != null) {
            mRoleManager.addOnRoleHoldersChangedListenerAsUser(
                    mExecutor,
                    (roleName, user) -> {
                        if (RoleManager.ROLE_ASSISTANT.equals(roleName)) {
                            final int userId = user.getIdentifier();
                            if (getUserStateSynchronized(userId) != null
                                    && isEnabledForUser(userId)) {
                                unregisterComponentsForCurrentUser(
                                        userId, "assistant role changed");
                                registerComponentsForCurrentUser(
                                        userId, "assistant role changed");
                            }
                        }
                    },
                    UserHandle.ALL);
        }
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        if (Flags.serviceExecutor()) {
            mExecutor.execute(() -> onUserStartingImpl(user));
        } else {
            onUserStartingImpl(user);
        }
    }

    private void onUserStartingImpl(@NonNull TargetUser user) {
        final int userId = user.getUserIdentifier();
        synchronized (mUserStates) {
            final UserState oldState = mUserStates.get(userId);
            if (oldState != null) {
                Slog.w(TAG, "Cleaning up old state for starting user: " + userId);
                oldState.cleanup();
            }

            Slog.i(TAG, "Creating new state for user " + userId);
            Context userContext = getContext().createContextAsUser(user.getUserHandle(), 0);
            final OperatingModeProvider operatingModeProvider = getOperatingModeProvider(userId);
            final AccessController accessController =
                    mAccessControllerFactory.createAccessController(
                            getContext(), mLogger, user.getUserHandle());
            final ContextComponentManager componentManager =
                    new ContextComponentManager(userContext, user.getUserHandle(),
                            operatingModeProvider, accessController,
                            getSettingsForUser(userId));
            final ContextComponentMonitor monitor =
                    new ContextComponentMonitor(componentManager, mExecutor);
            final HintInvalidationUnderstander hintInvalidationUnderstander =
                    new HintInvalidationUnderstander((insight, componentId) ->
                            startPublishedInsightWorkflow(userId, componentId, Set.of(insight)));
            final HintInvalidationUnderstanderLegacy hintInvalidationUnderstanderLegacy =
                    new HintInvalidationUnderstanderLegacy((insight, componentId) ->
                            startPublishedInsightWorkflow(userId, componentId, Set.of(insight)));
            final SettingObserver observer = new SettingObserver(userContext, mExecutor,
                    () -> handleIsEnabledSettingChanged(userId), 0);
            final NotificationActionRenderer notificationActionRenderer =
                    new NotificationActionRenderer(
                            getLocalService(NotificationManagerInternal.class),
                            new NotificationActionFactory(
                                    userContext,
                                    userContext.getPackageManager(),
                                    new ContextActionResolver(userContext)));
            final NotificationActionRendererWithSurface notificationSurfaceRenderer =
                    new NotificationActionRendererWithSurface(
                            getLocalService(NotificationManagerInternal.class),
                            new NotificationActionFactory(
                                    userContext,
                                    userContext.getPackageManager(),
                                    new ContextActionResolver(userContext)));
            final EmbeddedInsightRenderer embeddedInsightRenderer =
                    mEmbeddedInsightRendererFactory.createEmbeddedInsightRenderer(
                            userContext,
                            operatingModeProvider,
                            accessController,
                            Executors.newSingleThreadExecutor());
            final SurfaceEmbeddedInsightRenderer surfaceEmbeddedInsightRenderer =
                    Flags.surfaceBasedWorkflows()
                            ? mSurfaceEmbeddedInsightRendererFactory
                                    .createSurfaceEmbeddedInsightRenderer(
                                            userContext, Executors.newSingleThreadExecutor())
                            : null;
            final CatchAllRenderer catchAllRenderer = new CatchAllRenderer(
                    componentManager, mLogger, mExecutor);
            final ServiceInfo screenWhisperServiceInfo = Flags.surfaceBasedWorkflows()
                    ? ScreenWhisperRenderer.findScreenWhisperBridgeService(
                            userContext, user.getUserHandle())
                    : null;
            final ScreenWhisperRenderer screenWhisperRenderer = screenWhisperServiceInfo != null
                    ? new ScreenWhisperRenderer(userContext, accessController, UUID.randomUUID(),
                            screenWhisperServiceInfo, user.getUserHandle(), operatingModeProvider)
                    : null;

            final AugmentedAutofillRenderer augmentedAutofillRenderer;
            if (Flags.enableAugmentedAutofillDestination()) {
                ServiceInfo autofillServiceInfo =
                        AugmentedAutofillRenderer.findAutofillConverterService(
                                userContext, user.getUserHandle());
                if (autofillServiceInfo != null) {
                    augmentedAutofillRenderer =
                            new AugmentedAutofillRenderer(
                                    userContext,
                                    accessController,
                                    UUID.randomUUID(),
                                    autofillServiceInfo,
                                    user.getUserHandle(),
                                    operatingModeProvider);
                } else {
                    augmentedAutofillRenderer = null;
                }
            } else {
                augmentedAutofillRenderer = null;
            }

            TextClassificationActionRenderer textClassificationActionRenderer;
            PersonalContextBridge tcPersonalContextBridge =
                    getLocalService(PersonalContextBridge.class);
            if (tcPersonalContextBridge != null) {
                textClassificationActionRenderer =
                        new TextClassificationActionRenderer(tcPersonalContextBridge);
            } else {
                Slog.w(
                        TAG,
                        "TextClassificationManagerService not found. Skip creating "
                                + "TextClassificationActionRenderer");
                textClassificationActionRenderer = null;
            }

            mUserStates.put(
                    userId,
                    new UserState(
                            operatingModeProvider,
                            componentManager,
                            monitor,
                            hintInvalidationUnderstander,
                            hintInvalidationUnderstanderLegacy,
                            notificationActionRenderer,
                            notificationSurfaceRenderer,
                            embeddedInsightRenderer,
                            surfaceEmbeddedInsightRenderer,
                            textClassificationActionRenderer,
                            catchAllRenderer,
                            augmentedAutofillRenderer,
                            screenWhisperRenderer,
                            observer,
                            accessController));
        }
    }

    @Override
    public void onUserUnlocked(@NonNull TargetUser user) {
        if (Flags.serviceExecutor()) {
            mExecutor.execute(() -> onUserUnlockedImpl(user));
        } else {
            onUserUnlockedImpl(user);
        }
    }

    private void onUserUnlockedImpl(@NonNull TargetUser user) {
        final int userId = user.getUserIdentifier();
        Slog.i(TAG, "Unlocking user " + userId);

        UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            onUserStarting(user);
            userState = getUserStateSynchronized(userId);
            if (userState == null) {
                Slog.e(TAG, "Failed to create UserState for unlocking user " + userId);
                return;
            }
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Registering setting observer for user " + userId);
        }
        userState.observer().register();


        if (!isEnabledForUser(userId)) {
            // Personal context isn't enabled for this user, so don't register any components.
            Slog.d(TAG, "Personal context not enabled for user " + userId);
            return;
        }

        registerComponentsForCurrentUser(userId, "user unlocked");
    }

    @Override
    public void onUserStopping(@NonNull TargetUser user) {
        if (Flags.serviceExecutor()) {
            mExecutor.execute(() -> onUserStoppingImpl(user));
        } else {
            onUserStoppingImpl(user);
        }
    }

    private void onUserStoppingImpl(@NonNull TargetUser user) {
        final int userId = user.getUserIdentifier();
        Slog.i(TAG, "Stopping user " + userId);
        synchronized (mUserStates) {
            final UserState userState = mUserStates.get(userId);
            if (userState != null) {
                userState.cleanup();
            }
            mUserStates.remove(userId);
            mOperatingModeProviders.remove(userId);
        }
    }

    @VisibleForTesting
    void handleIsEnabledSettingChanged(int userId) {
        if (isEnabledForUser(userId)) {
            registerComponentsForCurrentUser(userId, "personal context enabled");
        } else {
            unregisterComponentsForCurrentUser(userId, "personal context disabled");
        }
    }

    private void registerComponentsForCurrentUser(int userId, String reason) {
        if (Flags.serviceExecutor()) {
            mExecutor.execute(() -> registerComponentsForCurrentUserImpl(userId, reason));
        } else {
            registerComponentsForCurrentUserImpl(userId, reason);
        }
    }

    private void registerComponentsForCurrentUserImpl(int userId, String reason) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Registering components for user " + userId + ", reason: " + reason);
        }

        UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "Unknown user id when registering components: " + userId);
            return;
        }

        final ContextComponentManager componentManager = userState.componentManager();

        // Always register critical components.
        if (Flags.surfaceBasedWorkflows()) {
            componentManager.register(userState.hintInvalidationUnderstander());
            componentManager.register(userState.catchAllRenderer());
        } else {
            componentManager.register(userState.hintInvalidationUnderstanderLegacy());
        }

        if (areOperatingModePropertyFlagsPresentForUser(userId,
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_BUILT_IN_COMPONENTS)) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, "Registering internal components for user " + userId);
            }

            componentManager.register(userState.notificationActionRenderer());
            componentManager.register(userState.embeddedInsightRenderer());

            if (Flags.surfaceBasedWorkflows()) {
                componentManager.register(userState.notificationSurfaceRenderer());
            }

            if (userState.textClassificationActionRenderer != null) {
                componentManager.register(userState.textClassificationActionRenderer());
            }
            if (userState.augmentedAutofillRenderer() != null) {
                componentManager.register(userState.augmentedAutofillRenderer());
            }

            if (userState.screenWhisperRenderer() != null) {
                componentManager.register(userState.screenWhisperRenderer());
            }

            userState.embeddedInsightRenderer().onRegistered();
            if (userState.surfaceEmbeddedInsightRenderer() != null) {
                componentManager.register(userState.surfaceEmbeddedInsightRenderer());
                userState.surfaceEmbeddedInsightRenderer().onRegistered();
            }
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Registering external components for user " + userId);
        }
        componentManager.registerComponentsForAllPackages();

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Starting package monitor for user " + userId);
        }
    }

    private void unregisterComponentsForCurrentUser(int userId, String reason) {
        if (Flags.serviceExecutor()) {
            mExecutor.execute(() -> unregisterComponentsForCurrentUserImpl(userId, reason));
        } else {
            unregisterComponentsForCurrentUserImpl(userId, reason);
        }
    }

    private void unregisterComponentsForCurrentUserImpl(int userId, String reason) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Unregistering all components for user " + userId);
        }

        UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "Unknown user id when unregistering components: " + userId);
            return;
        }

        final ContextComponentManager componentManager = userState.componentManager();
        componentManager.unregisterAllComponents(reason);
        userState.embeddedInsightRenderer().onUnregistered();
        if (userState.surfaceEmbeddedInsightRenderer() != null) {
            userState.surfaceEmbeddedInsightRenderer().onUnregistered();
        }
    }

    @Nullable
    private StatusBarNotification getSbnFromNotificationEvent(@NonNull NotificationEvent event) {
        if (event instanceof NotificationEvent.NotificationEnqueuedEvent) {
            return ((NotificationEvent.NotificationEnqueuedEvent) event).getStatusBarNotification();
        } else if (event instanceof NotificationEvent.NotificationRemovedEvent) {
            return ((NotificationEvent.NotificationRemovedEvent) event).getStatusBarNotification();
        }
        return null;
    }

    // TODO(b/497092547): Move someplace better.
    protected static boolean isSystemPackage(String packageName) {
        return TextUtils.equals(SYSTEM_PACKAGE, packageName);
    }

    private void validateHints(int userId, int callingUid, Set<ContextHint> hints) {
        for (ContextHint hint : hints) {
            String targetPackage = hint.getSourcePackageName();
            if (targetPackage != null
                    && !isPersonalContextModeEnabled(targetPackage, callingUid, userId)) {
                throw new IllegalStateException(TextUtils.formatSimple(
                        "Personal Context is disabled for package %s, used by hint %s",
                        targetPackage, hint.getHintId()));
            }
        }
    }

    @VisibleForTesting
    void startHintProcessingWorkflow(
            @UserIdInt int userId,
            int callingUid,
            String originatingPackageName,
            Set<ContextHint> hints,
            Set<RenderToken> renderTokens,
            Set<ContextSurface> surfaces,
            Set<ContextHint> attributionHints) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't start refiner workflow because personal context is not enabled.");
            return;
        }

        if (Flags.surfaceBasedWorkflows()) {
            final int hintCount = (hints != null) ? hints.size() : 0;
            if (!mOperationGovernor.checkHintLimitAndRecord(hintCount)) {
                Slog.w(TAG, "Dropping hints because rate limit was exceeded.");
                return;
            }
        }

        if (!isPersonalContextModeEnabled(originatingPackageName, callingUid, userId)) {
            Slog.w(TAG, "Personal Context is disabled for publishing package "
                    + originatingPackageName);
            return;
        }

        validateHints(userId, callingUid, hints);
        validateHints(userId, callingUid, attributionHints);

        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.w(TAG, "Cannot start refiner workflow, no component manager for user " + userId);
            return;
        }

        checkPackageAccess(
                userState,
                userId,
                originatingPackageName,
                AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION);

        final Set<ContextHint> publishedAttributionHints = new HashSet<>();
        if (attributionHints != null) {
            for (ContextHint hint : attributionHints) {
                publishedAttributionHints.add(hint.attachPublisherInfo(
                        originatingPackageName, emptySet(), emptySet()));
            }
        }

        final Set<ContextHint> publishedHints = new HashSet<>();
        for (ContextHint hint : hints) {
            publishedHints.add(hint.attachPublisherInfo(
                    originatingPackageName, publishedAttributionHints, renderTokens));
        }

        final Set<ContextSurface> allSurfaces = new HashSet<>(surfaces);
        for (RenderToken renderToken : renderTokens) {
            allSurfaces.add(new ContextSurface.RenderTokenContextSurface(renderToken));
        }

        if (allSurfaces.isEmpty()) {
            allSurfaces.add(userState.catchAllRenderer().getSurface());
            allSurfaces.add(userState.catchAllRenderer().getLegacySurface());
            if (userState.screenWhisperRenderer() != null) {
                // If this is a conversation update event containing an input box autofill ID and
                // activity ID (e.g. from the legacy ContentCapture triggering pipeline), mint
                // a remote autofill surface for the input-anchored remote autofill UI instead
                // of the general screen whisper surface.
                boolean addedRemoteAutofillSurface = false;
                for (ContextHint hint : hints) {
                    if (hint instanceof ContentCaptureConversationHint convHint
                            && convHint.getConversationEvent()
                                    instanceof ContentCaptureConversationEvent
                                            .ConversationUpdateEvent updateEvent) {
                        ConversationData data = updateEvent.getConversationData();
                        if (data.getInputBoxAutofillId() != null && data.getActivityId() != null) {
                            allSurfaces.add(
                                    userState.screenWhisperRenderer()
                                            .mintAutofillSurface(
                                                    data.getInputBoxAutofillId(),
                                                    data.getActivityId()));
                            addedRemoteAutofillSurface = true;
                        }
                    }
                }
                if (!addedRemoteAutofillSurface) {
                    allSurfaces.add(userState.screenWhisperRenderer().mintWhisperSurface());
                }
            }
        }

        HintProcessingWorkflow.start(
                userState.componentManager,
                publishedHints,
                allSurfaces,
                mLogger,
                mExecutor,
                (componentId, renderParams)
                        -> startPublishedInsightWorkflow(userId, componentId, renderParams));
    }

    @VisibleForTesting
    void startInsightWorkflow(
            String originatingPackageName,
            @UserIdInt int userId,
            UUID componentId,
            Set<ContextInsight> insights) {
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.w(TAG, "Cannot start refiner workflow, no component manager for user " + userId);
            return;
        }

        checkPackageAccess(
                userState,
                userId,
                originatingPackageName,
                AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION);

        startPublishedInsightWorkflow(userId, componentId, insights);
    }

    void startPublishedInsightWorkflow(
            @UserIdInt int userId,
            UUID componentId,
            Map<ContextSurface, InsightRenderParams> renderParams) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't start insight workflow because personal context is not enabled.");
            return;
        }

        final ContextComponentManager componentManager = getComponentManagerForUser(userId);
        if (componentManager == null) {
            Slog.w(TAG, "Cannot start renderer workflow, no component manager for user " + userId);
            return;
        }

        for (Map.Entry<ContextSurface, InsightRenderParams> entry : renderParams.entrySet()) {
            final InsightRenderParams params = entry.getValue();
            final ContextInsight publishedInsight = params.getInsight() != null
                    ? params.getInsight().attachPublisherInfo(componentId) : null;

            if (params.getVisualizerBinder() != null) {
                Slog.i(
                        TAG,
                        TextUtils.formatSimple(
                                "Received visualizer session from understander %s for surface %s",
                                componentId, entry.getKey().getComponentId()));
            }

            RendererWorkflow.start(
                    componentManager,
                    // Insight may be null if this is a response that starts a visualizer session.
                    publishedInsight == null ? params : params.withInsight(publishedInsight),
                    entry.getKey(),
                    mLogger,
                    mExecutor);
        }
    }

    void startPublishedInsightWorkflow(
            @UserIdInt int userId, UUID componentId, Set<ContextInsight> insights) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't start insight workflow because personal context is not enabled.");
            return;
        }

        final ContextComponentManager componentManager = getComponentManagerForUser(userId);
        if (componentManager == null) {
            Slog.w(TAG, "Cannot start renderer workflow, no component manager for user " + userId);
            return;
        }

        if (Flags.surfaceBasedWorkflows()) {
            final Set<InsightRenderParams> publishedInsights = new HashSet<>();
            for (ContextInsight insight : insights) {
                publishedInsights.add(
                        new InsightRenderParams.Builder(insight.attachPublisherInfo(componentId))
                                .build());
            }
            RendererWorkflow.start(componentManager, publishedInsights, mLogger, mExecutor);
        } else {
            final HashSet<PublishedContextInsight> publishedInsights = new HashSet<>();
            for (ContextInsight insight : insights) {
                publishedInsights.add(new PublishedContextInsight(insight, componentId));
            }
            LegacyRendererWorkflow.start(
                    componentManager, publishedInsights, HINT_SIGNING_KEY, mLogger, mExecutor);
        }
    }

    @VisibleForTesting
    void startLegacyRefinerWorkflow(
            @UserIdInt int userId,
            int callingUid,
            String originatingPackageName,
            Set<ContextHint> hints,
            Set<RenderToken> renderTokens,
            Set<ContextHint> attributionHints) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't start refiner workflow because personal context is not enabled.");
            return;
        }

        if (!isPersonalContextModeEnabled(originatingPackageName, callingUid, userId)) {
            Slog.w(TAG, "Personal Context is disabled for publishing package "
                    + originatingPackageName);
            return;
        }

        validateHints(userId, callingUid, hints);
        validateHints(userId, callingUid, attributionHints);

        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.w(TAG, "Cannot start refiner workflow, no component manager for user " + userId);
            return;
        }

        checkPackageAccess(
                userState,
                userId,
                originatingPackageName,
                AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION);

        try {
            final Set<PublishedContextHint> signedAttributionHints = new HashSet<>();
            if (attributionHints != null) {
                for (ContextHint hint : attributionHints) {
                    signedAttributionHints.add(signHint(
                            hint, originatingPackageName, emptySet(), emptySet()));
                }
            }

            final Set<PublishedContextHint> signedHints = new HashSet<>();
            for (ContextHint hint : hints) {
                signedHints.add(signHint(
                        hint, originatingPackageName, renderTokens, signedAttributionHints));
            }

            LegacyRefinerWorkflow.start(
                    userState.componentManager(),
                    signedHints,
                    renderTokens,
                    HINT_SIGNING_KEY,
                    mLogger,
                    mExecutor,
                    (componentId, insights)
                            -> startPublishedInsightWorkflow(userId, componentId, insights));
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }

    /** Returns the component manager for the given user, for testing purposes. */
    @VisibleForTesting
    @Nullable
    ContextComponentManager getComponentManagerForUser(@UserIdInt int userId) {
        final UserState userState = getUserStateSynchronized(userId);
        return userState != null ? userState.componentManager() : null;
    }

    /** Returns the embedded renderer for the given user, for testing purposes. */
    @VisibleForTesting
    @Nullable
    EmbeddedInsightRenderer getEmbeddedRendererForUser(@UserIdInt int userId) {
        final UserState userState = getUserStateSynchronized(userId);
        return userState != null ? userState.embeddedInsightRenderer() : null;
    }

    private void registerInsightSurfaceClient(
            String originatingPackageName,
            int userId,
            InsightSurfaceClientInfo clientInfo) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't register insight surface client because personal context is not "
                    + "enabled.");
            return;
        }

        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "No user state when registering insight surface client");
            return;
        }

        checkPackageAccess(
                userState,
                userId,
                originatingPackageName,
                AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION
                        | AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION);

        userState.embeddedInsightRenderer().registerInsightSurfaceClient(clientInfo);
        if (userState.surfaceEmbeddedInsightRenderer() != null) {
            userState.surfaceEmbeddedInsightRenderer().registerInsightSurfaceClient(clientInfo);
        }
    }

    private void unregisterInsightSurfaceClient(int userId, UUID id) {
        final UserState userState = getUserStateSynchronized(userId);
        if (userState != null) {
            userState.embeddedInsightRenderer().unregisterInsightSurfaceClient(id);
            if (userState.surfaceEmbeddedInsightRenderer() != null) {
                userState.surfaceEmbeddedInsightRenderer().unregisterInsightSurfaceClient(id);
            }
        }
    }

    @VisibleForTesting
    void publishInsightSurfaceHints(
            int userId,
            int callingUid,
            String originatingPackageName,
            Set<ContextHint> hints,
            InsightSurfaceClientInfo clientInfo) {
        if (!isEnabledForUser(userId)) {
            Slog.w(TAG,
                    "Can't publish insight surface hints because personal context is not enabled.");
            return;
        }

        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "No user state when publishing insight surface hints");
            return;
        }

        final RenderToken renderToken =
                userState.embeddedInsightRenderer.getRenderTokenForClient(clientInfo);
        if (renderToken == null) {
            Slog.e(TAG, "No render token for client " + clientInfo.getId());
            return;
        }

        if (userState.surfaceEmbeddedInsightRenderer() != null
                && userState
                        .surfaceEmbeddedInsightRenderer()
                        .routeHintsToVisualizerSession(clientInfo.getId(), hints)) {
            // If an active surface-based visualizer session already exists for this embedded
            // client, bypass the hint processing workflow and forward hints directly to visualizer
            // view host.
            Slog.i(
                    TAG,
                    "Forwarded hints directly to visualizer view host for client "
                            + clientInfo.getId());
            return;
        }

        // TODO(b/517960687): Handle the catch-all renderer case.

        // Permissions/allowlists to publish hints are checked when starting the workflow.
        if (Flags.surfaceBasedWorkflows()) {
            startHintProcessingWorkflow(
                    userId,
                    callingUid,
                    originatingPackageName,
                    hints,
                    Set.of(renderToken),
                    Set.of(
                            new EmbeddedContextSurface(
                                    userState.surfaceEmbeddedInsightRenderer().getComponentId(),
                                    clientInfo.getId(),
                                    hints),
                            new ContextSurface.RenderTokenContextSurface(renderToken)),
                    emptySet());
        } else {
            startLegacyRefinerWorkflow(
                    userId,
                    callingUid,
                    originatingPackageName,
                    hints,
                    Set.of(renderToken),
                    emptySet());
        }
    }

    private boolean isPersonalContextModeEnabled(
            String packageName, int callingUid, @UserIdInt int userId) {
        try {
            // Manifest.permission.QUERY_ALL_PACKAGES permission is enforced inside package manager.
            int personalContextMode = mPackageManager.getPersonalContextMode(
                    packageName, callingUid, userId);
            if (personalContextMode == PackageManager.PERSONAL_CONTEXT_MODE_UNSET) {
                // Mode is unset for this app, check the default values in secure settings and the
                // resource config.
                final boolean settingDefault =
                        Settings.Secure.getIntForUser(
                                        getContext().getContentResolver(),
                                        Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                                        PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT_VALUE,
                                        userId)
                                == 1;
                final boolean resourceDefault =
                        Flags.perAppSettingResourceDefault()
                                ? getContext()
                                        .getResources()
                                        .getBoolean(
                                                com.android.internal.R.bool
                                                        .config_personalContextPerAppSettingDefault)
                                : false;
                return settingDefault || resourceDefault;
            } else {
                return personalContextMode == PackageManager.PERSONAL_CONTEXT_MODE_USER_ON;
            }
        } catch (ParcelableException e) {
            if (e.getCause() instanceof PackageManager.NameNotFoundException) {
                Slog.w(
                        TAG,
                        "Package not found when checking personal context mode for " + packageName);
            } else {
                Slog.w(
                        TAG,
                        TextUtils.formatSimple(
                                "Exception %s when checking personal context mode for %s",
                                e.getCause(), packageName));
            }
            return false;
        }
    }

    private int getPersonalContextModeEnabledDefault(@UserIdInt int userId) {
        return Settings.Secure.getIntForUser(
                getContext().getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                -1,
                userId);
    }

    private void setPersonalContextModeEnabledDefault(int value, @UserIdInt int userId) {
        if (value == -1) {
            Settings.Secure.putStringForUser(
                    getContext().getContentResolver(),
                    Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                    null,
                    userId);
        } else {
            Settings.Secure.putIntForUser(
                    getContext().getContentResolver(),
                    Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                    value,
                    userId);
        }
    }

    @SuppressLint("MissingPermission")
    private void sendPersonalContextModeChangedBroadcasts(
            String packageName, @UserIdInt int userId) {
        Intent broadcastIntent =
                new Intent(Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED)
                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                        .setPackage(packageName);
        broadcastIntent.putExtra(Intent.EXTRA_PACKAGE_NAME, packageName);

        // Send broadcast to the application the setting changed for.
        UserHandle userHandle = UserHandle.getUserHandleForUid(userId);
        final BroadcastOptions options = BroadcastOptions.makeBasic();
        // This allows the broadcasting system to discard any older broadcasts waiting to be
        // delivered. This is okay as the intent doesn't contain any info the application for which
        // the setting changed cares about. They only need to know that the setting changed.
        options.setDeliveryGroupPolicy(BroadcastOptions.DELIVERY_GROUP_POLICY_MOST_RECENT);
        getContext().sendBroadcastAsUser(broadcastIntent, userHandle, null, options.toBundle());

        // TODO(b/482458833): send change notification directly to content capture framework

        // Send broadcast to the user's content capture service, if any.
        String contentCaptureServicePackageName = null;
        if (mContentCaptureManagerInternal != null) {
            contentCaptureServicePackageName =
                    mContentCaptureManagerInternal.getContentCaptureServicePackageNameForUser(
                            userId);
            if (contentCaptureServicePackageName != null) {
                Intent contentCaptureServiceBroadcastIntent =
                        new Intent(broadcastIntent).setPackage(contentCaptureServicePackageName);
                getContext()
                        .sendBroadcastAsUser(
                                contentCaptureServiceBroadcastIntent, userHandle, null, null);
            }
        }

        // Send broadcast to the system UI intelligence app, if any.
        if (mRoleManager != null) {
            List<String> roleHolderPackageNames =
                    mRoleManager.getRoleHoldersAsUser(ROLE_SYSTEM_UI_INTELLIGENCE, userHandle);
            for (String rolePackageName : roleHolderPackageNames) {
                if (TextUtils.equals(rolePackageName, contentCaptureServicePackageName)) {
                    // The content capture service may also be a system UI intelligence app.
                    continue;
                }
                Intent roleBroadcastIntent =
                        new Intent(broadcastIntent).setPackage(rolePackageName);
                getContext().sendBroadcastAsUser(roleBroadcastIntent, userHandle, null, null);
            }
        }
    }

    private void enforceAccess(
            int pid,
            int uid,
            int userId,
            String originatingPackageName,
            @AccessController.Access int accessFlags) {
        final UserState userState = getUserStateSynchronized(userId);

        if (userState == null) {
            Slog.e(
                    TAG,
                    TextUtils.formatSimple(
                            "No user state when enforcing permissions %s", accessFlags));
            throw new RuntimeException("Service not available");
        }

        enforceAccess(pid, uid, userId, userState, originatingPackageName, accessFlags);
    }

    private void enforceAccess(
            int pid,
            int uid,
            int userId,
            UserState userState,
            String originatingPackageName,
            @AccessController.Access int accessFlags) {
        final OperatingModeProvider operatingModeProvider = getOperatingModeProvider(userId);
        final @AccessController.Access int filteredFlags =
                operatingModeProvider.filterAccessFlags(accessFlags);

        userState.accessController.enforcePermissions(uid, pid, filteredFlags);
        checkPackageAccess(userState, userId, originatingPackageName, filteredFlags);
    }

    private void reportEvent(
            int userId,
            String originatingPackageName,
            InsightEvent event) {
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "No user state when reporting insight event");
            return;
        }

        final UUID componentId = event.getInsight().getPublisherComponentId();

        if (Flags.surfaceBasedWorkflows()) {
            final Understander understander =
                    userState.componentManager.getUnderstanderById(componentId);
            if (understander == null) {
                Slog.e(
                        TAG,
                        "No component found with ID " + componentId
                                + " when reporting insight event");
                return;
            }
            understander.handleEvent(originatingPackageName, event);
        } else {
            final Refiner refiner =
                    userState.componentManager.getRefinerById(componentId);
            if (refiner == null) {
                Slog.e(
                        TAG,
                        "No component found with ID " + componentId
                                + " when reporting insight event");
                return;
            }
            refiner.handleEvent(originatingPackageName, event);
        }
    }

    private void updateEmbeddedClientInfo(
            int userId,
            InsightSurfaceClientInfo oldClientInfo,
            InsightSurfaceClientInfo newClientInfo) {
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "No user state when updating embedded client info");
            return;
        }

        userState.embeddedInsightRenderer().updateClientInfo(oldClientInfo, newClientInfo);
        if (userState.surfaceEmbeddedInsightRenderer() != null) {
            userState.surfaceEmbeddedInsightRenderer()
                    .updateClientInfo(oldClientInfo, newClientInfo);
        }
    }

    private OperatingModeProvider getOperatingModeProvider(int userId) {
        if (!mOperatingModeProviders.contains(userId)) {
            final OperatingModeProvider provider = new OperatingModeProvider();
            provider.setMode(mCurrentOperatingMode);
            mOperatingModeProviders.put(userId, provider);
        }

        return mOperatingModeProviders.get(userId);
    }

    private void updateOperatingMode(@PersonalContextManager.OperatingMode int operatingMode) {
        mCurrentOperatingMode = operatingMode;
        for (int i = mOperatingModeProviders.size() - 1; i >= 0; --i) {
            setOperatingMode(mOperatingModeProviders.keyAt(i), mCurrentOperatingMode);
        }
    }

    @VisibleForTesting
    protected void setOperatingMode(int userId,
            @PersonalContextManager.OperatingMode int operatingMode) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "service::setOperatingMode. userId:" + userId + " operatingMode:"
                    + operatingMode);
        }
        getOperatingModeProvider(userId).setMode(operatingMode);

        unregisterComponentsForCurrentUser(userId, "operating mode changed to:" + operatingMode);
        registerComponentsForCurrentUser(userId, "operating mode changed:" + operatingMode);
    }

    // TODO(b/492179930): Remove this synchronized block and replace it with a better thread-safe
    // way to access mUserStates.
    private UserState getUserStateSynchronized(int userId) {
        // TODO(b/520066113): Check that we're running this on the executor.

        if (Flags.serviceExecutor()) {
            if (!ExecutorUtils.isOnExecutorThread()) {
                Log.w(TAG, "getUserStateSynchronized called outside of executor");
            }
        }

        synchronized (mUserStates) {
            return mUserStates.get(userId);
        }
    }

    private PublishedContextHint signHint(
            ContextHint hint,
            String originatingPackageName,
            Set<RenderToken> renderTokens,
            Set<PublishedContextHint> attributionHints)
            throws GeneralSecurityException {
        return new PublishedContextHint.Builder(hint, HINT_SIGNING_KEY)
                .setOriginatingPackage(originatingPackageName)
                .addRenderTokens(renderTokens)
                .addAttributionHints(attributionHints)
                .build();
    }

    private boolean isEnabledForUser(int userId) {
        return Settings.Secure.getIntForUser(
                getContext().getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                0, userId) == 1;
    }

    List<ComponentName> getEnabledUnderstanders(int userId) {
        if (!Flags.allowUnderstanderRegistration()) {
            return Collections.emptyList();
        }
        final UnderstanderSettings settings = getSettingsForUser(userId);
        return settings.getEnabledUnderstanderComponentNames();
    }

    private void setUnderstanderEnabled(
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            boolean enabled,
            int userId,
            String callingPackage) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        mExecutor.execute(() -> {
            UnderstanderSettings settings = getSettingsForUser(userId);
            if (settings.setUnderstanderEnabled(componentName, type, enabled)) {
                reloadComponentsFromPackage(componentName.getPackageName(), userId);
            }
        });
    }

    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
    private void requestUnderstanderEnabled(
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            int userId) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        mExecutor.execute(
                () -> {
                    UnderstanderSettings settings = getSettingsForUser(userId);
                    if (settings.isUnderstanderPreviouslyEnabled(componentName)) {
                        if (settings.setUnderstanderEnabled(componentName, type, true)) {
                            reloadComponentsFromPackage(componentName.getPackageName(), userId);
                        }
                    } else {
                        final String action = PersonalContextManager
                                .ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO;
                        final Intent consentIntroIntent = new Intent(action);
                        consentIntroIntent.setPackage(componentName.getPackageName());

                        final List<ResolveInfo> resolveInfos = getContext().getPackageManager()
                                .queryIntentActivitiesAsUser(
                                        consentIntroIntent,
                                        PackageManager.ResolveInfoFlags.of(
                                                PackageManager.MATCH_DEFAULT_ONLY),
                                        userId);

                        if (!resolveInfos.isEmpty()) {
                            final ResultReceiver resultReceiver = new ResultReceiver(null) {
                                @Override
                                protected void onReceiveResult(int resultCode, Bundle resultData) {
                                    if (resultCode == RegistrationResponse.RESPONSE_PROCEED) {
                                        mExecutor.execute(() -> launchEnableUnderstanderActivity(
                                                componentName, type, userId));
                                    }
                                }
                            };
                            final RegistrationRequest request = new RegistrationRequest(
                                    componentName, type, resultReceiver);
                            final String extra = PersonalContextManager
                                    .EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST;
                            consentIntroIntent.putExtra(extra, request);
                            consentIntroIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            getContext().startActivityAsUser(
                                    consentIntroIntent, UserHandle.of(userId));
                        } else {
                            launchEnableUnderstanderActivity(componentName, type, userId);
                        }
                    }
                });
    }

    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
    private void launchEnableUnderstanderActivity(
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            int userId) {
        final String systemUiPackage = getContext().getString(
                com.android.internal.R.string.config_systemUi);
        final Intent intent =
                PersonalContextManager.createRequestEnableUnderstanderIntent(
                        componentName,
                        type);
        intent.setPackage(systemUiPackage);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivityAsUser(intent, UserHandle.of(userId));
    }

    private void reloadComponentsFromPackage(String packageName, int userId) {
        // Reload components for this package to apply new filter
        final UserState userState = getUserStateSynchronized(userId);
        if (userState != null) {
            userState.componentManager().unregisterComponentsForPackage(packageName);
            userState.componentManager().registerComponentsForPackage(packageName);
        }
    }

    void clearEnabledUnderstandersAndReload(int userId) {
        mExecutor.execute(() -> {
            UnderstanderSettings settings = getSettingsForUser(userId);
            if (settings.clearEnabledUnderstanders()) {
                unregisterComponentsForCurrentUser(userId, "clear-enabled-understanders");
                registerComponentsForCurrentUser(userId, "clear-enabled-understanders");
            }
        });
    }

    void clearPreviouslyEnabledUnderstanders(int userId) {
        mExecutor.execute(() -> {
            UnderstanderSettings settings = getSettingsForUser(userId);
            settings.clearPreviouslyEnabledUnderstanders();
        });
    }

    @VisibleForTesting
    static final class BinderService extends IPersonalContextManager.Stub {
        private final WeakReference<PersonalContextManagerService> mService;
        private final PackageManagerInternal mPackageManagerInternal;
        private final PackageManager mPackageManager;

        @VisibleForTesting
        BinderService(
                PersonalContextManagerService service, PackageManagerInternal packageManager) {
            super(PermissionEnforcer.fromContext(service.getContext()));
            mService = new WeakReference<>(service);
            mPackageManagerInternal = packageManager;
            mPackageManager = service.getContext().getPackageManager();
        }

        private PersonalContextManagerService getService() {
            final PersonalContextManagerService service = mService.get();
            if (service == null) {
                Slog.e(TAG, "Service not available");
                throw new RuntimeException("Service not available");
            }
            return service;
        }

        private void verifyMetadata(PersonalContextManagerMetadata metadata) {
            verifyUser(metadata.getUserId());
            verifyCallerPackageName(metadata.getPackageName(), Binder.getCallingUid());
        }

        private void verifyUser(@UserIdInt int userId) {
            if (Process.SYSTEM_UID == Binder.getCallingUid()) return;
            final int callingUserId = UserHandle.getCallingUserId();
            if (userId != callingUserId) {
                getService()
                        .getContext()
                        .enforceCallingPermission(
                                android.Manifest.permission.INTERACT_ACROSS_USERS,
                                "Cross-user interaction requires INTERACT_ACROSS_USERS. userId="
                                        + userId
                                        + " callingUserId="
                                        + callingUserId);
            }
        }

        private void verifyCallerPackageName(String packageName, int callingUid) {
            // Let the system identify as any package it likes.
            if (Process.SYSTEM_UID == callingUid) return;

            final String[] validPackages = mPackageManager.getPackagesForUid(callingUid);

            // If we don't have any valid packages then we're running under a test.
            if (validPackages == null) return;

            // Verify that the claimed package belongs to the caller's uid.
            for (String validPackageName : validPackages) {
                if (TextUtils.equals(validPackageName, packageName)) {
                    return;
                }
            }

            Log.e(TAG, String.format(
                    "Package name check failed. Package: %s, uid: %s Valid packages (%s): %s",
                    packageName,
                    callingUid,
                    validPackages.length,
                    String.join(", ", validPackages)));

            throw new IllegalStateException(String.format(
                    "Package %s is not valid for uid %s", packageName, callingUid));
        }

        private void executeServiceImplementation(
                PersonalContextManagerMetadata metadata,
                Runnable permissionCheck,
                @AccessController.Access int accessFlags,
                VoidServiceCallImplementation impl) {
            final int callingPid = getCallingPid();
            executeServiceImplementationForResult(
                    metadata, permissionCheck, (callingUid, service) -> {
                        final UserState userState = service.getUserStateSynchronized(
                                metadata.getUserId());
                        if (userState == null) {
                            Slog.w(TAG, "Personal Context not started for user "
                                    + metadata.getUserId());
                            throw new RuntimeException("User state not available");
                        }

                        service.enforceAccess(
                                callingPid,
                                callingUid,
                                metadata.getUserId(),
                                userState,
                                metadata.getPackageName(),
                                accessFlags);

                        impl.execute(callingUid, service);
                        return null;
                    });
        }

        private void executeServiceImplementation(
                PersonalContextManagerMetadata metadata,
                Runnable permissionCheck,
                VoidServiceCallImplementation impl) {
            executeServiceImplementationForResult(
                    metadata, permissionCheck, (callingUid, service) -> {
                        impl.execute(callingUid, service);
                        return null;
                    });
        }

        private <T> T executeServiceImplementationForResult(
                PersonalContextManagerMetadata metadata,
                Runnable permissionCheck,
                ServiceCallImplementation<T> impl) {
            final PersonalContextManagerService service = getService();
            final int callingUid = getCallingUid();

            // Verify that the metadata we got was valid.
            verifyUser(metadata.getUserId());
            verifyCallerPackageName(metadata.getPackageName(), callingUid);

            // Run the permission check if we have one.
            if (permissionCheck != null) {
                final boolean enforcePermissions =
                        service.areOperatingModePropertyFlagsPresentForUser(
                                metadata.getUserId(),
                                OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS);
                if (enforcePermissions) {
                    permissionCheck.run();
                }
            }

            // Execute the implementation on the executor with a clean binder.
            try {
                return service.mExecutor.submit(() -> Binder.withCleanCallingIdentity(
                        () -> impl.execute(callingUid, service))).get();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof RuntimeException uncheckedException) {
                    throw uncheckedException;
                } else {
                    throw new RuntimeException(e.getCause());
                }
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

        private interface ServiceCallImplementation<T> {
            T execute(
                    int callingUid,
                    PersonalContextManagerService service);
        }

        private interface VoidServiceCallImplementation {
            void execute(
                    int callingUid,
                    PersonalContextManagerService service);
        }

        @PermissionManuallyEnforced
        @Override
        public boolean isPersonalContextModeEnabled(
                PersonalContextManagerMetadata metadata,
                String packageName) {
            if (Flags.serviceExecutor()) {
                return Boolean.TRUE.equals(executeServiceImplementationForResult(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.isPersonalContextModeEnabled(
                                packageName, callingUid, metadata.getUserId())));
            } else {
                final int callingUid = Binder.getCallingUid();

                return Boolean.TRUE.equals(Binder.withCleanCallingIdentity(() ->
                        getService().isPersonalContextModeEnabled(
                                packageName, callingUid, metadata.getUserId())));
            }
        }

        private boolean enforcePermissions(int userId) {
            return getService().areOperatingModePropertyFlagsPresentForUser(userId,
                    OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS);
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE)
        @Override
        public void setPersonalContextModeEnabled(
                PersonalContextManagerMetadata metadata,
                String packageName,
                boolean enabled) {
            final int mode = enabled
                    ? PackageManager.PERSONAL_CONTEXT_MODE_USER_ON
                    : PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF;

            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        this::setPersonalContextModeEnabled_enforcePermission,
                        (callingUid, service) -> {
                            if (mPackageManagerInternal.setPersonalContextMode(
                                    packageName, callingUid, metadata.getUserId(), mode)) {
                                service.sendPersonalContextModeChangedBroadcasts(
                                                packageName, metadata.getUserId());
                            }
                        });
            } else {
                if (enforcePermissions(metadata.getUserId())) {
                    setPersonalContextModeEnabled_enforcePermission();
                }

                final int callingUid = Binder.getCallingUid();
                Binder.withCleanCallingIdentity(
                        () -> {
                            if (mPackageManagerInternal.setPersonalContextMode(
                                    packageName, callingUid, metadata.getUserId(), mode)) {
                                getService()
                                        .sendPersonalContextModeChangedBroadcasts(
                                                packageName, metadata.getUserId());
                            }
                        });
            }
        }

        @RequiresNoPermission
        @Override
        public boolean isEnabled(PersonalContextManagerMetadata metadata) {
            if (Flags.serviceExecutor()) {
                return Boolean.TRUE.equals(executeServiceImplementationForResult(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.isEnabledForUser(metadata.getUserId())));
            } else {
                verifyMetadata(metadata);
                return Boolean.TRUE.equals(
                        Binder.withCleanCallingIdentity(
                                () -> getService().isEnabledForUser(metadata.getUserId())));
            }
        }

        // Suppressing warning as enforcement is currently behind a flag
        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
        @Override
        public void setEnabled(
                PersonalContextManagerMetadata metadata,
                boolean enabled) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        this::setEnabled_enforcePermission,
                        (callingUid, service) -> {
                            final Context context = getService().getContext();
                            Settings.Secure.putIntForUser(
                                    context.getContentResolver(),
                                    Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                                    enabled ? 1 : 0,
                                    metadata.getUserId());
                        });
            } else {
                if (enforcePermissions(metadata.getUserId())) {
                    setEnabled_enforcePermission();
                }

                verifyMetadata(metadata);
                Binder.withCleanCallingIdentity(
                        () -> {
                            final Context context = getService().getContext();
                            Settings.Secure.putIntForUser(
                                    context.getContentResolver(),
                                    Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                                    enabled ? 1 : 0,
                                    metadata.getUserId());
                        });
            }
        }

        // Suppressing warning as enforcement is currently behind a flag
        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
        @Override
        public void publishTriggeringHint(
                PersonalContextManagerMetadata metadata,
                List<android.app.personalcontext.hint.ContextHintWrapper> hints,
                List<android.app.personalcontext.RenderToken> renderTokens,
                List<android.app.personalcontext.hint.ContextHintWrapper> attributionHints) {
            final List<android.service.personalcontext.RenderToken> serviceRenderTokens =
                    renderTokens == null
                            ? List.of()
                            : renderTokens.stream()
                                    .filter(Objects::nonNull)
                                    .map(android.service.personalcontext.RenderToken::toService)
                                    .toList();
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_PUBLISH_HINTS_PERMISSION,
                        (callingUid, service) -> {
                            if (Flags.surfaceBasedWorkflows()) {
                                service.startHintProcessingWorkflow(
                                        metadata.getUserId(),
                                        callingUid,
                                        metadata.getPackageName(),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(hints),
                                                new HashSet<>()),
                                        new HashSet<>(serviceRenderTokens),
                                        Collections.emptySet(),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(attributionHints),
                                                new HashSet<>()));
                            } else {
                                service.startLegacyRefinerWorkflow(
                                        metadata.getUserId(),
                                        callingUid,
                                        metadata.getPackageName(),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(hints),
                                                new HashSet<>()),
                                        new HashSet<>(serviceRenderTokens),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(attributionHints),
                                                new HashSet<>()));
                            }
                        });
            } else {
                getService().enforceAccess(
                        getCallingPid(),
                        getCallingUid(),
                        metadata.getUserId(),
                        metadata.getPackageName(),
                        AccessController.ACCESS_PUBLISH_HINTS_PERMISSION);

                verifyMetadata(metadata);

                final int callingUid = Binder.getCallingUid();
                Binder.withCleanCallingIdentity(
                        () -> {
                            if (Flags.surfaceBasedWorkflows()) {
                                getService()
                                        .startHintProcessingWorkflow(
                                                metadata.getUserId(),
                                                callingUid,
                                                metadata.getPackageName(),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(hints),
                                                        new HashSet<>()),
                                                new HashSet<>(serviceRenderTokens),
                                                Collections.emptySet(),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(
                                                                attributionHints),
                                                        new HashSet<>()));
                            } else {
                                getService()
                                        .startLegacyRefinerWorkflow(
                                                metadata.getUserId(),
                                                callingUid,
                                                metadata.getPackageName(),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(hints),
                                                        new HashSet<>()),
                                                new HashSet<>(serviceRenderTokens),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(
                                                                attributionHints),
                                                        new HashSet<>()));
                            }
                        });
            }
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
        @Override
        public void publishRemoteAutofillHint(
                PersonalContextManagerMetadata metadata,
                android.app.personalcontext.hint.ContextHintWrapper hintWrapper,
                AutofillId autofillId,
                IBinder activityToken,
                int taskId) {
            executeServiceImplementation(
                    metadata,
                    /* permissionCheck= */ null,
                    AccessController.ACCESS_PUBLISH_HINTS_PERMISSION,
                    (callingUid, service) -> {
                        final UserState userState = service.getUserStateSynchronized(
                                metadata.getUserId());
                        if (userState == null) {
                            Slog.w(TAG, "Cannot publish remote autofill hint, "
                                    + "no component manager for user " + metadata.getUserId());
                            return;
                        }

                        if (userState.screenWhisperRenderer() == null) {
                            Slog.w(TAG, "Cannot publish remote autofill hint, "
                                    + "ScreenWhisperRenderer is not registered");
                            return;
                        }

                        ActivityId activityId = new ActivityId(taskId, activityToken);
                        ContextSurface autofillSurface = userState.screenWhisperRenderer()
                                .mintAutofillSurface(autofillId, activityId);

                        service.startHintProcessingWorkflow(
                                metadata.getUserId(),
                                callingUid,
                                metadata.getPackageName(),
                                Set.of(HintConversionUtils.toService(hintWrapper.getContextHint())),
                                Collections.emptySet(),
                                Set.of(autofillSurface),
                                Collections.emptySet());
                    });
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS)
        @Override
        public void publishInsight(
                PersonalContextManagerMetadata metadata,
                List<ContextInsightWrapper> insights,
                ParcelUuid componentId) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION,
                        (callingUid, service) -> service.startInsightWorkflow(
                                metadata.getPackageName(),
                                metadata.getUserId(),
                                componentId.getUuid(),
                                ContextInsightWrapper.unwrapInto(
                                        insights, new HashSet<>())));
            } else {
                getService().enforceAccess(
                        getCallingPid(),
                        getCallingUid(),
                        metadata.getUserId(),
                        metadata.getPackageName(),
                        AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION);

                verifyMetadata(metadata);

                Binder.withCleanCallingIdentity(
                        () -> getService().startInsightWorkflow(
                                metadata.getPackageName(),
                                metadata.getUserId(),
                                componentId.getUuid(),
                                ContextInsightWrapper.unwrapInto(
                                        insights, new HashSet<>())));
            }
        }

        @RequiresNoPermission
        @Override
        public android.app.personalcontext.hint.PublishedContextHintWrapper signHint(
                PersonalContextManagerMetadata metadata,
                android.app.personalcontext.hint.ContextHintWrapper hint,
                List<android.app.personalcontext.hint.ContextHintWrapper> attributionHints) {
            verifyMetadata(metadata);

            return Binder.withCleanCallingIdentity(
                    () -> {
                        final Set<PublishedContextHint> signedAttributionHints =
                                new HashSet<>();
                        if (attributionHints != null) {
                            for (android.service.personalcontext.hint.ContextHintWrapper
                                    attributionHint :
                                            HintConversionUtils.toServiceList(attributionHints)) {
                                signedAttributionHints.add(
                                        getService()
                                                .signHint(
                                                        attributionHint.getContextHint(),
                                                        metadata.getPackageName(),
                                                        emptySet(),
                                                        emptySet()));
                            }
                        }

                        return HintConversionUtils.toApp(
                                new PublishedContextHintWrapper(
                                        getService()
                                                .signHint(
                                                        HintConversionUtils.toService(hint)
                                                                .getContextHint(),
                                                        metadata.getPackageName(),
                                                        emptySet(),
                                                        signedAttributionHints)));
                    });
        }

        // Suppressing warning as enforcement is currently behind a flag
        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE)
        @Override
        public void registerInsightSurfaceClient(
                PersonalContextManagerMetadata metadata,
                InsightSurfaceClientInfo clientInfo) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
                        (callingUid, service) -> service.registerInsightSurfaceClient(
                                metadata.getPackageName(),
                                metadata.getUserId(),
                                clientInfo));
            } else {
                getService().enforceAccess(
                        getCallingPid(),
                        getCallingUid(),
                        metadata.getUserId(),
                        metadata.getPackageName(),
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION);

                verifyMetadata(metadata);

                Binder.withCleanCallingIdentity(
                        () -> getService().registerInsightSurfaceClient(
                                metadata.getPackageName(),
                                metadata.getUserId(),
                                clientInfo));
            }
        }

        @PermissionManuallyEnforced
        @Override
        public android.app.personalcontext.Token mintToken() {
            return Token.toApp(new Token());
        }

        @PermissionManuallyEnforced
        @Override
        public void unregisterInsightSurfaceClient(
                PersonalContextManagerMetadata metadata,
                ParcelUuid id) {
            // TODO(b/450547433): Add security checks.

            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
                        (callingUid, service) -> service.unregisterInsightSurfaceClient(
                                metadata.getUserId(), id.getUuid()));
            } else {
                getService().enforceAccess(
                        getCallingPid(),
                        getCallingUid(),
                        metadata.getUserId(),
                        metadata.getPackageName(),
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION);

                verifyMetadata(metadata);

                Binder.withCleanCallingIdentity(
                        () -> getService().unregisterInsightSurfaceClient(
                                metadata.getUserId(), id.getUuid()));
            }
        }

        // Suppressing warning as enforcement is currently behind a flag
        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
        @Override
        public void publishInsightSurfaceHints(
                PersonalContextManagerMetadata metadata,
                List<android.app.personalcontext.hint.ContextHintWrapper> hints,
                InsightSurfaceClientInfo clientInfo) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                                | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION,
                        (callingUid, service) ->
                                service.publishInsightSurfaceHints(
                                        metadata.getUserId(),
                                        callingUid,
                                        metadata.getPackageName(),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(hints),
                                                new HashSet<>()),
                                        clientInfo));
            } else {
                getService()
                        .enforceAccess(
                                getCallingPid(),
                                getCallingUid(),
                                metadata.getUserId(),
                                metadata.getPackageName(),
                                AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                                        | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION);

                verifyMetadata(metadata);

                final int callingUid = Binder.getCallingUid();

                Binder.withCleanCallingIdentity(
                        () ->
                                getService()
                                        .publishInsightSurfaceHints(
                                                metadata.getUserId(),
                                                callingUid,
                                                metadata.getPackageName(),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(hints),
                                                        new HashSet<>()),
                                                clientInfo));
            }
        }

        @PermissionManuallyEnforced
        @Override
        public void reportEvent(
                PersonalContextManagerMetadata metadata,
                InsightEvent event) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.reportEvent(
                                metadata.getUserId(),
                                metadata.getPackageName(),
                                event));
            } else {
                verifyMetadata(metadata);

                // TODO(b/450547433): Add security checks?

                Binder.withCleanCallingIdentity(
                        () -> getService().reportEvent(
                                metadata.getUserId(),
                                metadata.getPackageName(),
                                event));
            }
        }

        @PermissionManuallyEnforced
        @Override
        public void showAttribution(
                PersonalContextManagerMetadata metadata,
                ContextInsightWrapper insight) {
            final AttributionDetails attributionDetails =
                    insight.getContextInsight().getAttributionDetails();

            // TODO(b/475328786): Handle showing the attribution.
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(Manifest.permission.CHANGE_PERSONAL_CONTEXT_OPERATING_MODE)
        @Override
        public void setOperatingMode(
                PersonalContextManagerMetadata metadata,
                int mode) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG,
                        "binder::setOperatingMode. userId:" + metadata.getUserId() + " mode:"
                                + mode);
            }

            setOperatingMode_enforcePermission();

            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.updateOperatingMode(mode));
            } else {
                Binder.withCleanCallingIdentity(
                        () -> getService().updateOperatingMode(mode));
            }
        }


        @PermissionManuallyEnforced
        @Override
        protected void dump(
                @NonNull FileDescriptor fd, @NonNull PrintWriter fout, @Nullable String[] args) {
            final PersonalContextManagerService service = getService();
            if (!DumpUtils.checkDumpPermission(service.getContext(), TAG, fout)) {
                return;
            }

            // Use a synchronizer so that we wait for the dump to complete
            synchronized (service.mUserStates) {
                for (int i = 0; i < service.mUserStates.size(); i++) {
                    final int userId = service.mUserStates.keyAt(i);
                    final boolean enabled = service.isEnabledForUser(userId);
                    fout.println("User " + userId);
                    fout.println("Enabled: " + enabled);
                    fout.println("Mode: " + service.mOperatingModeProviders.get(userId));
                    fout.println("");
                    if (enabled) {
                        UserState userState = service.mUserStates.valueAt(i);
                        userState.componentManager().dump(fout);
                        userState.embeddedInsightRenderer().dump(fout);
                        if (userState.surfaceEmbeddedInsightRenderer() != null) {
                            userState.surfaceEmbeddedInsightRenderer().dump(fout);
                        }
                    }
                }
            }

            // Block until ContextLogger#dump (which runs on the executor) is complete.
            try {
                final CountDownLatch block = new CountDownLatch(1);
                service.mLogger.dump(fout, block::countDown);
                block.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                // Ignore this exception.
            }
        }

        @PermissionManuallyEnforced
        @Override
        public void updateEmbeddedClientInfo(
                PersonalContextManagerMetadata metadata,
                InsightSurfaceClientInfo oldClientInfo,
                InsightSurfaceClientInfo newClientInfo) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.updateEmbeddedClientInfo(
                                metadata.getUserId(), oldClientInfo, newClientInfo));
            } else {
                verifyMetadata(metadata);
                Binder.withCleanCallingIdentity(
                        () -> getService().updateEmbeddedClientInfo(
                                metadata.getUserId(), oldClientInfo, newClientInfo));
            }
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
        @Override
        public void setUnderstanderEnabled(
                PersonalContextManagerMetadata metadata,
                ComponentName componentName,
                @PersonalContextManager.UnderstanderType int understanderType,
                boolean enabled) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "setUnderstanderEnabled is disabled");
            }
            verifyMetadata(metadata);
            if (enforcePermissions(metadata.getUserId())) {
                setUnderstanderEnabled_enforcePermission();
            }
            Binder.withCleanCallingIdentity(() ->
                    getService().setUnderstanderEnabled(
                            componentName, understanderType, enabled, metadata.getUserId(),
                            metadata.getPackageName())
            );
        }
        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
        @Override
        public void requestUnderstanderEnabled(
                PersonalContextManagerMetadata metadata,
                ComponentName componentName,
                @PersonalContextManager.UnderstanderType int understanderType) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException("requestUnderstanderEnabled is disabled");
            }
            verifyMetadata(metadata);
            if (enforcePermissions(metadata.getUserId())) {
                requestUnderstanderEnabled_enforcePermission();
            }
            Binder.withCleanCallingIdentity(
                    () ->
                            getService()
                                    .requestUnderstanderEnabled(
                                            componentName, understanderType, metadata.getUserId()));
        }
        @RequiresNoPermission
        @Override
        public int getPersonalContextModeEnabledDefault(
                PersonalContextManagerMetadata metadata) {
            if (Flags.serviceExecutor()) {
                return executeServiceImplementationForResult(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.getPersonalContextModeEnabledDefault(metadata.getUserId()));
            } else {
                verifyMetadata(metadata);
                return Binder.withCleanCallingIdentity(
                        () -> getService().getPersonalContextModeEnabledDefault(
                                metadata.getUserId()));
            }
        }

        @SuppressWarnings("MissingEnforcePermissionHelper")
        @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
        @Override
        public void setPersonalContextModeEnabledDefault(
                PersonalContextManagerMetadata metadata, int value) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        metadata,
                        this::setPersonalContextModeEnabledDefault_enforcePermission,
                        (callingUid, service) ->
                                service.setPersonalContextModeEnabledDefault(
                                        value, metadata.getUserId()));
            } else {
                if (enforcePermissions(metadata.getUserId())) {
                    setPersonalContextModeEnabledDefault_enforcePermission();
                }
                verifyMetadata(metadata);
                Binder.withCleanCallingIdentity(
                        () -> getService().setPersonalContextModeEnabledDefault(
                                value, metadata.getUserId()));
            }
        }
        @RequiresNoPermission
        @Override
        public List<ComponentName> getEnabledUnderstanders(
                PersonalContextManagerMetadata metadata) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "getEnabledUnderstanders is disabled");
            }
            if (Flags.serviceExecutor()) {
                return executeServiceImplementationForResult(
                        metadata,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.getEnabledUnderstanders(metadata.getUserId()));
            } else {
                verifyMetadata(metadata);
                return Binder.withCleanCallingIdentity(
                        () -> getService().getEnabledUnderstanders(metadata.getUserId()));
            }
        }

        @RequiresNoPermission
        @Override
        public void onShellCommand(@Nullable FileDescriptor in, @Nullable FileDescriptor out,
                @Nullable FileDescriptor err, @NonNull String[] args,
                @Nullable ShellCallback callback, @NonNull ResultReceiver resultReceiver)
                throws RemoteException {
            (new Shell()).exec(this, in, out, err, args, callback, resultReceiver);
        }

        private class Shell extends ShellCommand {
            @SuppressLint("AndroidFrameworkRequiresPermission")
            @Override
            public int onCommand(String cmd) {
                if (cmd == null) {
                    return handleDefaultCommands(cmd);
                }

                final PrintWriter pw = getOutPrintWriter();

                final int callingUid = Binder.getCallingUid();
                if (callingUid != Process.ROOT_UID && callingUid != Process.SHELL_UID) {
                    pw.println("Error: must be root or shell to use this command");
                    return -1;
                }

                switch (cmd) {
                    case "set-test-mode" -> {
                        final String mode = getNextArgRequired();

                        final int operatingMode;
                        if (TextUtils.equals(mode, "enabled")) {
                            operatingMode = PersonalContextManager.OPERATING_MODE_TEST;
                        } else if (TextUtils.equals(mode, "disabled")) {
                            operatingMode = PersonalContextManager.OPERATING_MODE_DEFAULT;
                        } else {
                            pw.println("Error: mode must be enabled or disabled");
                            return -1;
                        }

                        getService().updateOperatingMode(operatingMode);
                        return 0;
                    }
                    case "get-test-mode" -> {
                        final int operatingMode = getService().mCurrentOperatingMode;
                        if (operatingMode == PersonalContextManager.OPERATING_MODE_TEST) {
                            pw.println("enabled");
                        } else if (operatingMode == PersonalContextManager.OPERATING_MODE_DEFAULT) {
                            pw.println("disabled");
                        } else {
                            pw.println("unknown");
                        }
                        return 0;
                    }
                    case "request-enable-understander" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        final String componentStr = getNextArgRequired();
                        final ComponentName componentName =
                                ComponentName.unflattenFromString(componentStr);
                        if (componentName == null) {
                            pw.println("Error: invalid component name: " + componentStr);
                            return -1;
                        }
                        final String typeStr = getNextArgRequired();
                        final int type;
                        if (TextUtils.equals(typeStr, "agent")) {
                            type = PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
                        } else if (TextUtils.equals(typeStr, "oem")) {
                            type = PersonalContextManager.UNDERSTANDER_TYPE_OEM;
                        } else {
                            pw.println("Error: invalid type: " + typeStr
                                    + ". Must be 'agent' or 'oem'.");
                            return -1;
                        }

                        pw.println("Requesting enable understander for "
                                + componentName.flattenToShortString()
                                + " with type " + typeStr + "...");
                        getService().requestUnderstanderEnabled(
                                componentName, type, UserHandle.getCallingUserId());
                        return 0;
                    }
                    case "clear-enabled-understanders" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        pw.println("Clearing all enabled understanders...");
                        getService().clearEnabledUnderstandersAndReload(
                                UserHandle.getCallingUserId());
                        return 0;
                    }
                    case "clear-previously-enabled-understanders" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        pw.println("Clearing all previously enabled understanders...");
                        getService().clearPreviouslyEnabledUnderstanders(
                                UserHandle.getCallingUserId());
                        return 0;
                    }
                    default -> {
                        return handleDefaultCommands(cmd);
                    }
                }
            }

            @Override
            public void onHelp() {
                final PrintWriter pw = getOutPrintWriter();
                pw.println("PersonalContextManager commands:");
                pw.println("  help");
                pw.println("    Print this help text.");
                pw.println("  set-test-mode [enabled/disabled]");
                pw.println("    Enables or disables test mode");
                pw.println("  get-test-mode");
                pw.println("    Gets the current test mode status");
                if (Flags.allowUnderstanderRegistration()) {
                    pw.println("  request-enable-understander <component_name> "
                            + "[agent/oem]");
                    pw.println("    Requests enabling the understander "
                            + "component of the specified type");
                    pw.println("  clear-enabled-understanders");
                    pw.println("    Clears all enabled understanders");
                    pw.println("  clear-previously-enabled-understanders");
                    pw.println("    Clears all previously enabled understanders");
                }
            }
        }

        private static List<RenderToken> toServiceRenderTokenList(
                List<android.app.personalcontext.RenderToken> tokens) {
            if (tokens == null) return null;
            List<RenderToken> list = new ArrayList<>();
            for (android.app.personalcontext.RenderToken t : tokens) {
                list.add(RenderToken.toService(t));
            }
            return list;
        }
    }

    @VisibleForTesting
    class LocalService extends PersonalContextManagerInternal {
        @Override
        public boolean isPersonalContextServiceEnabledForPackage(
                String packageName, @UserIdInt int userId) {
            if (Flags.localServiceExecutor()) {
                try {
                    return mExecutor
                            .submit(
                                    () ->
                                            isPersonalContextModeEnabled(
                                                    packageName, Process.myUid(), userId))
                            .get();
                } catch (InterruptedException | ExecutionException e) {
                    Slog.e(TAG, "Exception while executing isPersonalContextModeEnabled");
                    return false;
                }
            } else {
                return isPersonalContextModeEnabled(packageName, Process.myUid(), userId);
            }
        }

        private void handleNotificationEvent(@NonNull NotificationEvent event) {
            final StatusBarNotification sbn = getSbnFromNotificationEvent(event);
            if (sbn == null) {
                Slog.e(TAG, "Could not get SBN from notification event.");
                return;
            }

            final UserHandle user = sbn.getUser();
            final UserState userState = getUserStateSynchronized(user.getIdentifier());
            if (userState == null) {
                Slog.e(TAG, "No user state for user " + user.getIdentifier());
                return;
            }

            if (!isPersonalContextServiceEnabledForPackage(
                    sbn.getPackageName(), user.getIdentifier())) {
                Slog.i(TAG, "Personal Context disabled for package " + sbn.getPackageName());
                return;
            }

            if (Flags.surfaceBasedWorkflows()) {
                startHintProcessingWorkflow(
                        user.getIdentifier(),
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        Set.of(new NotificationHint.Builder(event).build()),
                        Set.of(),
                        Set.of(
                                userState.notificationSurfaceRenderer.mintSurface(sbn),
                                new ContextSurface.RenderTokenContextSurface(
                                        userState.notificationActionRenderer.mintRenderToken())),
                        Collections.emptySet());
            } else {
                final HashSet<RenderToken> rendererTokens = new HashSet<>();
                for (Renderer renderer : userState.componentManager.getRenderersWithProperties(
                        Renderer.PROPERTY_CAN_RECEIVE_NOTIFICATION_INSIGHTS)) {
                    rendererTokens.add(renderer.mintRenderToken());
                }
                startLegacyRefinerWorkflow(
                        user.getIdentifier(),
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        Set.of(new NotificationHint.Builder(event).build()),
                        rendererTokens,
                        Collections.emptySet());
            }
        }

        @Override
        public void onNotificationEvent(@NonNull NotificationEvent event) {
            if (Flags.localServiceExecutor()) {
                mExecutor.execute(() -> handleNotificationEvent(event));
            } else {
                handleNotificationEvent(event);
            }
        }

        private void handleTextClassifyRequest(
                int userId, String sessionId, @NonNull TextClassification.Request request) {
            final UserState userState = getUserStateSynchronized(userId);
            if (userState == null) {
                Slog.e(TAG, "No user state for user " + userId);
                return;
            }
            if (!isPersonalContextServiceEnabledForPackage(
                    request.getCallingPackageName(), userId)) {
                Slog.i(TAG,
                        "Personal Context disabled for package " + request.getCallingPackageName());
                return;
            }
            if (userState.textClassificationActionRenderer == null) {
                Slog.e(TAG, "No text classification renderer defined");
                return;
            }

            if (Flags.surfaceBasedWorkflows()) {
                startHintProcessingWorkflow(
                        userId,
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        Set.of(new TextClassificationHint.Builder(request, sessionId).build()),
                        Set.of(userState.textClassificationActionRenderer().mintRenderToken()),
                        Collections.emptySet(),
                        Collections.emptySet());
            } else {
                startLegacyRefinerWorkflow(
                        userId,
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        Set.of(new TextClassificationHint.Builder(request, sessionId).build()),
                        Set.of(userState.textClassificationActionRenderer().mintRenderToken()),
                        Collections.emptySet());
            }
        }

        @Override
        public void onTextClassifyRequest(
                int userId, String sessionId, @NonNull TextClassification.Request request) {
            if (Flags.localServiceExecutor()) {
                mExecutor.execute(() -> handleTextClassifyRequest(userId, sessionId, request));
            } else {
                handleTextClassifyRequest(userId, sessionId, request);
            }
        }

        private void handleTriggeringHint(@NonNull Set<ContextHint> hints,
                @Nullable Set<RenderToken> renderTokens, int userId) {
            if (Flags.surfaceBasedWorkflows()) {
                startHintProcessingWorkflow(
                        userId,
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        hints,
                        renderTokens,
                        Collections.emptySet(),
                        Collections.emptySet());
            } else {
                startLegacyRefinerWorkflow(
                        userId,
                        Process.myUid(),
                        SYSTEM_PACKAGE,
                        hints,
                        renderTokens,
                        Collections.emptySet());
            }
        }

        @Override
        public void publishTriggeringHint(
                @NonNull Set<ContextHint> hints,
                @Nullable Set<RenderToken> renderTokens,
                int userId) {
            if (Flags.localServiceExecutor()) {
                mExecutor.execute(
                        () -> handleTriggeringHint(hints, renderTokens, userId));
            } else {
                handleTriggeringHint(hints, renderTokens, userId);
            }
        }

        public void handleAugmentedAutofillHint(
                @NonNull AutofillInlineRequestHint hint,
                @NonNull InlineAutofillData data,
                int userId) {
            if (!Flags.enableAugmentedAutofillDestination()) {
                Slog.e(TAG, "Called publishAutofillHint with flag disabled");
                return;
            }

            final UserState userState = getUserStateSynchronized(userId);
            if (userState == null) {
                Slog.e(TAG, "No user state for user " + userId);
                return;
            }

            AugmentedAutofillRenderer
                    augmentedAutofillRenderer = userState.augmentedAutofillRenderer();
            if (augmentedAutofillRenderer == null) {
                Slog.e(TAG, "No AutofillRenderer registered for user " + userId);
                return;
            }

            startHintProcessingWorkflow(
                    userId,
                    Process.myUid(),
                    SYSTEM_PACKAGE,
                    Set.of(hint),
                    Collections.emptySet(),
                    Set.of(
                            augmentedAutofillRenderer.mintSurface(data),
                            userState.catchAllRenderer().getLegacySurface()),
                    Collections.emptySet());
        }

        @Override
        public void publishAugmentedAutofillHint(
                @NonNull AutofillInlineRequestHint hint,
                @NonNull InlineAutofillData data,
                int userId) {
            if (Flags.serviceExecutor()) {
                mExecutor.execute(() -> handleAugmentedAutofillHint(hint, data, userId));
            } else {
                handleAugmentedAutofillHint(hint, data, userId);
            }
        }

        private void handleTriggerPromptDisambiguation(
                @NonNull PromptInsight promptInsight,
                @Nullable Consumer<ContextInsight> onInsightSelected,
                int userId) {
            Objects.requireNonNull(promptInsight, "promptInsight must not be null");

            final PendingIntent promptIntent = promptInsight.getPromptIntent();
            if (promptIntent == null) {
                Slog.w(TAG, "PromptInsight has no prompt intent");
                if (onInsightSelected != null) {
                    onInsightSelected.accept(null);
                }
                return;
            }

            final ResultReceiver resultReceiver =
                    new ResultReceiver((Handler) null) {
                        @Override
                        protected void onReceiveResult(int resultCode, Bundle resultData) {
                            ContextInsight chosenInsight = null;
                            if (resultData != null) {
                                final ContextInsightWrapper wrapper =
                                        resultData.getParcelable(
                                                PersonalContextManager.EXTRA_PROMPT_CHOSEN_INSIGHT,
                                                ContextInsightWrapper.class);
                                if (wrapper != null) {
                                    chosenInsight = wrapper.getContextInsight();
                                }
                            }
                            if (onInsightSelected != null) {
                                onInsightSelected.accept(chosenInsight);
                            }
                        }
                    };

            final PromptRequest promptRequest = new PromptRequest(promptInsight, resultReceiver);
            final Intent fillInIntent = new Intent();
            fillInIntent.putExtra(PersonalContextManager.EXTRA_PROMPT_REQUEST, promptRequest);

            final ActivityOptions options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            try {
                promptIntent.send(
                        getContext(),
                        0,
                        fillInIntent,
                        /* onFinished= */ null,
                        /* handler= */ null,
                        /* requiredPermission= */ null,
                        options.toBundle());
            } catch (PendingIntent.CanceledException e) {
                Slog.e(TAG, "Failed to launch prompt PendingIntent", e);
                if (onInsightSelected != null) {
                    onInsightSelected.accept(null);
                }
            }
        }

        @Override
        public void triggerPromptDisambiguation(
                @NonNull PromptInsight promptInsight,
                @Nullable Consumer<ContextInsight> onInsightSelected,
                int userId) {
            if (Flags.localServiceExecutor()) {
                mExecutor.execute(
                        () -> handleTriggerPromptDisambiguation(
                                promptInsight, onInsightSelected, userId));
            } else {
                handleTriggerPromptDisambiguation(promptInsight, onInsightSelected, userId);
            }
        }
    }
}
