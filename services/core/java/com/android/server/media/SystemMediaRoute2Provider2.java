/*
 * Copyright 2024 The Android Open Source Project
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

package com.android.server.media;

import static android.media.MediaRoute2Info.FEATURE_LIVE_AUDIO;
import static android.media.MediaRoute2Info.FEATURE_LIVE_VIDEO;
import static android.media.MediaRoute2Info.PLAYBACK_VOLUME_FIXED;
import static android.media.MediaRoute2Info.ROUTING_TYPE_APP_PROJECTION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_AUDIO_PROJECTION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING;
import static android.media.MediaRoute2Info.ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION;
import static android.media.MediaRoute2Info.ROUTING_TYPE_OTHER;
import static android.media.MediaRoute2ProviderService.REQUEST_ID_NONE;
import static android.media.RoutingSessionInfo.RELEASE_TYPE_CASTING;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.RunningAppProcessInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.media.AudioManager;
import android.media.MediaRoute2Info;
import android.media.MediaRoute2ProviderInfo;
import android.media.MediaRoute2ProviderService;
import android.media.MediaRoute2ProviderService.Reason;
import android.media.MediaRouter2;
import android.media.MediaRouter2Utils;
import android.media.RouteDiscoveryPreference;
import android.media.RoutingSessionInfo;
import android.os.Binder;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.Preconditions;
import com.android.media.flags.Flags;
import com.android.server.media.MediaRoute2ProviderServiceProxy.PrivilegedRoutingSessionCallback;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Extends {@link SystemMediaRoute2Provider} by adding system routes provided by {@link
 * MediaRoute2ProviderService provider services}.
 *
 * <p>System routes are those which can handle the system audio and/or video.
 */
/* package */ class SystemMediaRoute2Provider2 extends SystemMediaRoute2Provider {

    private static final String UNIQUE_SYSTEM_ID_PREFIX = "SYSTEM";
    private static final String UNIQUE_SYSTEM_ID_SEPARATOR = "-";

    /**
     * The portion of {@link RoutingSessionInfo#getVolumeMax()} that changes as a result of a volume
     * key press.
     */
    private static final float VOLUME_KEY_PRESS_STEP = 0.05f;

    /**
     * The maximum duration during which a routing session volume change is considered the result of
     * a volume key press.
     */
    private static final long SHOW_UI_FOR_VOLUME_CHANGE_TIMEOUT_MS = 3000;

    /**
     * Holds routing types that require a transferable route.
     *
     * <p>For example, projecting audio (or the app) means the selected route is replaced with the
     * target route. As opposed to being added to the selected routes, which is the case for display
     * mirroring without audio projection where both local and remote routes are active.
     */
    private static final Set<Integer> TRANSFERABLE_ROUTING_TYPES =
            Set.of(
                    ROUTING_TYPE_AUDIO_PROJECTION,
                    ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION,
                    ROUTING_TYPE_APP_PROJECTION);

    /**
     * Holds routing types that require a selectable route.
     *
     * <p>These routing types, when active, are part of the selected routes but don't replace the
     * previously selected route. This type is mainly necessary because historically the
     * MediaRouter2 framework doesn't deal with video outputs. For example, in order to correctly
     * reflect where the audio is going to while mirroring the display, we need to add the display
     * mirroring route to the selected routes, as opposed to replacing the selected route (which
     * holds the audio output route).
     */
    private static final Set<Integer> SELECTABLE_ROUTING_TYPES =
            Set.of(ROUTING_TYPE_DISPLAY_MIRRORING);

    /**
     * The minimum {@link ActivityManager.RunningAppProcessInfo package importance} that an app must
     * hold for its media to be re-routed.
     *
     * <p>If an app's importance falls below this threshold, any associated routing sessions are
     * released.
     *
     * <p>Note that importance is inversely proportional to the numeric value: A smaller numeric
     * value means more importance.
     */
    private static final int MINIMUM_IMPORTANCE_FOR_REROUTING =
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE;

    private final PackageManager mPackageManager;
    private final ActivityManager mActivityManager;
    private final Runnable mClearShouldShowVolumeUiFlagRunnable = this::clearShouldShowVolumeUiFlag;

    @GuardedBy("mLock")
    private MediaRoute2ProviderInfo mLastSystemProviderInfo;

    @GuardedBy("mLock")
    private Set<Integer> mRequestedRoutingTypes = Set.of();

    @GuardedBy("mLock")
    private final Map<String, ProviderProxyRecord> mProxyRecords = new ArrayMap<>();

    @GuardedBy("mLock")
    private final Map<String, PrivilegedRoutingSessionRecord> mSessionOriginalIdToSessionRecord =
            new ArrayMap<>();

    /**
     * Maps package names to corresponding sessions maintained by {@link MediaRoute2ProviderService
     * provider services}.
     */
    @GuardedBy("mLock")
    private final Map<String, PrivilegedRoutingSessionRecord> mPackageNameToSessionRecord =
            new ArrayMap<>();

    /**
     * Maps route {@link MediaRoute2Info#getOriginalId original ids} to the id of the {@link
     * MediaRoute2ProviderService provider service} that manages the corresponding route.
     */
    @GuardedBy("mLock")
    private final Map<String, String> mOriginalRouteIdToProviderId = new ArrayMap<>();


    /**
     * Holds the original id of a session that has recently received a volume adjustment request due
     * to a volume key press.
     */
    @GuardedBy("mLock")
    @Nullable
    private String mRecentRecipientOfVolumeKeyPressOriginalId = null;

    private static final ComponentName LEGACY_COMPONENT_NAME =
            new ComponentName(
                    SystemMediaRoute2Provider2.class.getPackage().getName(),
                    SystemMediaRoute2Provider2.class.getName());

    private static final ComponentName PRIVILEGED_COMPONENT_NAME =
            new ComponentName(
                    MediaRouter2.PACKAGE_NAME_SYSTEM, SystemMediaRoute2Provider.class.getName());

    public static SystemMediaRoute2Provider2 create(
            Context context, UserHandle user, Looper looper) {
        ComponentName componentName =
                Flags.enableAndroidPackageNameForSystemProvider()
                        ? PRIVILEGED_COMPONENT_NAME
                        : LEGACY_COMPONENT_NAME;
        var instance = new SystemMediaRoute2Provider2(context, componentName, user, looper);
        instance.updateProviderState();
        instance.updateSessionInfosIfNeeded();
        return instance;
    }

    @SuppressLint("MissingPermission") // We are running within the system_server.
    private SystemMediaRoute2Provider2(
            Context context, ComponentName componentName, UserHandle user, Looper looper) {
        super(context, componentName, user, looper);
        Preconditions.checkState(Flags.enableMirroringInMediaRouter2());
        mPackageManager = context.getPackageManager();
        mActivityManager = Objects.requireNonNull(context.getSystemService(ActivityManager.class));
        mActivityManager.addOnUidImportanceListener(
                this::onUidImportanceChanged, MINIMUM_IMPORTANCE_FOR_REROUTING);
    }

    @Override
    public void requestCreateSession(
            long requestId,
            String packageName,
            String routeOriginalId,
            android.os.Bundle sessionHints,
            @RoutingSessionInfo.TransferReason int transferReason,
            @NonNull UserHandle transferInitiatorUserHandle,
            @NonNull String transferInitiatorPackageName) {
        synchronized (mLock) {
            var targetProviderProxyId = mOriginalRouteIdToProviderId.get(routeOriginalId);
            var targetProviderProxyRecord = mProxyRecords.get(targetProviderProxyId);
            var serviceTargetRoute =
                    targetProviderProxyRecord != null
                            ? targetProviderProxyRecord.getRouteByOriginalId(routeOriginalId)
                            : null;
            if (serviceTargetRoute != null
                    && serviceTargetRoute
                            .getSupportedRoutingTypes()
                            .contains(MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION)) {
                if (!TextUtils.equals(
                        transferInitiatorPackageName, MediaRouter2.PACKAGE_NAME_SYSTEM)) {
                    notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_REJECTED);
                    return;
                }
                var pendingCreationCallback =
                        new PrivilegedRoutingSessionCallbackImpl(
                                targetProviderProxyId,
                                requestId,
                                transferInitiatorPackageName,
                                MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION);
                requestCreatePrivilegedRoutingSession(
                        targetProviderProxyRecord,
                        requestId,
                        /* clientUserHandle= */ transferInitiatorUserHandle,
                        /* packageName= */ transferInitiatorPackageName,
                        /* originalRouteId= */ routeOriginalId,
                        /* routingType= */ MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION,
                        transferReason,
                        /* callback= */ pendingCreationCallback);
                return;
            }
        }
        super.requestCreateSession(
                requestId,
                packageName,
                routeOriginalId,
                sessionHints,
                transferReason,
                transferInitiatorUserHandle,
                transferInitiatorPackageName);
    }

    @SuppressLint("MissingPermission") // We are running within the system_server.
    @Override
    public void transferToRoute(
            long requestId,
            @NonNull UserHandle clientUserHandle,
            @NonNull String clientPackageName,
            String sessionOriginalId,
            String routeOriginalId,
            int transferReason) {
        synchronized (mLock) {
            var targetProviderProxyId = mOriginalRouteIdToProviderId.get(routeOriginalId);
            var targetProviderProxyRecord = mProxyRecords.get(targetProviderProxyId);
            // Holds the target route, if it's managed by a provider service. Holds null otherwise.
            var serviceTargetRoute =
                    targetProviderProxyRecord != null
                            ? targetProviderProxyRecord.getRouteByOriginalId(routeOriginalId)
                            : null;
            var existingSessionRecord = mPackageNameToSessionRecord.get(clientPackageName);
            if (existingSessionRecord != null) {
                var existingSession = existingSessionRecord.mSourceSessionInfo;
                if (targetProviderProxyId != null
                        && TextUtils.equals(
                                targetProviderProxyId, existingSession.getProviderId())) {
                    // The currently selected route and target route both belong to the same
                    // provider. We tell the provider to handle the transfer.
                    if (serviceTargetRoute == null) {
                        notifyRequestFailed(
                                requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                    } else {
                        targetProviderProxyRecord.mProxy.transferToRoute(
                                requestId,
                                clientUserHandle,
                                clientPackageName,
                                existingSession.getOriginalId(),
                                targetProviderProxyRecord.mNewOriginalIdToSourceOriginalIdMap.get(
                                        routeOriginalId),
                                transferReason);
                    }
                    return;
                } else {
                    // The target route is handled by a provider other than the target one. We need
                    // to release the existing session.
                    var currentProxyRecord = getProxyRecord(existingSessionRecord);
                    if (currentProxyRecord != null) {
                        currentProxyRecord.mProxy.releaseSession(
                                requestId,
                                existingSession.getOriginalId(),
                                /* retainFocus= */ true);
                        removePrivilegedSessionRecord(existingSessionRecord);
                    }
                }
            }

            if (serviceTargetRoute != null) {
                Set<Integer> routingTypes = serviceTargetRoute.getSupportedRoutingTypes();
                // Routes generated by this provider support exactly one routing type.
                int routingType =
                        routingTypes.isEmpty()
                                ? ROUTING_TYPE_OTHER
                                : routingTypes.iterator().next();
                if (TRANSFERABLE_ROUTING_TYPES.contains(routingType)) {
                    if (!checkClientImportance(
                            requestId, clientPackageName, clientUserHandle, "transfer")) {
                        return;
                    }
                    var pendingCreationCallback =
                            new PrivilegedRoutingSessionCallbackImpl(
                                    targetProviderProxyId,
                                    requestId,
                                    clientPackageName,
                                    routingType);
                    requestCreatePrivilegedRoutingSession(
                            targetProviderProxyRecord,
                            requestId,
                            clientUserHandle,
                            clientPackageName,
                            routeOriginalId,
                            routingType,
                            transferReason,
                            pendingCreationCallback);
                } else {
                    notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_REJECTED);
                }
            } else {
                // The target route is not provided by any of the services. Assume it's a system
                // provided route.
                super.transferToRoute(
                        requestId,
                        clientUserHandle,
                        clientPackageName,
                        sessionOriginalId,
                        routeOriginalId,
                        transferReason);
            }
        }
    }

    @Nullable
    @Override
    public RoutingSessionInfo getSessionForPackage(String packageName) {
        synchronized (mLock) {
            var systemSession = super.getSessionForPackage(packageName);
            if (systemSession == null) {
                return null;
            }
            var overridingSession = mPackageNameToSessionRecord.get(packageName);
            if (overridingSession != null) {
                var builder =
                        new RoutingSessionInfo.Builder(overridingSession.mTranslatedSessionInfo)
                                .setClientPackageName(packageName)
                                .setProviderId(mUniqueId)
                                .setSystemSession(true);
                for (var systemRoute : mLastSystemProviderInfo.getRoutes()) {
                    builder.addTransferableRoute(systemRoute.getOriginalId());
                }
                return builder.build();
            } else {
                return systemSession;
            }
        }
    }

    @Override
    public void setRouteVolume(long requestId, String routeOriginalId, int volume) {
        synchronized (mLock) {
            var targetProviderProxyId = mOriginalRouteIdToProviderId.get(routeOriginalId);
            var targetProviderProxyRecord = mProxyRecords.get(targetProviderProxyId);
            // Holds the target route, if it's managed by a provider service. Holds null otherwise.
            if (targetProviderProxyRecord != null) {
                var serviceTargetRoute =
                        targetProviderProxyRecord.mNewOriginalIdToSourceOriginalIdMap.get(
                                routeOriginalId);
                if (serviceTargetRoute != null) {
                    targetProviderProxyRecord.mProxy.setRouteVolume(
                            requestId, serviceTargetRoute, volume);
                } else {
                    notifyRequestFailed(
                            requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                }
            }
        }
        super.setRouteVolume(requestId, routeOriginalId, volume);
    }

    @Override
    public void setSessionVolume(long requestId, String sessionOriginalId, int volume) {
        if (SYSTEM_SESSION_ID.equals(sessionOriginalId)) {
            super.setSessionVolume(requestId, sessionOriginalId, volume);
            return;
        }
        synchronized (mLock) {
            var sessionRecord = mSessionOriginalIdToSessionRecord.get(sessionOriginalId);
            var proxyRecord = sessionRecord != null ? getProxyRecord(sessionRecord) : null;
            if (proxyRecord != null) {
                proxyRecord.mProxy.setSessionVolume(
                        requestId, sessionRecord.getServiceSessionId(), volume);
                return;
            }
        }
        notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
    }

    @Override
    public void selectRoute(
            long requestId,
            @NonNull UserHandle clientUserHandle,
            @Nullable String clientPackageName,
            String sessionOriginalId,
            String routeId) {
        synchronized (mLock) {
            if (!SYSTEM_SESSION_ID.equals(sessionOriginalId)) {
                var sessionRecord = mSessionOriginalIdToSessionRecord.get(sessionOriginalId);
                var proxyRecord = sessionRecord != null ? getProxyRecord(sessionRecord) : null;
                if (proxyRecord != null) {
                    if (!sessionRecord
                            .mTranslatedSessionInfo
                            .getSelectableRoutes()
                            .contains(routeId)) {
                        notifyRequestFailed(
                                requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                        return;
                    }
                    var targetSourceRouteId =
                            proxyRecord.mNewOriginalIdToSourceOriginalIdMap.get(routeId);
                    if (targetSourceRouteId != null) {
                        proxyRecord.mProxy.selectRoute(
                                requestId,
                                clientUserHandle,
                                clientPackageName,
                                sessionRecord.getServiceSessionId(),
                                targetSourceRouteId);
                    }
                    return;
                }
                notifyRequestFailed(
                        requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                return;
            }

            String targetProviderProxyId = mOriginalRouteIdToProviderId.get(routeId);
            ProviderProxyRecord targetProviderProxyRecord =
                    mProxyRecords.get(targetProviderProxyId);
            MediaRoute2Info serviceTargetRoute =
                    targetProviderProxyRecord != null
                            ? targetProviderProxyRecord.getRouteByOriginalId(routeId)
                            : null;
            if (serviceTargetRoute != null) {
                Set<Integer> routingTypes = serviceTargetRoute.getSupportedRoutingTypes();
                // Routes generated by this provider support exactly one routing type.
                int routingType =
                        routingTypes.isEmpty()
                                ? ROUTING_TYPE_OTHER
                                : routingTypes.iterator().next();
                if (SELECTABLE_ROUTING_TYPES.contains(routingType)) {
                    if (clientPackageName == null) {
                        notifyRequestFailed(
                                requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                        return;
                    }
                    if (!checkClientImportance(
                            requestId, clientPackageName, clientUserHandle, "select")) {
                        return;
                    }
                    var pendingCreationCallback =
                            new PrivilegedRoutingSessionCallbackImpl(
                                    targetProviderProxyId,
                                    requestId,
                                    clientPackageName,
                                    routingType);
                    // Privileged routing control is only supported on proxy routers.
                    requestCreatePrivilegedRoutingSession(
                            targetProviderProxyRecord,
                            requestId,
                            clientUserHandle,
                            clientPackageName,
                            routeId,
                            routingType,
                            RoutingSessionInfo.TRANSFER_REASON_SYSTEM_REQUEST,
                            pendingCreationCallback);
                    return;
                } else {
                    notifyRequestFailed(
                            requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
                    return;
                }
            }
            super.selectRoute(
                    requestId, clientUserHandle, clientPackageName, sessionOriginalId, routeId);
        }
    }

    @Override
    public void deselectRoute(long requestId, String sessionOriginalId, String routeId) {
        if (SYSTEM_SESSION_ID.equals(sessionOriginalId)) {
            super.deselectRoute(requestId, sessionOriginalId, routeId);
            return;
        }
        synchronized (mLock) {
            var sessionRecord = mSessionOriginalIdToSessionRecord.get(sessionOriginalId);
            var proxyRecord = sessionRecord != null ? getProxyRecord(sessionRecord) : null;
            if (proxyRecord != null) {
                var targetSourceRouteId =
                        proxyRecord.mNewOriginalIdToSourceOriginalIdMap.get(routeId);
                if (targetSourceRouteId != null) {
                    proxyRecord.mProxy.deselectRoute(
                            requestId, sessionRecord.getServiceSessionId(), targetSourceRouteId);
                }
                return;
            }
        }
        notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
    }

    @Override
    public void releaseSession(long requestId, String sessionOriginalId) {
        if (SYSTEM_SESSION_ID.equals(sessionOriginalId)) {
            super.releaseSession(requestId, sessionOriginalId);
            return;
        }
        synchronized (mLock) {
            if (TextUtils.equals(sessionOriginalId, mRecentRecipientOfVolumeKeyPressOriginalId)) {
                mHandler.removeCallbacks(mClearShouldShowVolumeUiFlagRunnable);
                mRecentRecipientOfVolumeKeyPressOriginalId = null;
            }
            var sessionRecord = mSessionOriginalIdToSessionRecord.get(sessionOriginalId);
            if (sessionRecord != null) {
                removePrivilegedSessionRecord(sessionRecord);
                var proxyRecord = getProxyRecord(sessionRecord);
                if (proxyRecord != null) {
                    // We don't attempt to retain focus because this is a session release, not a
                    // transfer. This happens, for example, when the user presses "stop casting" in
                    // the output switcher.
                    proxyRecord.mProxy.releaseSession(
                            requestId,
                            sessionRecord.getServiceSessionId(),
                            /* retainFocus= */ false);
                }
                updateSessionInfo();
                return;
            }
        }
        notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_REJECTED);
    }

    /**
     * Returns the uid that corresponds to the given name and user handle, or {@link
     * Process#INVALID_UID} if a uid couldn't be found.
     */
    @SuppressLint("MissingPermission")
    // We clear the calling identity before calling the package manager, and we are running on the
    // system_server.
    private int fetchUid(String clientPackageName, UserHandle clientUserHandle) {
        final long token = Binder.clearCallingIdentity();
        try {
            return mPackageManager.getApplicationInfoAsUser(
                            clientPackageName, /* flags= */ 0, clientUserHandle)
                    .uid;
        } catch (NameNotFoundException e) {
            return Process.INVALID_UID;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @SuppressLint("MissingPermission") // We are inside system_server.
    private boolean checkClientImportance(
            long requestId,
            String clientPackageName,
            UserHandle clientUserHandle,
            String actionName) {
        int uid = fetchUid(clientPackageName, clientUserHandle);
        int packageImportance =
                uid != Process.INVALID_UID
                        ? mActivityManager.getUidImportance(uid)
                        : RunningAppProcessInfo.IMPORTANCE_GONE;
        if (packageImportance > MINIMUM_IMPORTANCE_FOR_REROUTING) {
            String message =
                    TextUtils.formatSimple(
                            "Ignoring %s request for '%s' uid=%d due to package importance=%d",
                            actionName, clientPackageName, uid, packageImportance);
            Log.w(TAG, message);
            notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_REJECTED);
            return false;
        }
        return true;
    }

    @Override
    public void updateDiscoveryPreference(
            Set<String> activelyScanningPackages,
            RouteDiscoveryPreference discoveryPreference,
            Map<String, RouteDiscoveryPreference> perAppPreferences) {
        synchronized (mLock) {
            Set<Integer> requestedRoutingTypes =
                    discoveryPreference.getRoutingTypes().stream()
                            .filter(MediaRoute2Info::isPrivilegedRoutingType)
                            .collect(Collectors.toCollection(ArraySet::new));
            if (mRequestedRoutingTypes.equals(requestedRoutingTypes)) {
                return;
            }
            mRequestedRoutingTypes = requestedRoutingTypes;
            updateProviderInfo();
        }
        updateSessionInfo();
        notifyProviderStateChanged();
        notifyGlobalSessionInfoUpdated();
    }

    @Override
    protected void onSystemSessionInfoUpdated() {
        updateSessionInfo();
    }

    @Override
    public void updateSystemMediaRoutesFromProxy(MediaRoute2ProviderServiceProxy serviceProxy) {
        var proxyRecord = createProviderProxyRecord(serviceProxy);
        synchronized (mLock) {
            if (proxyRecord == null) {
                mProxyRecords.remove(serviceProxy.mUniqueId);
            } else {
                mProxyRecords.put(serviceProxy.mUniqueId, proxyRecord);
            }
            updateProviderInfo();
        }
        updateSessionInfo();
        notifyProviderStateChanged();
        notifyGlobalSessionInfoUpdated();
    }

    @Override
    public void onSystemProviderRoutesChanged(MediaRoute2ProviderInfo providerInfo) {
        synchronized (mLock) {
            mLastSystemProviderInfo = providerInfo;
            updateProviderInfo();
        }
        updateSessionInfo();
        notifyGlobalSessionInfoUpdated();
    }

    /**
     * Cleans up any ongoing service-managed routing sessions for apps that fall below the {@link
     * #MINIMUM_IMPORTANCE_FOR_REROUTING importance threshold}.
     */
    private void onUidImportanceChanged(int uid, int importance) {
        if (importance <= MINIMUM_IMPORTANCE_FOR_REROUTING) {
            // We only care about packages that have dropped their importance below the threshold.
            return;
        }
        releaseSessionsForUid(uid);
    }

    /** Releases any sessions associated with the given uid. */
    private void releaseSessionsForUid(int uid) {
        var packageNamesForUid = mPackageManager.getPackagesForUid(uid);
        if (packageNamesForUid == null) {
            return;
        }
        synchronized (mLock) {
            for (String packageName : packageNamesForUid) {
                var sessionRecord = mPackageNameToSessionRecord.get(packageName);
                if (sessionRecord != null) {
                    mHandler.post(() -> releaseSession(REQUEST_ID_NONE, sessionRecord.mOriginalId));
                }
            }
        }
    }

    /**
     * Updates the {@link #mSessionInfos} by expanding the {@link SystemMediaRoute2Provider} session
     * with information from the {@link MediaRoute2ProviderService provider services}.
     */
    private void updateSessionInfo() {
        synchronized (mLock) {
            var systemSessionInfo = mSystemSessionInfo;
            if (systemSessionInfo == null) {
                // The system session info hasn't been initialized yet. Do nothing.
                return;
            }
            var builder = new RoutingSessionInfo.Builder(systemSessionInfo);
            // Keep @GuardedBy happy by not referencing the guarded by field in the lambda we pass
            // to the stream.
            var requestedRoutingTypes = mRequestedRoutingTypes;
            mProxyRecords.values().stream()
                    .flatMap(ProviderProxyRecord::getRoutesStream)
                    .forEach(
                            route -> {
                                var routingTypes = route.getSupportedRoutingTypes();
                                if (Collections.disjoint(routingTypes, requestedRoutingTypes)) {
                                    return;
                                }
                                if (!Collections.disjoint(
                                        routingTypes, TRANSFERABLE_ROUTING_TYPES)) {
                                    builder.addTransferableRoute(route.getOriginalId());
                                }
                                if (!Collections.disjoint(routingTypes, SELECTABLE_ROUTING_TYPES)) {
                                    builder.addSelectableRoute(route.getOriginalId());
                                }
                            });
            mSessionInfos.clear();
            mSessionInfos.add(builder.build());
            for (var sessionRecord : mSessionOriginalIdToSessionRecord.values()) {
                if (!sessionRecord.mIsGlobalSessionOverride()) {
                    mSessionInfos.add(sessionRecord.mTranslatedSessionInfo);
                }
            }
            for (var sessionRecords : mPackageNameToSessionRecord.values()) {
                mSessionInfos.add(sessionRecords.mTranslatedSessionInfo);
            }
        }
    }

    /**
     * Calls {@link #setProviderState} with new a provider info that includes all routes from the
     * system provider {@link SystemMediaRoute2Provider}, along with privileged routes from {@link
     * MediaRoute2ProviderService provider services}.
     *
     * <p>It also updates {@link #mOriginalRouteIdToProviderId} with the same routes.
     */
    @GuardedBy("mLock")
    private void updateProviderInfo() {
        MediaRoute2ProviderInfo.Builder builder =
                new MediaRoute2ProviderInfo.Builder(mLastSystemProviderInfo);
        mOriginalRouteIdToProviderId.clear();
        for (var proxyRecord : mProxyRecords.values()) {
            String proxyId = proxyRecord.mProxy.mUniqueId;
            Set<String> selectedRoutesSourceUniqueIds = new ArraySet<>();
            for (var sessionRecord : mSessionOriginalIdToSessionRecord.values()) {
                selectedRoutesSourceUniqueIds.addAll(
                        sessionRecord.mSourceSessionInfo.getSelectedRoutes());
            }
            for (MediaRoute2Info route : proxyRecord.getRoutesStream().toList()) {
                boolean hasExpectedRoutingTypes =
                        !Collections.disjoint(
                                mRequestedRoutingTypes, route.getSupportedRoutingTypes());
                String sourceOriginalId =
                        proxyRecord
                                .mNewOriginalIdToSourceOriginalIdMap()
                                .get(route.getOriginalId());
                String sourceUniqueId = MediaRouter2Utils.toUniqueId(proxyId, sourceOriginalId);
                if (hasExpectedRoutingTypes
                        || selectedRoutesSourceUniqueIds.contains(sourceUniqueId)) {
                    builder.addRoute(route);
                    mOriginalRouteIdToProviderId.put(route.getOriginalId(), proxyId);
                }
            }
        }
        setProviderState(builder.build());
    }

    @Override
    /* package */ void notifyGlobalSessionInfoUpdated() {
        if (!haveCallback()) {
            return;
        }

        RoutingSessionInfo sessionInfo;
        Set<String> packageNamesWithRoutingSessionOverrides;
        synchronized (mLock) {
            if (mSessionInfos.isEmpty()) {
                return;
            }
            packageNamesWithRoutingSessionOverrides = mPackageNameToSessionRecord.keySet();
            sessionInfo = mSessionInfos.getFirst();
        }

        notifySessionUpdated(
                this,
                sessionInfo,
                packageNamesWithRoutingSessionOverrides,
                /* shouldShowVolumeUi= */ false);
    }

    @Override
    public boolean maybeHandleVolumeKeyEventForSystemMediaSession(long requestId, int direction) {
        synchronized (mLock) {
            var sessionCount = mSessionOriginalIdToSessionRecord.size();
            if (mSessionOriginalIdToSessionRecord.size() != 1) {
                // There's either no system media sessions, or too many for us to decide for one.
                if (sessionCount > 1) {
                    Log.i(
                            TAG,
                            "Ignoring volume adjustment request due to multiple simultaneous"
                                + " sessions.");
                }
                return false;
            }
            var volumeAdjustmentTargetSessionRecord =
                    mSessionOriginalIdToSessionRecord.values().stream().findFirst().get();
            var proxyRecord = getProxyRecord(volumeAdjustmentTargetSessionRecord);
            if (proxyRecord == null) {
                Log.w(TAG, "Ignoring volume adjustment because proxy record is not present");
                return false;
            }
            Integer factor =
                    switch (direction) {
                        case AudioManager.ADJUST_RAISE -> 1;
                        case AudioManager.ADJUST_LOWER -> -1;
                        case AudioManager.ADJUST_SAME -> 0;
                        default -> null;
                    };
            if (factor == null) {
                Log.w(
                        TAG,
                        "Ignoring volume adjustment event due to unexpected direction: "
                                + direction);
                return false;
            }
            var currentSessionInfo = volumeAdjustmentTargetSessionRecord.mSourceSessionInfo;
            if (currentSessionInfo.getVolumeHandling() == PLAYBACK_VOLUME_FIXED) {
                Log.w(TAG, "Ignoring volume adjustment event due to fixed session volume");
                return false;
            }
            int volumeStep = Math.round(VOLUME_KEY_PRESS_STEP * currentSessionInfo.getVolumeMax());
            volumeStep = Math.max(1, volumeStep) * factor;
            int oldVolume = currentSessionInfo.getVolume();
            int newVolume = oldVolume + volumeStep;
            newVolume = Math.clamp(newVolume, /* min= */ 0, currentSessionInfo.getVolumeMax());
            mHandler.removeCallbacks(mClearShouldShowVolumeUiFlagRunnable);
            mHandler.postDelayed(
                    mClearShouldShowVolumeUiFlagRunnable, SHOW_UI_FOR_VOLUME_CHANGE_TIMEOUT_MS);
            mRecentRecipientOfVolumeKeyPressOriginalId =
                    volumeAdjustmentTargetSessionRecord.mOriginalId;
            if (oldVolume != newVolume) {
                String logMessage =
                        TextUtils.formatSimple(
                                "Setting volume to %d/%d on system media session managed by '%s'",
                                newVolume,
                                currentSessionInfo.getVolumeMax(),
                                currentSessionInfo.getOwnerPackageName());
                Log.i(TAG, logMessage);
                proxyRecord.mProxy.setSessionVolume(
                        requestId,
                        volumeAdjustmentTargetSessionRecord.getServiceSessionId(),
                        newVolume);
            } else {
                String logMessage =
                        TextUtils.formatSimple(
                                "New volume from volume key press event matches current volume"
                                    + " %d/%d (%s). Dispatching volume event with no change to"
                                    + " display slider.",
                                newVolume,
                                currentSessionInfo.getVolumeMax(),
                                currentSessionInfo.getOwnerPackageName());
                Log.i(TAG, logMessage);
                onGlobalSessionOverrideUpdated(
                        volumeAdjustmentTargetSessionRecord.mTranslatedSessionInfo);
            }
            return true;
        }
    }

    private void clearShouldShowVolumeUiFlag() {
        synchronized (mLock) {
            mRecentRecipientOfVolumeKeyPressOriginalId = null;
        }
    }

    private void onGlobalSessionOverrideUpdated(RoutingSessionInfo sessionInfo) {
        // TODO: b/362507305 - Consider adding routes from other provider services. This is not a
        // trivial change because a provider1-route to provider2-route transfer has seemingly two
        // possible approachies. Either we first release the current session and then create the new
        // one, in which case the audio is briefly going to leak through the system route. On the
        // other hand, if we first create the provider2 session, then there will be a period during
        // which there will be two overlapping routing policies asking for the exact same media
        // stream.
        var builder = new RoutingSessionInfo.Builder(sessionInfo);
        MediaRoute2ProviderInfo providerInfo;
        boolean shouldShowVolumeUi;
        synchronized (mLock) {
            providerInfo = mLastSystemProviderInfo;
            shouldShowVolumeUi =
                    TextUtils.equals(
                            sessionInfo.getOriginalId(),
                            mRecentRecipientOfVolumeKeyPressOriginalId);
        }
        providerInfo.getRoutes().stream()
                .map(MediaRoute2Info::getOriginalId)
                .forEach(builder::addTransferableRoute);
        notifySessionUpdated(
                /* provider= */ this,
                builder.build(),
                /* packageNamesWithRoutingSessionOverrides= */ Set.of(),
                shouldShowVolumeUi);
    }

    /**
     * Equivalent to {@link #asUniqueSystemId}, except it takes a unique id instead of an original
     * id.
     */
    private String uniqueIdAsSystemRouteId(String providerId, String uniqueRouteId) {
        String originalId = MediaRouter2Utils.getOriginalId(uniqueRouteId);
        synchronized (mLock) {
            ProviderProxyRecord proxyRecord = mProxyRecords.get(providerId);
            if (proxyRecord != null) {
                for (Map.Entry<String, String> entry :
                        proxyRecord.mNewOriginalIdToSourceOriginalIdMap.entrySet()) {
                    if (entry.getValue().equals(originalId)) {
                        return entry.getKey();
                    }
                }
            }
        }
        return asUniqueSystemId(providerId, originalId);
    }

    /**
     * Returns a unique {@link MediaRoute2Info#getOriginalId() original id} for this provider to
     * publish system media routes and sessions from {@link MediaRoute2ProviderService provider
     * services}.
     *
     * <p>This provider will publish system media routes as part of the system routing session.
     * However, said routes may also support {@link MediaRoute2Info#ROUTING_TYPE_REMOTE remote
     * routing}, meaning we cannot use the same id, or there would be an id collision. As a result,
     * we derive a {@link MediaRoute2Info#getOriginalId original id} that is unique among all
     * original route ids used by this provider.
     */
    private static String asUniqueSystemId(String providerId, String originalId) {
        return UNIQUE_SYSTEM_ID_PREFIX
                + UNIQUE_SYSTEM_ID_SEPARATOR
                + providerId
                + UNIQUE_SYSTEM_ID_SEPARATOR
                + originalId;
    }

    /**
     * Returns a new {@link ProviderProxyRecord}, or null if the given {@code serviceProxy} doesn't
     * have an associated {@link MediaRoute2ProviderInfo}.
     *
     * <p>This method creates a new route object per routing type supported by a given privileged
     * route. This enables this provider to know the routing type to use when there's an incoming
     * request for a routing operation (session creation, transfer, selection), without having the
     * transfer initiator specify the routing type for the session as a separate parameter. For
     * example, let's imagine a privileged provider publishes a route with supported routing types
     * {@link MediaRoute2Info#ROUTING_TYPE_AUDIO_PROJECTION}, {@link
     * MediaRoute2Info#ROUTING_TYPE_REMOTE}, and {@link
     * MediaRoute2Info#ROUTING_TYPE_DISPLAY_MIRRORING}. This provider will create two corresponding
     * system routes, one for {@link MediaRoute2Info#ROUTING_TYPE_AUDIO_PROJECTION} and one for
     * {@link MediaRoute2Info#ROUTING_TYPE_DISPLAY_MIRRORING} ({@link
     * MediaRoute2Info#ROUTING_TYPE_REMOTE} is ignored, as it's not a privileged routing type). That
     * way, this provider can derive the routing type experience to start based on the single
     * supported routing type of the requested system route.
     */
    @Nullable
    private ProviderProxyRecord createProviderProxyRecord(
            MediaRoute2ProviderServiceProxy serviceProxy) {
        MediaRoute2ProviderInfo providerInfo = serviceProxy.getProviderInfo();
        if (providerInfo == null) {
            return null;
        }
        Map<String, MediaRoute2Info> routesMap = new ArrayMap<>();
        Map<String, String> idMap = new ArrayMap<>();
        for (MediaRoute2Info sourceRoute : providerInfo.getRoutes()) {
            if (!sourceRoute.supportsPrivilegedRoutingTypes()) {
                continue;
            }

            for (int routingType : sourceRoute.getSupportedRoutingTypes()) {
                if (!MediaRoute2Info.isPrivilegedRoutingType(routingType)) {
                    continue;
                }

                String id =
                        asUniqueSystemId(
                                providerInfo.getUniqueId(),
                                sourceRoute.getOriginalId() + ":" + routingType);
                // Note we clear the extras in the source route. Extras are typically used by
                // remote routes to include protocol-specific information for apps, and are not
                // relevant in privileged routes whose clients are privileged components such as
                // system ui. By clearing extras we save binder space when sending routes across
                // processes.
                var newRouteBuilder =
                        new MediaRoute2Info.Builder(id, sourceRoute)
                                .setType(routingType)
                                .setSupportedRoutingTypes(Set.of(routingType))
                                .setSystemRoute(true)
                                .setExtras(null)
                                .setRequiresTargetApplication(
                                        routingType == ROUTING_TYPE_APP_PROJECTION);

                if (routingType == ROUTING_TYPE_AUDIO_PROJECTION) {
                    newRouteBuilder.addFeature(FEATURE_LIVE_AUDIO);
                } else if (routingType == ROUTING_TYPE_DISPLAY_MIRRORING
                        || routingType == ROUTING_TYPE_DISPLAY_EXTENSION
                        || routingType == ROUTING_TYPE_APP_PROJECTION) {
                    newRouteBuilder.addFeature(FEATURE_LIVE_VIDEO);
                } else if (routingType == ROUTING_TYPE_DISPLAY_MIRRORING_AND_AUDIO_PROJECTION) {
                    newRouteBuilder.addFeature(FEATURE_LIVE_AUDIO);
                    newRouteBuilder.addFeature(FEATURE_LIVE_VIDEO);
                } else {
                    Log.e(
                            TAG,
                            "Unexpected routing type: "
                                    + MediaRoute2Info.getRoutingTypeString(routingType));
                }
                routesMap.put(id, newRouteBuilder.build());
                idMap.put(id, sourceRoute.getOriginalId());
            }
        }
        return new ProviderProxyRecord(
                serviceProxy,
                Collections.unmodifiableMap(routesMap),
                Collections.unmodifiableMap(idMap));
    }

    /**
     * Requests the creation of a system media routing session.
     *
     * @param requestId The request id.
     * @param uid The uid of the package whose media to route, or {@link Process#INVALID_UID} if not
     *     applicable.
     * @param packageName The name of the package whose media to route.
     * @param originalRouteId The {@link MediaRoute2Info#getOriginalId() original route id} of the
     *     route that should be initially selected.
     * @param callback A {@link PrivilegedRoutingSessionCallback} for events.
     */
    private void requestCreatePrivilegedRoutingSession(
            ProviderProxyRecord providerProxyRecord,
            long requestId,
            @NonNull UserHandle clientUserHandle,
            @NonNull String packageName,
            @NonNull String originalRouteId,
            @MediaRoute2Info.RoutingType int routingType,
            @RoutingSessionInfo.TransferReason int transferReason,
            @NonNull PrivilegedRoutingSessionCallback callback) {
        var targetRouteId =
                providerProxyRecord.mNewOriginalIdToSourceOriginalIdMap.get(originalRouteId);
        if (targetRouteId == null) {
            Log.w(
                    TAG,
                    "Failed system media session creation due to lack of mapping for id: "
                            + originalRouteId);
            callback.onRequestFailed(
                    requestId, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE);
        } else {
            providerProxyRecord.mProxy.requestCreatePrivilegedRoutingSession(
                    requestId,
                    packageName,
                    targetRouteId,
                    /* sessionHints= */ null,
                    transferReason,
                    clientUserHandle,
                    packageName,
                    routingType,
                    callback);
        }
    }

    @GuardedBy("mLock")
    @Nullable
    private ProviderProxyRecord getProxyRecord(PrivilegedRoutingSessionRecord record) {
        ProviderProxyRecord provider = mProxyRecords.get(record.mProviderId);
        if (provider == null) {
            // Unexpected condition where the proxy is no longer available while there's an
            // ongoing session. Could happen due to a crash in the provider process.
            removePrivilegedSessionRecord(record);
        }
        return provider;
    }

    @GuardedBy("mLock")
    private void removePrivilegedSessionRecord(PrivilegedRoutingSessionRecord record) {
        mSessionOriginalIdToSessionRecord.remove(record.mOriginalId);
        mPackageNameToSessionRecord.remove(
                record.mSourceSessionInfo.getClientPackageName(), record);
    }

    private RoutingSessionInfo asSystemProviderSessionOnHandler(
            String originalId, RoutingSessionInfo session, boolean isGlobalSessionOverride) {
        var builder =
                new RoutingSessionInfo.Builder(session, originalId)
                        .setProviderId(mUniqueId)
                        .setSystemSession(isGlobalSessionOverride)
                        .clearSelectedRoutes()
                        .clearSelectableRoutes()
                        .clearDeselectableRoutes()
                        .clearTransferableRoutes()
                        .setReleaseType(RELEASE_TYPE_CASTING);
        session.getSelectedRoutes().stream()
                .map(it -> uniqueIdAsSystemRouteId(session.getProviderId(), it))
                .forEach(builder::addSelectedRoute);
        session.getSelectableRoutes().stream()
                .map(it -> uniqueIdAsSystemRouteId(session.getProviderId(), it))
                .forEach(builder::addSelectableRoute);
        session.getDeselectableRoutes().stream()
                .map(it -> uniqueIdAsSystemRouteId(session.getProviderId(), it))
                .forEach(builder::addDeselectableRoute);
        session.getTransferableRoutes().stream()
                .map(it -> uniqueIdAsSystemRouteId(session.getProviderId(), it))
                .forEach(builder::addTransferableRoute);
        return builder.build();
    }

    private PrivilegedRoutingSessionRecord onSessionUpdateOnHandler(
            @Nullable PrivilegedRoutingSessionRecord sessionRecord,
            String providerId,
            String clientPackageName,
            long requestId,
            RoutingSessionInfo sessionInfo,
            int routingType) {
        boolean isNewSession = sessionRecord == null;
        String originalId =
                isNewSession
                        ? asUniqueSystemId(sessionInfo.getProviderId(), sessionInfo.getOriginalId())
                        : sessionRecord.mOriginalId;
        boolean isGlobalSessionOverride =
                routingType != MediaRoute2Info.ROUTING_TYPE_DISPLAY_EXTENSION;
        RoutingSessionInfo translatedSessionInfo =
                asSystemProviderSessionOnHandler(originalId, sessionInfo, isGlobalSessionOverride);
        PrivilegedRoutingSessionRecord newRecord =
                new PrivilegedRoutingSessionRecord(
                        providerId,
                        originalId,
                        sessionInfo,
                        translatedSessionInfo,
                        isGlobalSessionOverride);
        synchronized (mLock) {
            mSessionOriginalIdToSessionRecord.put(originalId, newRecord);
            if (newRecord.mIsGlobalSessionOverride()) {
                mPackageNameToSessionRecord.put(clientPackageName, newRecord);
            }
        }
        updateSessionInfo();
        if (newRecord.mIsGlobalSessionOverride()) {
            onGlobalSessionOverrideUpdated(translatedSessionInfo);
        } else {
            if (isNewSession) {
                notifySessionCreated(requestId, translatedSessionInfo);
            } else {
                notifySessionUpdated(this, translatedSessionInfo, Set.of(), false);
            }
        }
        return newRecord;
    }


    private void onSessionRecordReleasedOnHandler(PrivilegedRoutingSessionRecord record) {
        synchronized (mLock) {
            removePrivilegedSessionRecord(record);
        }
        updateSessionInfo();
        notifyGlobalSessionInfoUpdated();
        notifySessionReleased(record.mTranslatedSessionInfo);
    }

    /**
     * Holds information about {@link MediaRoute2ProviderService provider services} registered in
     * the system.
     *
     * @param mProxy The corresponding {@link MediaRoute2ProviderServiceProxy}.
     * @param mSystemMediaRoutes The last snapshot of routes from the service that support
     *     privileged routing, as defined by {@link
     *     MediaRoute2Info#supportsPrivilegedRoutingTypes()}.
     * @param mNewOriginalIdToSourceOriginalIdMap Maps the {@link #mSystemMediaRoutes} ids to the
     *     original ids of corresponding {@link MediaRoute2ProviderService service} route.
     */
    private record ProviderProxyRecord(
            MediaRoute2ProviderServiceProxy mProxy,
            Map<String, MediaRoute2Info> mSystemMediaRoutes,
            Map<String, String> mNewOriginalIdToSourceOriginalIdMap) {

        /** Returns a stream representation of the {@link #mSystemMediaRoutes}. */
        public Stream<MediaRoute2Info> getRoutesStream() {
            return mSystemMediaRoutes.values().stream();
        }

        @Nullable
        public MediaRoute2Info getRouteByOriginalId(String routeOriginalId) {
            return mSystemMediaRoutes.get(routeOriginalId);
        }
    }

    private class PrivilegedRoutingSessionCallbackImpl implements PrivilegedRoutingSessionCallback {

        private final String mProviderId;
        private final long mRequestId;
        private final String mClientPackageName;
        private final int mRoutingType;
        // Accessed only on mHandler.
        @Nullable private PrivilegedRoutingSessionRecord mSessionRecord;

        private PrivilegedRoutingSessionCallbackImpl(
                String providerId, long requestId, String clientPackageName, int routingType) {
            mProviderId = providerId;
            mRequestId = requestId;
            mClientPackageName = clientPackageName;
            mRoutingType = routingType;
        }

        @Override
        public void onSessionUpdate(@NonNull RoutingSessionInfo sessionInfo) {
            mHandler.post(
                    () ->
                            mSessionRecord =
                                    onSessionUpdateOnHandler(
                                            mSessionRecord,
                                            mProviderId,
                                            mClientPackageName,
                                            mRequestId,
                                            sessionInfo,
                                            mRoutingType));
        }

        @Override
        public void onRequestFailed(long requestId, @Reason int reason) {
            mHandler.post(() -> notifyRequestFailed(requestId, reason));
        }

        @Override
        public void onSessionReleased() {
            mHandler.post(
                    () -> {
                        if (mSessionRecord != null) {
                            onSessionRecordReleasedOnHandler(mSessionRecord);
                        } else {
                            throw new IllegalStateException();
                        }
                    });
        }
    }

    /**
     * Cache record of a privileged routing session.
     *
     * @param mProviderId the unique ID of the system route provider
     * @param mOriginalId the unique session ID as exposed to the system
     * @param mSourceSessionInfo the original session info from the proxy provider
     * @param mTranslatedSessionInfo the translated session info exposed to clients
     * @param mIsGlobalSessionOverride whether this session is a global session override. For
     *     example, a {@link MediaRoute2Info#ROUTING_TYPE_AUDIO_PROJECTION} session overrides the
     *     global system session (which may point to the built-in speakers).
     */
    private record PrivilegedRoutingSessionRecord(
            String mProviderId,
            String mOriginalId,
            @NonNull RoutingSessionInfo mSourceSessionInfo,
            @NonNull RoutingSessionInfo mTranslatedSessionInfo,
            boolean mIsGlobalSessionOverride) {

        /** Returns the session's original id, as published by the service. */
        public String getServiceSessionId() {
            return mSourceSessionInfo.getOriginalId();
        }
    }
}
