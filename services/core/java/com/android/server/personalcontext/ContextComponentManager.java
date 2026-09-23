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

import android.annotation.Hide;
import android.app.personalcontext.IUnderstanderCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.UnderstanderSettings;
import android.service.personalcontext.renderer.InsightRendererService;
import android.service.personalcontext.understander.ContextUnderstanderService;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.server.LocalServices;
import com.android.server.personalcontext.component.Component;
import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;
import com.android.server.personalcontext.component.client.ServiceClientRefiner;
import com.android.server.personalcontext.component.client.ServiceClientRefinerLegacy;
import com.android.server.personalcontext.component.client.ServiceClientRenderer;
import com.android.server.personalcontext.component.client.ServiceClientUnderstander;
import com.android.server.personalcontext.component.client.ServiceClientUnderstanderLegacy;
import com.android.server.statusbar.StatusBarManagerInternal;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages the collection of personal context components.
 */
@Hide
public class ContextComponentManager
        implements HintProcessingWorkflow.ComponentProvider,
                RendererWorkflow.ComponentProvider,
                LegacyRefinerWorkflow.ComponentProvider,
                LegacyRendererWorkflow.ComponentProvider {
    // TODO(b/450089078): Move these actions to Intent.
    public static final String ACTION_REFINER_SERVICE =
            "android.service.personalcontext.RefinerService";

    /**
     * Understander action used by legacy understanders. New understanders use {@link
     * ContextUnderstanderService#SERVICE_INTERFACE}
     */
    public static final String ACTION_UNDERSTANDER_SERVICE =
            "android.service.personalcontext.UnderstanderService";

    private static final String TAG = "ContextComponentManager";

    private final Context mContext;
    private final UserHandle mUserHandle;

    private final Map<String, Set<Refiner>> mRefinersByPackage = new HashMap<>();
    private final Map<String, Set<Understander>> mUnderstandersByPackage = new HashMap<>();
    private final Map<String, Set<Renderer>> mRenderersByPackage = new HashMap<>();
    private final Map<UUID, Refiner> mRefiners = new HashMap<>();
    private final Map<UUID, Understander> mUnderstanders = new HashMap<>();
    private final Map<UUID, Renderer> mRenderers = new HashMap<>();
    private final OperatingModeProvider mOperatingModeProvider;

    private final AccessController mAccessController;
    private final UnderstanderSettings mUnderstanderSettings;
    private final RemoteCallbackList<IUnderstanderCallback> mUnderstanderCallbacks =
            new RemoteCallbackList<>();

    ContextComponentManager(Context context, UserHandle userHandle,
            OperatingModeProvider operatingModeProvider,
            AccessController accessController,
            UnderstanderSettings understanderSettings) {
        mContext = context;
        mUserHandle = userHandle;
        mOperatingModeProvider = operatingModeProvider;
        mAccessController = accessController;
        mUnderstanderSettings = understanderSettings;
    }

    /** Registers an in-process refiner. */
    public void register(Refiner refiner) {
        registerComponent(
                refiner,
                mRefiners,
                /* packageName= */ null,
                /* componentsByPackage= */ null);
    }

    /** Registers an in-process understander. */
    public void register(Understander understander) {
        registerComponent(
                understander,
                mUnderstanders,
                /* packageName= */ null,
                /* componentsByPackage= */ null);
    }

    /** Registers an in-process renderer. */
    public void register(Renderer renderer) {
        registerComponent(
                renderer,
                mRenderers,
                /* packageName= */ null,
                /* componentsByPackage= */ null);
    }

    /** Looks for all components in packages installed on the device and registers each. */
    public void registerComponentsForAllPackages() {
        registerComponentsForPackage(null);
    }

    private boolean isOperatingPropertiesPresent(
            @OperatingModeProvider.OperatingPropertyFlag int properties) {
        return mOperatingModeProvider.hasProperties(properties);
    }

    private boolean registerLegacyUnderstanderComponent(ServiceInfo serviceInfo) {
        return registerUnderstanderComponent(
                serviceInfo,
                /* allowLegacyUnderstand= */ true,
                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                        | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_HINTS_PERMISSION
                        | AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION
                        | AccessController.ACCESS_BIND_CONTEXT_PERMISSION);
    }

    private boolean registerUnderstanderComponent(
            ServiceInfo serviceInfo,
            boolean allowLegacyUnderstand,
            @AccessController.Access int accessFlags) {
        final ComponentName componentName =
                new ComponentName(serviceInfo.packageName, serviceInfo.name);
        @PersonalContextManager.UnderstanderType int type =
                PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN;
        final List<UnderstanderSettings.EnabledUnderstander> enabled =
                mUnderstanderSettings.getEnabledUnderstanders();
        for (UnderstanderSettings.EnabledUnderstander eu : enabled) {
            if (eu.getComponentName().equals(componentName)) {
                type = eu.getType();
                break;
            }
        }
        final Resources resources = mContext.getResources();
        final boolean allowCatchallFallback = resources != null
                && resources.getBoolean(
                        com.android.internal.R.bool
                                .config_personalContextAllowAgentCatchallFallback);
        return registerComponent(
                serviceInfo,
                accessFlags,
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        allowLegacyUnderstand,
                        mOperatingModeProvider,
                        type,
                        accessFlags,
                        allowCatchallFallback),
                mUnderstanders,
                serviceInfo.packageName,
                mUnderstandersByPackage);
    }

    private void registerAdditionalUnderstandersFromSetting() {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        final List<UnderstanderSettings.EnabledUnderstander> enabledComponents =
                mUnderstanderSettings.getEnabledUnderstanders();
        for (UnderstanderSettings.EnabledUnderstander enabled : enabledComponents) {
            final ComponentName componentName = enabled.getComponentName();
            if (enabled.getType() != PersonalContextManager.UNDERSTANDER_TYPE_AGENT
                    && enabled.getType() != PersonalContextManager.UNDERSTANDER_TYPE_OEM) {
                Slog.w(TAG, "Unknown understander type: " + enabled.getType()
                        + " for " + componentName + ". Skipping registration.");
                continue;
            }

            try {
                ServiceInfo serviceInfo = mContext.getPackageManager().getServiceInfo(
                        componentName, PackageManager.GET_META_DATA);

                @AccessController.Access int accessFlags =
                        AccessController.getUnderstanderAccessFlags(enabled.getType());

                if (registerUnderstanderComponent(
                        serviceInfo, /* allowLegacyUnderstand= */ false, accessFlags)) {
                    Slog.i(TAG, "Registered additional understander from setting: "
                            + componentName);
                } else {
                    Slog.w(TAG, "Failed to register additional understander: "
                            + componentName);
                }
            } catch (PackageManager.NameNotFoundException e) {
                Slog.w(TAG, "Additional understander service not found: " + componentName, e);
            }
        }
    }

    /** Looks for all components in a single package installed on the device and registers each. */
    public void registerComponentsForPackage(String packageName) {
        if (Flags.surfaceBasedWorkflows()) {
            for (ServiceInfo serviceInfo : getServiceInfo(ACTION_REFINER_SERVICE, packageName)) {
                registerComponent(
                        serviceInfo,
                        AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                                    | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST
                                    | AccessController.ACCESS_RECEIVE_HINTS_PERMISSION
                                    | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        new ServiceClientRefiner(mContext, mAccessController, UUID.randomUUID(),
                                serviceInfo, mUserHandle, mOperatingModeProvider),
                        mRefiners,
                        serviceInfo.packageName,
                        mRefinersByPackage);
            }

        } else {
            for (ServiceInfo serviceInfo : getServiceInfo(ACTION_REFINER_SERVICE, packageName)) {
                registerComponent(
                        serviceInfo,
                        AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                                    | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST
                                    | AccessController.ACCESS_RECEIVE_HINTS_PERMISSION
                                    | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        new ServiceClientRefinerLegacy(
                                mContext,
                                mAccessController,
                                UUID.randomUUID(),
                                serviceInfo,
                                mUserHandle,
                                mOperatingModeProvider),
                        mRefiners,
                        serviceInfo.packageName,
                        mRefinersByPackage);
            }
        }

        if (Flags.surfaceBasedWorkflows()) {

            // Register legacy understanders. With the flag on, even legacy understanders return
            // IUnderstander in onBind.
            for (ServiceInfo serviceInfo :
                    getServiceInfo(ACTION_UNDERSTANDER_SERVICE, packageName)) {
                registerLegacyUnderstanderComponent(serviceInfo);
            }
        } else {
            // Register legacy understanders. With the flag off, understanders return IRefinerLegacy
            // in onBind.
            for (ServiceInfo serviceInfo :
                    getServiceInfo(ACTION_UNDERSTANDER_SERVICE, packageName)) {
                registerComponent(
                        serviceInfo,
                        AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                                | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST
                                | AccessController.ACCESS_RECEIVE_HINTS_PERMISSION
                                | AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
                                | AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        new ServiceClientUnderstanderLegacy(
                                mContext,
                                mAccessController,
                                UUID.randomUUID(),
                                serviceInfo,
                                mUserHandle,
                                mOperatingModeProvider),
                        mRefiners,
                        serviceInfo.packageName,
                        mRefinersByPackage);
            }
        }

        for (ServiceInfo serviceInfo :
                getServiceInfo(InsightRendererService.SERVICE_INTERFACE, packageName)) {
            registerComponent(
                    serviceInfo,
                    AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION
                            | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                    new ServiceClientRenderer(mContext, mAccessController,
                            UUID.randomUUID(), serviceInfo, mUserHandle,
                            mOperatingModeProvider),
                    mRenderers,
                    serviceInfo.packageName,
                    mRenderersByPackage);
        }

        registerAdditionalUnderstandersFromSetting();
        notifyUnderstanderCallbacks();
    }

    public void unregisterAllComponents(String reason) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Unregistering all components, reason: " + reason);
        }

        for (Component component : mRefiners.values()) {
            component.release();
        }

        for (Component component : mUnderstanders.values()) {
            component.release();
        }

        for (Component component : mRenderers.values()) {
            component.release();
        }

        mRefiners.clear();
        mRefinersByPackage.clear();
        mUnderstanders.clear();
        mUnderstandersByPackage.clear();
        mRenderers.clear();
        mRenderersByPackage.clear();
        notifyUnderstanderCallbacks();
    }

    /** Unregisters all components provided by a given package installed on the device. */
    public void unregisterComponentsForPackage(String packageName) {
        unregisterComponentsForPackage(packageName, mRefiners, mRefinersByPackage);
        unregisterComponentsForPackage(packageName, mUnderstanders, mUnderstandersByPackage);
        unregisterComponentsForPackage(packageName, mRenderers, mRenderersByPackage);
        notifyUnderstanderCallbacks();
    }

    /**
     * Unregisters and re-registers all components for a given package, notifying callbacks once.
     */
    public void reloadComponentsForPackage(String packageName) {
        unregisterComponentsForPackage(packageName, mRefiners, mRefinersByPackage);
        unregisterComponentsForPackage(packageName, mUnderstanders, mUnderstandersByPackage);
        unregisterComponentsForPackage(packageName, mRenderers, mRenderersByPackage);
        registerComponentsForPackage(packageName);
    }

    /** Registers a callback to be notified when enabled understanders change. */
    public void registerUnderstanderCallback(IUnderstanderCallback callback) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        mUnderstanderCallbacks.register(callback);
    }

    /** Unregisters a callback previously registered. */
    public void unregisterUnderstanderCallback(IUnderstanderCallback callback) {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        mUnderstanderCallbacks.unregister(callback);
    }

    /** Notifies all registered callbacks that understanders have changed. */
    public void notifyUnderstanderCallbacks() {
        if (!Flags.allowUnderstanderRegistration()) {
            return;
        }
        int count = mUnderstanderCallbacks.beginBroadcast();
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mUnderstanderCallbacks.getBroadcastItem(i).onEnabledUnderstandersChanged();
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to notify understander callback", e);
                }
            }
        } finally {
            mUnderstanderCallbacks.finishBroadcast();
        }
    }

    /** Cleans up resources. */
    public void cleanup() {
        mUnderstanderCallbacks.kill();
    }

    /** Gets currently registered refiners/understanders. */
    @Override
    public Collection<Refiner> getRefiners() {
        return mRefiners.values();
    }

    /** Gets currently registered refiners/understanders. */
    @Override
    public Collection<Understander> getUnderstanders() {
        return mUnderstanders.values();
    }

    /** Returns the understanders registered for the given package. */
    @NonNull
    public Set<Understander> getUnderstandersByPackage(@NonNull String packageName) {
        final Set<Understander> understanders = mUnderstandersByPackage.get(packageName);
        return understanders != null ? new HashSet<>(understanders) : Set.of();
    }

    /** Returns the component names of all registered understander services. */
    public List<ComponentName> getRegisteredUnderstanders() {
        final List<ComponentName> componentNames = new ArrayList<>();
        for (Understander understander : mUnderstanders.values()) {
            if (understander instanceof ServiceClientUnderstander client) {
                if (client.getType() == PersonalContextManager.UNDERSTANDER_TYPE_AGENT
                        || client.getType() == PersonalContextManager.UNDERSTANDER_TYPE_OEM) {
                    componentNames.add(client.getComponentName());
                }
            }
        }
        return componentNames;
    }

    /**
     * Returns true if there is at least one registered agent understander whose package
     * can set an agent task via {@link StatusBarManagerInternal}.
     */
    public boolean canSetAgentTask() {
        final StatusBarManagerInternal statusBar =
                LocalServices.getService(StatusBarManagerInternal.class);
        if (statusBar == null) {
            return false;
        }
        for (Understander understander : mUnderstanders.values()) {
            if (understander.isAgentUnderstander()) {
                final ComponentName componentName = understander.getComponentName();
                if (componentName != null
                        && statusBar.canSetAgentTask(
                                componentName.getPackageName(),
                                mUserHandle.getIdentifier())) {
                    return true;
                }
            }
        }
        return false;
    }

    public Collection<Renderer> getRenderersWithProperties(
            @Renderer.RendererProperty int properties) {
        final HashSet<Renderer> renderers = new HashSet<>();

        for (Renderer renderer : mRenderers.values()) {
            if (renderer.hasProperties(properties)) {
                renderers.add(renderer);
            }
        }
        return renderers;
    }

    /** Gets currently registered renderers. */
    @Override
    public Collection<Renderer> getRenderers() {
        return mRenderers.values();
    }

    @Nullable
    Understander getUnderstanderById(UUID id) {
        return mUnderstanders.get(id);
    }

    @Nullable
    Refiner getRefinerById(UUID id) {
        return mRefiners.get(id);
    }

    @Nullable
    @Override
    public Renderer getRendererById(UUID id) {
        return mRenderers.get(id);
    }

    private List<ServiceInfo> getServiceInfo(String action, @Nullable String packageName) {
        final Intent serviceIntent = new Intent(action);
        serviceIntent.setPackage(packageName);

        final List<ResolveInfo> services = mContext.getPackageManager().queryIntentServices(
                serviceIntent, PackageManager.GET_META_DATA);

        final List<ServiceInfo> result = new ArrayList<>();
        for (ResolveInfo resolveInfo : services) {
            if (resolveInfo != null && resolveInfo.serviceInfo != null) {
                result.add(resolveInfo.serviceInfo);
            }
        }

        return result;
    }

    private <T extends Component> void unregisterComponentsForPackage(
            String packageName, Map<UUID, T> components, Map<String, Set<T>> componentsByPackage) {
        final Set<T> oldComponents = componentsByPackage.get(packageName);
        if (oldComponents != null) {
            for (T component : oldComponents) {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, "Unregistering component: " + component);
                }
                component.release();
                components.remove(component.getComponentId());
            }

            componentsByPackage.remove(packageName);
        }
    }

    private <T extends Component> boolean registerComponent(
            ServiceInfo serviceInfo,
            @AccessController.Access int accessFlags,
            @NonNull T component,
            @NonNull Map<UUID, T> components,
            @Nullable String packageName,
            @Nullable Map<String, Set<T>> componentsByPackage) {
        if (isOperatingPropertiesPresent(
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_TEST_PACKAGES_ONLY)
                && ((serviceInfo.applicationInfo.flags & ApplicationInfo.FLAG_TEST_ONLY)
                != ApplicationInfo.FLAG_TEST_ONLY)) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG,
                        "Cannot register component (not test only component while in test mode): "
                                + component);
            }
            return false;
        }

        final ComponentName newComponentName =
                new ComponentName(serviceInfo.packageName, serviceInfo.name);
        for (T existingComponent : components.values()) {
            if (existingComponent instanceof BaseServiceClientComponent) {
                ComponentName existingName =
                        ((BaseServiceClientComponent<?>) existingComponent).getComponentName();
                if (existingName.equals(newComponentName)) {
                    if (Log.isLoggable(TAG, Log.DEBUG)) {
                        Slog.d(TAG, "Component already registered: " + existingName);
                    }
                    return false;
                }
            }
        }

        if (mAccessController.isServiceAllowed(serviceInfo,
                mOperatingModeProvider.filterAccessFlags(accessFlags))) {
            registerComponent(
                    component,
                    components,
                    packageName,
                    componentsByPackage
            );
            return true;
        }
        return false;
    }

    private <T extends Component> void registerComponent(
            @NonNull T component,
            @NonNull Map<UUID, T> components,
            @Nullable String packageName,
            @Nullable Map<String, Set<T>> componentsByPackage) {
        if (Log.isLoggable(TAG, Log.DEBUG)) Slog.d(TAG, "Registering component: " + component);

        components.put(component.getComponentId(), component);
        if (componentsByPackage != null && packageName != null) {
            componentsByPackage.computeIfAbsent(packageName, _unused -> new HashSet<>())
                    .add(component);
        }
    }

    public void dump(@NonNull PrintWriter fout) {
        dumpComponentList(fout, "Refiners", mRefiners.values());
        dumpComponentList(fout, "Understanders", mUnderstanders.values());
        dumpComponentList(fout, "Renderers", mRenderers.values());
    }

    private void dumpComponentList(
            @NonNull PrintWriter fout,
            @NonNull String name,
            @NonNull Collection<? extends Component> components) {
        fout.write(name + "\n");
        fout.write("=".repeat(name.length()) + "\n");
        for (Component component : components) {
            fout.write("  " + component.toString() + "\n");
            component.dump(fout, "    ");
        }
        fout.write(TextUtils.formatSimple("  (%s configured components)\n", components.size()));
        fout.write("\n");
    }
}
