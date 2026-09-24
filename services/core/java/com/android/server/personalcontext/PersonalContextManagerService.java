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

import static android.app.personalcontext.PersonalContextManager.createAttributionActivityIntent;

import static java.util.Collections.emptySet;

import android.Manifest;
import android.annotation.Hide;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.Activity;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.BroadcastOptions;
import android.app.PendingIntent;
import android.app.assist.ActivityId;
import android.app.personalcontext.IUnderstanderCallback;
import android.app.personalcontext.understander.AttributionRequest;
import android.app.personalcontext.understander.FeedbackRequest;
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
import android.service.personalcontext.hint.RecentViewHint;
import android.service.personalcontext.hint.TextClassificationHint;
import android.service.personalcontext.hint.UserInputHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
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
import com.android.server.LocalServices;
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
import com.android.server.personalcontext.component.client.ServiceClientUnderstander;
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
import com.android.server.wm.ActivityAssistInfo;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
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
public class PersonalContextManagerService extends SystemService
        implements AccessController.EventListener {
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
            componentManager.cleanup();
            accessController.end();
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
                Context context,
                AccessController.EventListener eventListener,
                UserHandle user,
                UnderstanderAllowlistManager understanderAllowlistManager);
    }

    /** Factory interface for creating {@link UnderstanderSettings} instances. */
    public interface UnderstanderSettingsFactory {
        /** Get an {@link UnderstanderSettings} instance for the user. */
        UnderstanderSettings getSettingsForUser(int userId);
    }

    /** Interface for injecting shell command execution dependencies in tests. */
    @VisibleForTesting
    public interface ShellInjector {
        default int getCallingUid() {
            return Binder.getCallingUid();
        }
        default int getCallingUserId() {
            return UserHandle.getCallingUserId();
        }
    }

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
    private final UnderstanderAllowlistManager mUnderstanderAllowlistManager;
    private final PersonalContextManagerInternal mInternalService = new LocalService();
    private @PersonalContextManager.OperatingMode int mCurrentOperatingMode =
            PersonalContextManager.OPERATING_MODE_DEFAULT;

    private final ShellInjector mShellInjector;

    ShellInjector getShellInjector() {
        return mShellInjector;
    }

    private final PackageMonitorProxy.PackageMonitorProvider mPackageMonitorProxyProvider = uid -> {
        final int userId = UserHandle.getUserId(uid);
        return mUserStates.contains(userId) ? mUserStates.get(userId).monitors() : Set.of();
    };

    private final SparseArray<OperatingModeProvider> mOperatingModeProviders = new SparseArray<>();

    private final OperationGovernor mOperationGovernor;

    /**
     * Interface for injecting dependencies into {@link PersonalContextManagerService}.
     */
    @VisibleForTesting
    public interface Injector {
        /** Get {@link ScheduledExecutorService}. */
        ScheduledExecutorService getExecutor();

        /** Get {@link ContextLogger}. */
        default ContextLogger getContextLogger() {
            return new ContextLogger(getExecutor());
        }

        /** Get {@link RoleManager}. */
        RoleManager getRoleManager();

        /** Get {@link PackageManagerInternal}. */
        default PackageManagerInternal getPackageManagerInternal() {
            return LocalServices.getService(PackageManagerInternal.class);
        }

        /** Get {@link ContentCaptureManagerInternal}. */
        default ContentCaptureManagerInternal getContentCaptureManagerInternal() {
            return LocalServices.getService(ContentCaptureManagerInternal.class);
        }

        /** Get {@link EmbeddedInsightRendererFactory}. */
        default EmbeddedInsightRendererFactory getEmbeddedInsightRendererFactory() {
            return EmbeddedInsightRenderer::new;
        }

        /** Get {@link SurfaceEmbeddedInsightRendererFactory}. */
        default SurfaceEmbeddedInsightRendererFactory getSurfaceEmbeddedInsightRendererFactory() {
            return SurfaceEmbeddedInsightRenderer::new;
        }

        /** Get {@link AccessControllerFactory}. */
        default AccessControllerFactory getAccessControllerFactory() {
            return AccessController::new;
        }

        /** Get {@link PackageMonitorProxy}. */
        PackageMonitorProxy getPackageMonitorProxy();

        /** Get {@link UnderstanderSettingsFactory}. */
        UnderstanderSettingsFactory getUnderstanderSettingsFactory();

        /** Get {@link UnderstanderAllowlistManager}. */
        UnderstanderAllowlistManager getUnderstanderAllowlistManager();

        /** Get {@link OperationGovernor}. */
        default OperationGovernor getOperationGovernor() {
            return new OperationGovernorImpl();
        }

        /** Get {@link ShellInjector}. */
        default ShellInjector getShellInjector() {
            return new ShellInjector() {};
        }
    }

    @VisibleForTesting
    public static Injector defaultInjector(
            Context context,
            ScheduledExecutorService executor) {
        final UnderstanderAllowlistManager allowlistManager =
                new UnderstanderAllowlistManager(context, executor);
        return new Injector() {
            @Override
            public ScheduledExecutorService getExecutor() {
                return executor;
            }

            @Override
            public RoleManager getRoleManager() {
                return context.getSystemService(RoleManager.class);
            }

            @Override
            public PackageMonitorProxy getPackageMonitorProxy() {
                return new PackageMonitorProxy(context);
            }

            @Override
            public UnderstanderSettingsFactory getUnderstanderSettingsFactory() {
                return userId -> new UnderstanderSettings(
                        context.createContextAsUser(UserHandle.of(userId), 0));
            }

            @Override
            public UnderstanderAllowlistManager getUnderstanderAllowlistManager() {
                return allowlistManager;
            }
        };
    }

    private static Injector defaultInjector(Context context) {
        return defaultInjector(
                context,
                Flags.serviceExecutor()
                        ? ExecutorUtils.createNewExecutor()
                        : Executors.newSingleThreadScheduledExecutor());
    }

    public PersonalContextManagerService(Context context) {
        this(context, defaultInjector(context));
    }

    @VisibleForTesting
    public PersonalContextManagerService(Context context, @NonNull Injector injector) {
        super(context);

        mOperationGovernor = Objects.requireNonNull(injector.getOperationGovernor());
        mExecutor = Objects.requireNonNull(injector.getExecutor());
        mLogger = Objects.requireNonNull(injector.getContextLogger());
        mRoleManager = injector.getRoleManager();
        mPackageManager = injector.getPackageManagerInternal();
        mContentCaptureManagerInternal = injector.getContentCaptureManagerInternal();
        mEmbeddedInsightRendererFactory =
                Objects.requireNonNull(injector.getEmbeddedInsightRendererFactory());
        mSurfaceEmbeddedInsightRendererFactory =
                Objects.requireNonNull(injector.getSurfaceEmbeddedInsightRendererFactory());
        mAccessControllerFactory =
                Objects.requireNonNull(injector.getAccessControllerFactory());
        mPackageMonitorProxy = Objects.requireNonNull(injector.getPackageMonitorProxy());
        mUnderstanderSettingsFactory =
                Objects.requireNonNull(injector.getUnderstanderSettingsFactory());
        mUnderstanderAllowlistManager =
                Objects.requireNonNull(injector.getUnderstanderAllowlistManager());
        mShellInjector = Objects.requireNonNull(injector.getShellInjector());
    }

    private UnderstanderSettings getSettingsForUser(int userId) {
        return mUnderstanderSettingsFactory.getSettingsForUser(userId);
    }

    private boolean areOperatingModePropertyFlagsPresentForUser(int userId,
            @OperatingModeProvider.OperatingPropertyFlag int propertyFlags) {
        return getOperatingModeProvider(userId).hasProperties(propertyFlags);
    }

    @Override
    public void onStart() {
        BinderProxy binderProxy = new BinderProxy(this, mPackageManager);
        publishBinderService(
                Context.PERSONAL_CONTEXT_SERVICE,
                new BinderService(binderProxy, PermissionEnforcer.fromContext(getContext())),
                /* allowIsolated= */ false,
                IServiceManager.DUMP_FLAG_PRIORITY_NORMAL);
        if (Flags.publicApis()) {
            publishBinderService(
                    Context.APP_PERSONAL_CONTEXT_SERVICE,
                    new AppBinderService(
                            binderProxy, PermissionEnforcer.fromContext(getContext())),
                    /* allowIsolated= */ false,
                    IServiceManager.DUMP_FLAG_PRIORITY_NORMAL);
        }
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
                            reloadComponentsForUser(userId, "assistant role changed");
                        }
                    },
                    UserHandle.ALL);
        }
    }

    @Override
    public void onAccessChecked(
            String packageName,
            UserHandle user,
            String description,
            @AccessController.AccessResult int result) {
        if (mLogger != null) {
            mLogger.onAccessChecked(packageName, user, description, result);
        }
    }

    @Override
    public void onAllowedUnderstandersChanged(int userId) {
        reloadComponentsForUser(userId, "allowed understanders changed");
    }

    private void reloadComponentsForUser(int userId, String reason) {
        if (getUserStateSynchronized(userId) != null && isEnabledForUser(userId)) {
            unregisterComponentsForCurrentUser(userId, reason);
            registerComponentsForCurrentUser(userId, reason);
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
                            getContext(), this, user.getUserHandle(),
                            mUnderstanderAllowlistManager);
            accessController.start();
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
            final ServiceInfo screenWhisperServiceInfo =
                    Flags.surfaceBasedWorkflows() && android.app.Flags.statusBarAgentIcon()
                            ? ScreenWhisperRenderer.findScreenWhisperBridgeService(
                                    userContext, user.getUserHandle())
                            : null;
            final ScreenWhisperRenderer screenWhisperRenderer = screenWhisperServiceInfo != null
                    ? new ScreenWhisperRenderer(userContext, accessController, UUID.randomUUID(),
                            screenWhisperServiceInfo, user, operatingModeProvider)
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
            if (userState.screenWhisperRenderer() != null
                    && userState.componentManager.canSetAgentTask()) {
                final ActivityAssistInfo topAssistInfo = getTopVisibleActivityAssistInfo();
                final int currentTopTaskId =
                        topAssistInfo != null
                                ? topAssistInfo.getTaskId()
                                : ActivityTaskManager.INVALID_TASK_ID;
                final ActivityId topActivityId =
                        (topAssistInfo != null && topAssistInfo.getShareableActivityToken() != null)
                                ? new ActivityId(
                                        topAssistInfo.getTaskId(),
                                        topAssistInfo.getShareableActivityToken())
                                : null;

                // If this is a conversation update event containing an input box autofill ID and
                // activity ID (e.g. from the legacy ContentCapture triggering pipeline), mint
                // a remote autofill surface for the input-anchored remote autofill UI instead
                // of the general screen whisper surface.
                boolean addedRemoteAutofillSurface = false;
                ActivityId candidateActivityId = null;
                for (ContextHint hint : hints) {
                    if (hint instanceof ContentCaptureConversationHint convHint
                            && convHint.getConversationEvent()
                                    instanceof ContentCaptureConversationEvent
                                            .ConversationUpdateEvent updateEvent) {
                        ConversationData data = updateEvent.getConversationData();
                        if (data.getActivityId() != null) {
                            candidateActivityId = data.getActivityId();
                        }
                        if (data.getInputBoxAutofillId() != null && data.getActivityId() != null) {
                            final ActivityId associatedActivityId = data.getActivityId();
                            allSurfaces.add(
                                    userState.screenWhisperRenderer()
                                            .mintAutofillSurface(
                                                    data.getInputBoxAutofillId(),
                                                    new ActivityTaskInfo(
                                                            associatedActivityId,
                                                            associatedActivityId.getTaskId())));
                            addedRemoteAutofillSurface = true;
                        }
                    } else if (candidateActivityId == null
                            && hint instanceof RecentViewHint recentViewHint) {
                        candidateActivityId =
                                deriveActivityIdFromComponent(
                                        recentViewHint.getSourceAppActivityComponentName());
                    } else if (candidateActivityId == null
                            && hint instanceof UserInputHint userInputHint) {
                        candidateActivityId =
                                deriveActivityIdFromComponent(
                                        userInputHint.getSourceAppActivityComponentName());
                    } else if (candidateActivityId == null
                            && hint instanceof AutofillInlineRequestHint autofillHint) {
                        candidateActivityId =
                                deriveActivityIdFromComponent(
                                        autofillHint.getActivityComponent());
                    }
                }
                if (!addedRemoteAutofillSurface) {
                    final ActivityId associatedActivityId =
                            candidateActivityId != null ? candidateActivityId : topActivityId;
                    final int associatedTaskId =
                            associatedActivityId != null
                                    ? associatedActivityId.getTaskId()
                                    : currentTopTaskId;
                    allSurfaces.add(
                            userState.screenWhisperRenderer()
                                    .mintWhisperSurface(
                                            new ActivityTaskInfo(
                                                    associatedActivityId, associatedTaskId)));
                }
            }
        }

        HintProcessingWorkflow.start(
                userState.componentManager,
                publishedHints,
                allSurfaces,
                mLogger,
                mExecutor,
                renderParams -> startPublishedInsightWorkflow(userId, renderParams),
                getWorkflowTimeoutMs());
    }

    @VisibleForTesting
    public static final int DEFAULT_MIN_WORKFLOW_TIMEOUT_MS = 5_000;

    @VisibleForTesting
    int getWorkflowTimeoutMs() {
        final int timeoutMs = getContext()
                .getResources()
                .getInteger(
                        com.android.internal.R.integer
                                .config_personalContextHintProcessingWorkflowTimeoutMs);
        return Math.max(DEFAULT_MIN_WORKFLOW_TIMEOUT_MS, timeoutMs);
    }

    @Nullable
    private ActivityAssistInfo getTopVisibleActivityAssistInfo() {
        final ActivityTaskManagerInternal atmInternal =
                LocalServices.getService(ActivityTaskManagerInternal.class);
        if (atmInternal == null) {
            return null;
        }
        final List<ActivityAssistInfo> topActivities = atmInternal.getTopVisibleActivities();
        return !topActivities.isEmpty() ? topActivities.get(0) : null;
    }

    @Nullable
    private ActivityId deriveActivityIdFromComponent(@NonNull ComponentName componentName) {
        final ActivityTaskManagerInternal atmInternal =
                LocalServices.getService(ActivityTaskManagerInternal.class);
        if (atmInternal == null) {
            return null;
        }
        for (ActivityAssistInfo info : atmInternal.getTopVisibleActivities()) {
            if (componentName.equals(info.getComponentName())
                    && info.getShareableActivityToken() != null) {
                return new ActivityId(info.getTaskId(), info.getShareableActivityToken());
            }
        }
        return null;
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

        startPublishedInsightWorkflow(userId, componentId, insights);
    }

    void startPublishedInsightWorkflow(
            @UserIdInt int userId,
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
            // TODO(b/543937235): Move insight publishing away from here.
            final ContextInsight publishedInsight = params.getInsight() != null
                    ? params.getInsight().attachPublisherInfo(params.getUnderstanderComponentId())
                    : null;

            if (params.getVisualizerBinder() != null) {
                Slog.i(
                        TAG,
                        TextUtils.formatSimple(
                                "Received visualizer session from understander %s for surface %s",
                                params.getUnderstanderComponentId(),
                                entry.getKey().getComponentId()));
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
                        new InsightRenderParams(
                                componentId,
                                insight.attachPublisherInfo(componentId),
                                null));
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
                            -> startPublishedInsightWorkflow(userId, componentId, insights),
                    getWorkflowTimeoutMs());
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
        UserHandle userHandle = UserHandle.of(userId);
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

    /**
     * Checks to make sure the caller has the appropriate permissions, allowlists, and other
     * conditions as specified by the accessFlags param. Note that this method throws an
     * exception when the conditions are not satisfied, so care must be taken to not throw
     * within the actual service.
     */
    private void enforceAccess(
            ServiceInvocation invocation,
            @AccessController.Access int accessFlags) {
        final UserState userState = getUserStateSynchronized(invocation.getUserId());

        if (userState == null) {
            Slog.e(
                    TAG,
                    TextUtils.formatSimple(
                            "No user state when enforcing permissions %s", accessFlags));
            throw new RuntimeException("Service not available");
        }

        enforceAccess(invocation, userState, accessFlags);
    }

    private void enforceAccess(
            ServiceInvocation invocation,
            UserState userState,
            @AccessController.Access int accessFlags) {
        final String packageName = invocation.getPackageName();
        final OperatingModeProvider operatingModeProvider =
                getOperatingModeProvider(invocation.getUserId());
        final boolean isTestInstrumented =
                isPackageTestInstrumented(invocation.getUserId(), packageName);
        final @AccessController.Access int filteredFlags =
                operatingModeProvider.filterAccessFlags(accessFlags, isTestInstrumented);

        // Ensures that the current identity has the permissions expected.
        userState.accessController.enforcePermissions(
                invocation.getCallingPid(), invocation.getCallingUid(), filteredFlags);

        // Remove permissions from consideration as they were considered already above.
        if (!userState.accessController.isPackageAllowed(
                packageName,
                filteredFlags & ~AccessController.ACCESS_ALL_PERMISSIONS)) {
            throw new SecurityException(
                    "Package " + packageName + " not allowed to perform operation");
        }
    }

    private void reportEvent(
            int userId,
            String originatingPackageName,
            @Nullable ContextInsight parentInsight,
            InsightEvent event) {
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            Slog.e(TAG, "No user state when reporting insight event");
            return;
        }

        final UUID componentId =
                parentInsight != null && parentInsight.getPublisherComponentId() != null
                        ? parentInsight.getPublisherComponentId()
                        : event.getInsight().getPublisherComponentId();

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
            if (event.getEventType() == InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED
                    && !isLegacyUnderstander(understander)) {
                launchAttributionActivity(event.getContextInsight(), userId);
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
        // Surface-based visualizer sessions receive update events directly from the client, none of
        // the fields that can be updated make a difference to the surface-based renderer.
    }

    private boolean isPackageTestInstrumented(int userId, @Nullable String packageName) {
        if (packageName == null) {
            return false;
        }
        final ActivityManagerInternal ami = getLocalService(ActivityManagerInternal.class);
        if (ami == null || mPackageManager == null) {
            return false;
        }
        final int uid = mPackageManager.getPackageUid(packageName, 0, userId);
        // A negative UID indicates the package was not found for the given user.
        if (uid < 0) {
            return false;
        }
        final int sourceUid = ami.getInstrumentationSourceUid(uid);
        return sourceUid == Process.SHELL_UID || sourceUid == Process.ROOT_UID;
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
        reloadComponentsForUser(userId, "operating mode changed:" + operatingMode);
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

    private void setEnabledForUser(int userId, boolean enabled) {
        Settings.Secure.putIntForUser(
                getContext().getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                enabled ? 1 : 0,
                userId);
    }

    List<ComponentName> getEnabledUnderstanders(int userId) {
        if (!Flags.allowUnderstanderRegistration()) {
            return Collections.emptyList();
        }
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            return Collections.emptyList();
        }
        return userState.componentManager().getRegisteredUnderstanders();
    }

    void registerUnderstanderCallback(int userId, IUnderstanderCallback callback) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        final UserState userState = getUserStateSynchronized(userId);
        if (userState != null) {
            userState.componentManager().registerUnderstanderCallback(callback);
        }
    }

    void unregisterUnderstanderCallback(int userId, IUnderstanderCallback callback) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        final UserState userState = getUserStateSynchronized(userId);
        if (userState != null) {
            userState.componentManager().unregisterUnderstanderCallback(callback);
        }
    }


    boolean isUnderstanderComponentAllowed(
            int userId,
            @Nullable ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type) {
        if (!Flags.allowUnderstanderRegistration()) {
            return false;
        }
        final UserState userState = getUserStateSynchronized(userId);
        if (userState == null) {
            return false;
        }
        return userState.accessController().isUnderstanderComponentAllowed(componentName, type);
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
            if (enabled) {
                final UserState userState = getUserStateSynchronized(userId);
                if (userState == null) {
                    Slog.w(TAG, "Cannot set understander enabled, user " + userId + " not started");
                    return;
                }
                if (!isUnderstanderComponentAllowed(userId, componentName, type)) {
                    Slog.w(TAG, "Understander component not allowed: " + componentName);
                    return;
                }
                try {
                    ServiceInfo serviceInfo = getContext()
                            .createContextAsUser(UserHandle.of(userId), 0)
                            .getPackageManager()
                            .getServiceInfo(componentName, PackageManager.GET_META_DATA);
                    @AccessController.Access int accessFlags =
                            AccessController.getUnderstanderAccessFlags(type);
                    if (!userState.accessController().isServiceAllowed(serviceInfo, accessFlags)) {
                        Slog.w(TAG, "Access denied for understander component " + componentName);
                        return;
                    }
                } catch (PackageManager.NameNotFoundException e) {
                    Slog.w(TAG, "Understander service not found: " + componentName, e);
                    return;
                }
            }
            setUnderstanderEnabledForUser(componentName, type, enabled, userId);
        });
    }

    private void setUnderstanderEnabledForUser(
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            boolean enabled,
            int userId) {
        UnderstanderSettings settings = getSettingsForUser(userId);
        if (settings.setUnderstanderEnabled(componentName, type, enabled)) {
            if (enabled && !isEnabledForUser(userId)) {
                setEnabledForUser(userId, true);
            }
            reloadComponentsFromPackage(componentName.getPackageName(), userId);
        }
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
                        setUnderstanderEnabledForUser(componentName, type, true, userId);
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
        intent.putExtra(Intent.EXTRA_USER, UserHandle.of(userId));
        intent.setPackage(systemUiPackage);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivityAsUser(intent, UserHandle.of(userId));
    }

    private void launchAttributionActivity(ContextInsight insight, int userId) {
        final Intent intent =
                createAttributionActivityIntent(
                        new AttributionRequest(InsightConversionUtils.toApp(insight)))
                        .setPackage(getContext().getString(
                                com.android.internal.R.string.config_systemUi))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivityAsUser(intent, UserHandle.of(userId));
    }

    private static boolean isLegacyUnderstander(@Nullable Understander understander) {
        if (understander instanceof ServiceClientUnderstander client) {
            return client.getType() == PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN;
        }
        return false;
    }

    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
    private void handleTriggerFeedback(
            @UserIdInt int userId,
            @NonNull PendingIntent feedbackIntent,
            @NonNull FeedbackRequest feedbackRequest) {
        if (!Flags.surfaceBasedWorkflows()) {
            Slog.w(TAG, "Cannot trigger feedback: surface_based_workflows flag is disabled");
            return;
        }

        if (!isEnabledForUser(userId)) {
            Slog.w(TAG, "Can't trigger feedback because personal context is not enabled.");
            return;
        }

        if (feedbackIntent == null) {
            Slog.w(TAG, "Cannot trigger feedback: feedbackIntent is null");
            return;
        }

        final String targetPackage = feedbackIntent.getCreatorPackage();
        if (TextUtils.isEmpty(targetPackage)) {
            Slog.w(TAG, "Cannot trigger feedback: targetPackage is empty for feedbackActivity");
            return;
        }

        final ActivityOptions options = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);

        Slog.i(TAG, "Launching feedbackActivity");

        final ResultReceiver resultReceiver = new ResultReceiver(null) {
            @Override
            protected void onReceiveResult(int resultCode, Bundle resultData) {
                if (resultCode == Activity.RESULT_OK) {
                    Slog.i(TAG, "User accepted feedback request");

                    mExecutor.execute(() -> {
                        try {
                            Binder.withCleanCallingIdentity(() -> {
                                final Intent fillInIntent = new Intent();
                                fillInIntent.putExtra(
                                        PersonalContextManager.EXTRA_FEEDBACK_REQUEST,
                                        feedbackRequest);

                                try {
                                    feedbackIntent.send(
                                            getContext(),
                                            0,
                                            fillInIntent,
                                            /* onFinished= */ null,
                                            /* handler= */ null,
                                            /* requiredPermission= */ null,
                                            options.toBundle());
                                } catch (PendingIntent.CanceledException e) {
                                    Slog.e(TAG, "Failed to launch feedback activity", e);
                                }
                            });
                        } catch (Exception e) {
                            Slog.e(TAG, "Failed to launch feedback activity", e);
                        }
                    });
                } else {
                    Slog.i(TAG, "User rejected feedback request");
                }
            }
        };

        final Intent intent =
                android.app.personalcontext.PersonalContextManager
                        .createRequestFeedbackConfirmationIntent(
                                getContext(), targetPackage, resultReceiver);
        Binder.withCleanCallingIdentity(() ->
                getContext().startActivityAsUser(
                        intent, options.toBundle(), UserHandle.of(userId)));
    }
    private void reloadComponentsFromPackage(String packageName, int userId) {
        // Reload components for this package to apply new filter
        final UserState userState = getUserStateSynchronized(userId);
        if (userState != null) {
            userState.componentManager().reloadComponentsForPackage(packageName);
        }
    }

    void clearEnabledUnderstandersAndReload(int userId) {
        mExecutor.execute(() -> {
            UnderstanderSettings settings = getSettingsForUser(userId);
            if (settings.clearEnabledUnderstanders()) {
                reloadComponentsForUser(userId, "clear-enabled-understanders");
            }
        });
    }

    void clearPreviouslyEnabledUnderstanders(int userId) {
        mExecutor.execute(() -> {
            UnderstanderSettings settings = getSettingsForUser(userId);
            settings.clearPreviouslyEnabledUnderstanders();
        });
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    static final class ServiceInvocation {
        private final PersonalContextManagerMetadata mMetadata;
        private final int mCallingPid;
        private final int mCallingUid;

        ServiceInvocation(PersonalContextManagerMetadata metadata, int callingPid, int callingUid) {
            mMetadata = Objects.requireNonNull(metadata, "metadata must not be null");
            mCallingPid = callingPid;
            mCallingUid = callingUid;
        }

        PersonalContextManagerMetadata getMetadata() {
            return mMetadata;
        }

        int getCallingPid() {
            return mCallingPid;
        }

        int getCallingUid() {
            return mCallingUid;
        }

        int getUserId() {
            return mMetadata.getUserId();
        }

        String getPackageName() {
            return mMetadata.getPackageName();
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    static final class BinderProxy {
        private static final String TAG = "PersonalContext";

        private final WeakReference<PersonalContextManagerService> mService;
        private final PackageManagerInternal mPackageManagerInternal;
        private final PackageManager mPackageManager;

        BinderProxy(PersonalContextManagerService service, PackageManagerInternal packageManager) {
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

        private void verifyMetadata(ServiceInvocation invocation) {
            Objects.requireNonNull(invocation, "invocation must not be null");
            Objects.requireNonNull(invocation.getMetadata(), "metadata must not be null");
            verifyUser(invocation);
            verifyCallerPackageName(invocation);
        }

        private void verifyUser(ServiceInvocation invocation) {
            if (Process.SYSTEM_UID == invocation.getCallingUid()) return;
            final int callingUserId = UserHandle.getUserId(invocation.getCallingUid());
            if (invocation.getUserId() != callingUserId) {
                getService()
                        .getContext()
                        .enforceCallingPermission(
                                android.Manifest.permission.INTERACT_ACROSS_USERS,
                                "Cross-user interaction requires INTERACT_ACROSS_USERS. userId="
                                        + invocation.getUserId()
                                        + " callingUserId="
                                        + callingUserId);
            }
        }

        /**
         * Verifies that the package name in the invocation metadata matches one of the packages
         * associated with the calling UID.
         */
        private void verifyCallerPackageName(ServiceInvocation invocation) {
            final int callingUid = invocation.getCallingUid();
            // Let the system identify as any package it likes.
            if (Process.SYSTEM_UID == callingUid) return;

            final String[] validPackages = mPackageManager.getPackagesForUid(callingUid);

            // If we don't have any valid packages then we're running under a test.
            if (validPackages == null) return;

            // Verify that the claimed package belongs to the caller's uid.
            final String packageName = invocation.getPackageName();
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
                ServiceInvocation invocation,
                Runnable permissionCheck,
                @AccessController.Access int accessFlags,
                VoidServiceCallImplementation impl) {
            executeServiceImplementationForResult(
                    invocation, permissionCheck, (callingUid, service) -> {
                        final UserState userState =
                                service.getUserStateSynchronized(invocation.getUserId());
                        if (userState == null) {
                            Slog.w(TAG, "Personal Context not started for user "
                                    + invocation.getUserId());
                            throw new RuntimeException("User state not available");
                        }

                        service.enforceAccess(invocation, userState, accessFlags);

                        impl.execute(callingUid, service);
                        return null;
                    });
        }

        private void executeServiceImplementation(
                ServiceInvocation invocation,
                Runnable permissionCheck,
                VoidServiceCallImplementation impl) {
            executeServiceImplementationForResult(
                    invocation, permissionCheck, (callingUid, service) -> {
                        impl.execute(callingUid, service);
                        return null;
                    });
        }

        private <T> T executeServiceImplementationForResult(
                ServiceInvocation invocation,
                Runnable permissionCheck,
                ServiceCallImplementation<T> impl) {
            final PersonalContextManagerService service = getService();
            final int callingUid = invocation.getCallingUid();

            verifyMetadata(invocation);

            if (permissionCheck != null) {
                final boolean enforcePermissions =
                        service.areOperatingModePropertyFlagsPresentForUser(
                                invocation.getUserId(),
                                OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS);
                if (enforcePermissions) {
                    permissionCheck.run();
                }
            }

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

        public boolean isPersonalContextModeEnabled(
                ServiceInvocation invocation,
                String packageName) {
            if (Flags.serviceExecutor()) {
                return Boolean.TRUE.equals(executeServiceImplementationForResult(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.isPersonalContextModeEnabled(
                                packageName, callingUid, invocation.getUserId())));
            } else {
                verifyMetadata(invocation);
                final int callingUid = invocation.getCallingUid();

                return Boolean.TRUE.equals(Binder.withCleanCallingIdentity(() ->
                        getService().isPersonalContextModeEnabled(
                                packageName, callingUid, invocation.getUserId())));
            }
        }

        private boolean enforcePermissions(int userId) {
            return getService().areOperatingModePropertyFlagsPresentForUser(userId,
                    OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS);
        }

        public void setPersonalContextModeEnabled(
                ServiceInvocation invocation,
                String packageName,
                boolean enabled,
                Runnable enforcePermissionCheck) {
            final int mode = enabled
                    ? PackageManager.PERSONAL_CONTEXT_MODE_USER_ON
                    : PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF;

            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        enforcePermissionCheck,
                        (callingUid, service) -> {
                            if (mPackageManagerInternal.setPersonalContextMode(
                                    packageName, callingUid, invocation.getUserId(), mode)) {
                                service.sendPersonalContextModeChangedBroadcasts(
                                                packageName, invocation.getUserId());
                            }
                        });
            } else {
                if (enforcePermissions(invocation.getUserId())) {
                    enforcePermissionCheck.run();
                }

                verifyMetadata(invocation);
                final int callingUid = invocation.getCallingUid();
                Binder.withCleanCallingIdentity(
                        () -> {
                            if (mPackageManagerInternal.setPersonalContextMode(
                                    packageName, callingUid, invocation.getUserId(), mode)) {
                                getService()
                                        .sendPersonalContextModeChangedBroadcasts(
                                                packageName, invocation.getUserId());
                            }
                        });
            }
        }

        public boolean isEnabled(ServiceInvocation invocation) {
            if (Flags.serviceExecutor()) {
                return Boolean.TRUE.equals(executeServiceImplementationForResult(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.isEnabledForUser(invocation.getUserId())));
            } else {
                verifyMetadata(invocation);
                return Boolean.TRUE.equals(
                        Binder.withCleanCallingIdentity(
                                () -> getService().isEnabledForUser(invocation.getUserId())));
            }
        }

        public void setEnabled(
                ServiceInvocation invocation,
                boolean enabled,
                Runnable enforcePermissionCheck) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        enforcePermissionCheck,
                        (callingUid, service) -> service.setEnabledForUser(
                                invocation.getUserId(), enabled));
            } else {
                if (enforcePermissions(invocation.getUserId())) {
                    enforcePermissionCheck.run();
                }

                verifyMetadata(invocation);
                Binder.withCleanCallingIdentity(
                        () -> getService().setEnabledForUser(invocation.getUserId(), enabled));
            }
        }

        public void publishTriggeringHint(
                ServiceInvocation invocation,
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
            final int accessFlags = AccessController.ACCESS_PUBLISH_HINTS_PERMISSION
                    | AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST;
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        accessFlags,
                        (callingUid, service) -> {
                            if (Flags.surfaceBasedWorkflows()) {
                                service.startHintProcessingWorkflow(
                                        invocation.getUserId(),
                                        callingUid,
                                        invocation.getPackageName(),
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
                                        invocation.getUserId(),
                                        callingUid,
                                        invocation.getPackageName(),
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
                getService().enforceAccess(invocation, accessFlags);

                verifyMetadata(invocation);

                final int callingUid = invocation.getCallingUid();
                Binder.withCleanCallingIdentity(
                        () -> {
                            if (Flags.surfaceBasedWorkflows()) {
                                getService()
                                        .startHintProcessingWorkflow(
                                                invocation.getUserId(),
                                                callingUid,
                                                invocation.getPackageName(),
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
                                                invocation.getUserId(),
                                                callingUid,
                                                invocation.getPackageName(),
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

        public void publishRemoteAutofillHint(
                ServiceInvocation invocation,
                android.app.personalcontext.hint.ContextHintWrapper hintWrapper,
                AutofillId autofillId,
                IBinder activityToken,
                int taskId) {
            final int accessFlags = AccessController.ACCESS_PUBLISH_HINTS_PERMISSION
                    | AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST;
            executeServiceImplementation(
                    invocation,
                    /* permissionCheck= */ null,
                    accessFlags,
                    (callingUid, service) -> {
                        final UserState userState = service.getUserStateSynchronized(
                                invocation.getUserId());
                        if (userState == null) {
                            Slog.w(TAG, "Cannot publish remote autofill hint, "
                                    + "no component manager for user " + invocation.getUserId());
                            return;
                        }

                        if (userState.screenWhisperRenderer() == null) {
                            Slog.w(TAG, "Cannot publish remote autofill hint, "
                                    + "ScreenWhisperRenderer is not registered");
                            return;
                        }

                        ActivityId activityId = new ActivityId(taskId, activityToken);
                        ContextSurface autofillSurface = userState.screenWhisperRenderer()
                                .mintAutofillSurface(
                                        autofillId, new ActivityTaskInfo(activityId, taskId));

                        service.startHintProcessingWorkflow(
                                invocation.getUserId(),
                                callingUid,
                                invocation.getPackageName(),
                                Set.of(HintConversionUtils.toService(hintWrapper.getContextHint())),
                                Collections.emptySet(),
                                Set.of(autofillSurface),
                                Collections.emptySet());
                    });
        }

        public void publishInsight(
                ServiceInvocation invocation,
                List<ContextInsightWrapper> insights,
                ParcelUuid componentId) {
            final int accessFlags = AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION
                    | AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST;
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        accessFlags,
                        (callingUid, service) -> service.startInsightWorkflow(
                                invocation.getPackageName(),
                                invocation.getUserId(),
                                componentId.getUuid(),
                                ContextInsightWrapper.unwrapInto(
                                        insights, new HashSet<>())));
            } else {
                getService().enforceAccess(invocation, accessFlags);

                verifyMetadata(invocation);

                Binder.withCleanCallingIdentity(
                        () -> getService().startInsightWorkflow(
                                invocation.getPackageName(),
                                invocation.getUserId(),
                                componentId.getUuid(),
                                ContextInsightWrapper.unwrapInto(
                                        insights, new HashSet<>())));
            }
        }

        public android.app.personalcontext.hint.PublishedContextHintWrapper signHint(
                ServiceInvocation invocation,
                android.app.personalcontext.hint.ContextHintWrapper hint,
                List<android.app.personalcontext.hint.ContextHintWrapper> attributionHints) {
            verifyMetadata(invocation);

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
                                                        invocation.getPackageName(),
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
                                                        invocation.getPackageName(),
                                                        emptySet(),
                                                        signedAttributionHints)));
                    });
        }

        public void registerInsightSurfaceClient(
                ServiceInvocation invocation,
                InsightSurfaceClientInfo clientInfo) {
            final int accessFlags = AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                    | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION
                    | AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST
                    | AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION;
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        accessFlags,
                        (callingUid, service) -> service.registerInsightSurfaceClient(
                                invocation.getPackageName(),
                                invocation.getUserId(),
                                clientInfo));
            } else {
                getService().enforceAccess(
                        invocation,
                        accessFlags);

                verifyMetadata(invocation);

                Binder.withCleanCallingIdentity(
                        () -> getService().registerInsightSurfaceClient(
                                invocation.getPackageName(),
                                invocation.getUserId(),
                                clientInfo));
            }
        }

        public android.app.personalcontext.Token mintToken() {
            return Token.toApp(new Token());
        }

        public void unregisterInsightSurfaceClient(
                ServiceInvocation invocation,
                ParcelUuid id) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
                        (callingUid, service) -> service.unregisterInsightSurfaceClient(
                                invocation.getUserId(), id.getUuid()));
            } else {
                getService().enforceAccess(
                        invocation,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION);

                verifyMetadata(invocation);

                Binder.withCleanCallingIdentity(
                        () -> getService().unregisterInsightSurfaceClient(
                                invocation.getUserId(), id.getUuid()));
            }
        }

        public void publishInsightSurfaceHints(
                ServiceInvocation invocation,
                List<android.app.personalcontext.hint.ContextHintWrapper> hints,
                InsightSurfaceClientInfo clientInfo) {
            final int accessFlags = AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                    | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION;
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        accessFlags,
                        (callingUid, service) ->
                                service.publishInsightSurfaceHints(
                                        invocation.getUserId(),
                                        callingUid,
                                        invocation.getPackageName(),
                                        ContextHintWrapper.unwrapInto(
                                                HintConversionUtils.toServiceList(hints),
                                                new HashSet<>()),
                                        clientInfo));
            } else {
                getService().enforceAccess(invocation, accessFlags);

                verifyMetadata(invocation);

                final int callingUid = invocation.getCallingUid();

                Binder.withCleanCallingIdentity(
                        () ->
                                getService()
                                        .publishInsightSurfaceHints(
                                                invocation.getUserId(),
                                                callingUid,
                                                invocation.getPackageName(),
                                                ContextHintWrapper.unwrapInto(
                                                        HintConversionUtils.toServiceList(hints),
                                                        new HashSet<>()),
                                                clientInfo));
            }
        }

        public void reportEvent(
                ServiceInvocation invocation,
                ContextInsightWrapper parentInsightWrapper,
                InsightEvent event) {
            final ContextInsight parentInsight =
                    parentInsightWrapper != null ? parentInsightWrapper.getContextInsight() : null;
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.reportEvent(
                                invocation.getUserId(),
                                invocation.getPackageName(),
                                parentInsight,
                                event));
            } else {
                verifyMetadata(invocation);

                Binder.withCleanCallingIdentity(
                        () -> getService().reportEvent(
                                invocation.getUserId(),
                                invocation.getPackageName(),
                                parentInsight,
                                event));
            }
        }

        public void setOperatingMode(
                ServiceInvocation invocation,
                int mode,
                Runnable enforcePermissionCheck) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG,
                        "binder::setOperatingMode. userId:" + invocation.getUserId() + " mode:"
                                + mode);
            }

            verifyMetadata(invocation);
            enforcePermissionCheck.run();

            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) -> service.updateOperatingMode(mode));
            } else {
                Binder.withCleanCallingIdentity(
                        () -> getService().updateOperatingMode(mode));
            }
        }

        protected void dump(
                @NonNull FileDescriptor fd, @NonNull PrintWriter fout, @Nullable String[] args) {
            final PersonalContextManagerService service = getService();
            if (!DumpUtils.checkDumpPermission(service.getContext(), TAG, fout)) {
                return;
            }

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

            if (service.mUnderstanderAllowlistManager != null) {
                service.mUnderstanderAllowlistManager.dump(fout);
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

        public void updateEmbeddedClientInfo(
                ServiceInvocation invocation,
                InsightSurfaceClientInfo oldClientInfo,
                InsightSurfaceClientInfo newClientInfo) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
                        (callingUid, service) -> service.updateEmbeddedClientInfo(
                                invocation.getUserId(), oldClientInfo, newClientInfo));
            } else {
                getService().enforceAccess(
                        invocation,
                        AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION);

                verifyMetadata(invocation);
                Binder.withCleanCallingIdentity(
                        () -> getService().updateEmbeddedClientInfo(
                                invocation.getUserId(), oldClientInfo, newClientInfo));
            }
        }

        public void setUnderstanderEnabled(
                ServiceInvocation invocation,
                ComponentName componentName,
                @PersonalContextManager.UnderstanderType int understanderType,
                boolean enabled,
                Runnable enforcePermissionCheck) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "setUnderstanderEnabled is disabled");
            }
            verifyMetadata(invocation);
            if (enforcePermissions(invocation.getUserId())) {
                enforcePermissionCheck.run();
            }
            Binder.withCleanCallingIdentity(() ->
                    getService().setUnderstanderEnabled(
                            componentName, understanderType, enabled, invocation.getUserId(),
                            invocation.getPackageName())
            );
        }

        public void requestUnderstanderEnabled(
                ServiceInvocation invocation,
                ComponentName componentName,
                @PersonalContextManager.UnderstanderType int understanderType,
                Runnable enforcePermissionCheck) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException("requestUnderstanderEnabled is disabled");
            }
            verifyMetadata(invocation);
            if (enforcePermissions(invocation.getUserId())) {
                enforcePermissionCheck.run();
            }
            Binder.withCleanCallingIdentity(
                    () ->
                            getService()
                                    .requestUnderstanderEnabled(
                                            componentName,
                                            understanderType,
                                            invocation.getUserId()));
        }

        public int getPersonalContextModeEnabledDefault(
                ServiceInvocation invocation) {
            if (Flags.serviceExecutor()) {
                return executeServiceImplementationForResult(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.getPersonalContextModeEnabledDefault(
                                        invocation.getUserId()));
            } else {
                verifyMetadata(invocation);
                return Binder.withCleanCallingIdentity(
                        () -> getService().getPersonalContextModeEnabledDefault(
                                invocation.getUserId()));
            }
        }

        public void setPersonalContextModeEnabledDefault(
                ServiceInvocation invocation,
                int value,
                Runnable enforcePermissionCheck) {
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        enforcePermissionCheck,
                        (callingUid, service) ->
                                service.setPersonalContextModeEnabledDefault(
                                        value, invocation.getUserId()));
            } else {
                if (enforcePermissions(invocation.getUserId())) {
                    enforcePermissionCheck.run();
                }
                verifyMetadata(invocation);
                Binder.withCleanCallingIdentity(
                        () -> getService().setPersonalContextModeEnabledDefault(
                                value, invocation.getUserId()));
            }
        }
        public List<ComponentName> getEnabledUnderstanders(
                ServiceInvocation invocation) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "getEnabledUnderstanders is disabled");
            }
            if (Flags.serviceExecutor()) {
                return executeServiceImplementationForResult(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.getEnabledUnderstanders(invocation.getUserId()));
            } else {
                verifyMetadata(invocation);
                return Binder.withCleanCallingIdentity(
                        () -> getService().getEnabledUnderstanders(invocation.getUserId()));
            }
        }

        public void registerUnderstanderCallback(
                ServiceInvocation invocation, IUnderstanderCallback callback) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "registerUnderstanderCallback is disabled");
            }
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.registerUnderstanderCallback(
                                        invocation.getUserId(), callback));
            } else {
                verifyMetadata(invocation);
                Binder.withCleanCallingIdentity(
                        () ->
                                getService()
                                        .registerUnderstanderCallback(
                                                invocation.getUserId(), callback));
            }
        }

        public void unregisterUnderstanderCallback(
                ServiceInvocation invocation, IUnderstanderCallback callback) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "unregisterUnderstanderCallback is disabled");
            }
            if (Flags.serviceExecutor()) {
                executeServiceImplementation(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.unregisterUnderstanderCallback(
                                        invocation.getUserId(), callback));
            } else {
                verifyMetadata(invocation);
                Binder.withCleanCallingIdentity(
                        () ->
                                getService()
                                        .unregisterUnderstanderCallback(
                                                invocation.getUserId(), callback));
            }
        }

        boolean isUnderstanderComponentAllowed(
                ServiceInvocation invocation,
                ComponentName componentName,
                int understanderType) {
            if (!Flags.allowUnderstanderRegistration()) {
                throw new UnsupportedOperationException(
                        "isUnderstanderComponentAllowed is disabled");
            }
            if (Flags.serviceExecutor()) {
                return executeServiceImplementationForResult(
                        invocation,
                        /* permissionCheck= */ null,
                        (callingUid, service) ->
                                service.isUnderstanderComponentAllowed(
                                        invocation.getUserId(),
                                        componentName,
                                        understanderType));
            } else {
                verifyMetadata(invocation);
                return Binder.withCleanCallingIdentity(
                        () -> getService().isUnderstanderComponentAllowed(
                                invocation.getUserId(),
                                componentName,
                                understanderType));
            }
        }

        void onShellCommand(Binder target, FileDescriptor in, FileDescriptor out,
                FileDescriptor err, String[] args, ShellCallback callback,
                ResultReceiver resultReceiver) throws RemoteException {
            (new Shell()).exec(target, in, out, err, args, callback, resultReceiver);
        }

        private class Shell extends ShellCommand {
            @SuppressLint("AndroidFrameworkRequiresPermission")
            @Override
            public int onCommand(String cmd) {
                if (cmd == null) {
                    return handleDefaultCommands(cmd);
                }

                final PrintWriter pw = getOutPrintWriter();

                final int callingUid = getService().getShellInjector().getCallingUid();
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
                    case "set-enable-understander" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        int userId = getService().getShellInjector().getCallingUserId();
                        String opt;
                        while ((opt = getNextOption()) != null) {
                            if ("--user".equals(opt)) {
                                userId = UserHandle.parseUserArg(getNextArgRequired());
                            } else {
                                pw.println("Error: Unknown option: " + opt);
                                return -1;
                            }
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
                        final String enabledStr = getNextArgRequired();
                        final boolean enabled = Boolean.parseBoolean(enabledStr);

                        pw.println("Setting understander enabled for "
                                + componentName.flattenToShortString()
                                + " with type " + typeStr + " to " + enabled
                                + " for user " + userId + "...");
                        getService().setUnderstanderEnabled(
                                componentName, type, enabled,
                                userId,
                                componentName.getPackageName());
                        return 0;
                    }
                    case "request-enable-understander" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        int userId = getService().getShellInjector().getCallingUserId();
                        String opt;
                        while ((opt = getNextOption()) != null) {
                            if ("--user".equals(opt)) {
                                userId = UserHandle.parseUserArg(getNextArgRequired());
                            } else {
                                pw.println("Error: Unknown option: " + opt);
                                return -1;
                            }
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
                                + " with type " + typeStr
                                + " for user " + userId + "...");
                        getService().requestUnderstanderEnabled(
                                componentName, type,
                                userId);
                        return 0;
                    }
                    case "clear-enabled-understanders" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        int userId = getService().getShellInjector().getCallingUserId();
                        String opt;
                        while ((opt = getNextOption()) != null) {
                            if ("--user".equals(opt)) {
                                userId = UserHandle.parseUserArg(getNextArgRequired());
                            } else {
                                pw.println("Error: Unknown option: " + opt);
                                return -1;
                            }
                        }
                        pw.println("Clearing all enabled understanders for user " + userId + "...");
                        getService().clearEnabledUnderstandersAndReload(userId);
                        return 0;
                    }
                    case "clear-previously-enabled-understanders" -> {
                        if (!Flags.allowUnderstanderRegistration()) {
                            pw.println("Error: PersonalContext understander "
                                    + "registration is disabled");
                            return -1;
                        }
                        int userId = getService().getShellInjector().getCallingUserId();
                        String opt;
                        while ((opt = getNextOption()) != null) {
                            if ("--user".equals(opt)) {
                                userId = UserHandle.parseUserArg(getNextArgRequired());
                            } else {
                                pw.println("Error: Unknown option: " + opt);
                                return -1;
                            }
                        }
                        pw.println("Clearing all previously enabled understanders for user "
                                + userId + "...");
                        getService().clearPreviouslyEnabledUnderstanders(userId);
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
                    pw.println("  set-enable-understander [--user <USER_ID>] <component_name> "
                            + "[agent/oem] [true/false]");
                    pw.println("    Enables or disables the understander "
                            + "component of the specified type");
                    pw.println("  request-enable-understander [--user <USER_ID>] <component_name> "
                            + "[agent/oem]");
                    pw.println("    Requests enabling the understander "
                            + "component of the specified type");
                    pw.println("  clear-enabled-understanders [--user <USER_ID>]");
                    pw.println("    Clears all enabled understander components");
                    pw.println("  clear-previously-enabled-understanders [--user <USER_ID>]");
                    pw.println("    Clears all previously enabled understander components");
                }
            }
        }
    }


    @VisibleForTesting
    class LocalService extends PersonalContextManagerInternal {
        private void runOnExecutor(@NonNull Runnable runnable) {
            if (Flags.serviceExecutor() && !ExecutorUtils.isOnExecutorThread()) {
                mExecutor.execute(() -> {
                    try {
                        runnable.run();
                    } catch (Exception e) {
                        Slog.e(TAG, "Error executing LocalService operation on executor", e);
                    }
                });
            } else {
                try {
                    runnable.run();
                } catch (Exception e) {
                    Slog.e(TAG, "Error executing LocalService operation", e);
                }
            }
        }

        private <T> T runBlockingOnExecutorWithResult(@NonNull Callable<T> callable) {
            try {
                if (Flags.serviceExecutor() && !ExecutorUtils.isOnExecutorThread()) {
                    return mExecutor.submit(callable).get();
                } else {
                    return callable.call();
                }
            } catch (Exception e) {
                Slog.e(TAG, "Error executing LocalService operation on executor", e);
                return null;
            }
        }

        @Override
        public boolean isPersonalContextServiceEnabledForPackage(
                String packageName, @UserIdInt int userId) {
            return Boolean.TRUE.equals(runBlockingOnExecutorWithResult(
                    () -> isEnabledForUser(userId) && isPersonalContextModeEnabled(packageName,
                            Process.myUid(), userId)));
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
            runOnExecutor(() -> handleNotificationEvent(event));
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
                        Collections.emptySet(),
                        Set.of(userState.textClassificationActionRenderer().mintSurface(
                                sessionId, request)),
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
            runOnExecutor(() -> handleTextClassifyRequest(userId, sessionId, request));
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
            runOnExecutor(() -> handleTriggeringHint(hints, renderTokens, userId));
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
            runOnExecutor(() -> handleAugmentedAutofillHint(hint, data, userId));
        }

        private void handleTriggerPromptDisambiguation(
                @NonNull android.app.personalcontext.insight.PromptInsight promptInsight,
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
                                final android.app.personalcontext.insight
                                                .ContextInsightWrapper wrapper =
                                        resultData.getParcelable(
                                                android.app.personalcontext.PersonalContextManager
                                                        .EXTRA_PROMPT_CHOSEN_INSIGHT,
                                                android.app.personalcontext.insight
                                                        .ContextInsightWrapper.class);
                                if (wrapper != null) {
                                    chosenInsight = (ContextInsight)
                                            InsightConversionUtils.toService(
                                                    wrapper.getContextInsight());
                                }
                            }
                            if (onInsightSelected != null) {
                                onInsightSelected.accept(chosenInsight);
                            }
                        }
                    };

            final android.app.personalcontext.insight.PromptRequest promptRequest =
                    new android.app.personalcontext.insight.PromptRequest(
                            promptInsight, resultReceiver);
            final Intent fillInIntent = new Intent();
            fillInIntent.putExtra(
                    android.app.personalcontext.PersonalContextManager.EXTRA_PROMPT_REQUEST,
                    promptRequest);

            final ActivityOptions options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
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
            final android.app.personalcontext.insight.PromptInsight appPromptInsight =
                    (android.app.personalcontext.insight.PromptInsight)
                            InsightConversionUtils.toApp(promptInsight);
            runOnExecutor(() -> handleTriggerPromptDisambiguation(
                    appPromptInsight, onInsightSelected, userId));
        }

        @Override
        public void reportInsightEvent(
                @UserIdInt int userId,
                ContextInsight insight,
                @InsightEvent.EventType int eventType) {
            final InsightEvent event =
                    new InsightEvent(eventType, insight, System.currentTimeMillis());

            runOnExecutor(() ->reportEvent(
                        userId,
                        SYSTEM_PACKAGE,
                        insight,
                        event));
        }

        @RequiresPermission(Manifest.permission.INTERACT_ACROSS_USERS)
        @Override
        public void triggerFeedback(
                @UserIdInt int userId,
                @NonNull PendingIntent feedbackIntent,
                @NonNull FeedbackRequest feedbackRequest) {
            if (Flags.surfaceBasedWorkflows()) {
                runOnExecutor(() ->handleTriggerFeedback(userId, feedbackIntent, feedbackRequest));
            }
        }
    }
}
