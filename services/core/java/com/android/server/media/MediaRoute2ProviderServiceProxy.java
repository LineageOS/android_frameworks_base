/*
 * Copyright 2019 The Android Open Source Project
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

import static android.Manifest.permission.MEDIA_CONTENT_CONTROL;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.media.MediaRoute2ProviderService.REQUEST_ID_NONE;

import static com.android.internal.util.function.pooled.PooledLambda.obtainMessage;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.media.IMediaRoute2ProviderService;
import android.media.IMediaRoute2ProviderServiceCallback;
import android.media.MediaRoute2Info;
import android.media.MediaRoute2ProviderInfo;
import android.media.MediaRoute2ProviderService;
import android.media.MediaRoute2ProviderService.Reason;
import android.media.RouteDiscoveryPreference;
import android.media.RoutingSessionInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IBinder.DeathRecipient;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Log;
import android.util.LongSparseArray;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.media.flags.Flags;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Maintains a connection to a particular {@link MediaRoute2ProviderService}. */
final class MediaRoute2ProviderServiceProxy extends MediaRoute2Provider {
    private static final String TAG = "MR2ProviderSvcProxy";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final Context mContext;
    private PackageManager mPackageManager;
    private final int mUserId;
    private final Handler mHandler;
    private final boolean mIsSelfScanOnlyProvider;
    private final boolean mSupportsPrivilegedRouting;
    private final ServiceConnection mServiceConnection = new ServiceConnectionImpl();

    // Connection state
    private boolean mRunning;
    private boolean mBound;
    private Connection mActiveConnection;
    private boolean mConnectionReady;

    private RouteDiscoveryPreference mLastDiscoveryPreference = null;
    private Map<String, RouteDiscoveryPreference> mLastPerAppPreferences = null;
    private boolean mLastDiscoveryPreferenceIncludesThisPackage = false;

    @GuardedBy("mLock")
    private final List<RoutingSessionInfo> mReleasingSessions = new ArrayList<>();

    // We keep pending requests for transfers and sessions creation separately because transfers
    // don't have an associated request id and session creations don't have a session id.
    @GuardedBy("mLock")
    private final LongSparseArray<SessionCreationOrTransferRequest>
            mRequestIdToSessionCreationRequest;

    @GuardedBy("mLock")
    private final Map<String, SessionCreationOrTransferRequest> mSessionOriginalIdToTransferRequest;

    /**
     * Holds {@link PrivilegedRoutingSessionCallback privileged session callbacks} for sessions that
     * have not yet been created, whose creation request has already been sent to the provider
     * service.
     *
     * <p>Mapped by request id, as passed to {@link #requestCreatePrivilegedRoutingSession}.
     *
     * <p>From this collection, a callback may be moved to {@link
     * #mSessionIdToPrivilegedSessionCallback}, if the session creation succeeds (after which a
     * session id is assigned), or removed altogether if the session creation {@link
     * #onRequestFailed fails}.
     */
    @GuardedBy("mLock")
    private final LongSparseArray<PrivilegedRoutingSessionCallback>
            mRequestIdToPrivilegedSessionCallback = new LongSparseArray<>();

    /**
     * Holds {@link PrivilegedRoutingSessionCallback privileged session callbacks} for ongoing
     * privileged routing sessions.
     *
     * <p>These callbacks are mapped by {@link RoutingSessionInfo#getOriginalId() original id} (not
     * {@link RoutingSessionInfo#getId() unique id}), and are used to report session changes to the
     * system provider.
     */
    @GuardedBy("mLock")
    private final Map<String, PrivilegedRoutingSessionCallback>
            mSessionIdToPrivilegedSessionCallback = new HashMap<>();

    MediaRoute2ProviderServiceProxy(
            @NonNull Context context,
            @NonNull Looper looper,
            @NonNull ComponentName componentName,
            boolean isSelfScanOnlyProvider,
            boolean supportsPrivilegedRouting,
            int userId) {
        super(componentName, /* isSystemRouteProvider= */ false);
        mContext = Objects.requireNonNull(context, "Context must not be null.");
        mPackageManager = mContext.getPackageManager();
        mRequestIdToSessionCreationRequest = new LongSparseArray<>();
        mSessionOriginalIdToTransferRequest = new HashMap<>();
        mIsSelfScanOnlyProvider = isSelfScanOnlyProvider;
        mSupportsPrivilegedRouting = supportsPrivilegedRouting;
        mUserId = userId;
        mHandler = new Handler(looper);
    }

    @Override
    public void requestCreateSession(
            long requestId,
            String packageName,
            String routeOriginalId,
            Bundle sessionHints,
            @RoutingSessionInfo.TransferReason int transferReason,
            @NonNull UserHandle transferInitiatorUserHandle,
            @NonNull String transferInitiatorPackageName) {
        if (mConnectionReady) {
            synchronized (mLock) {
                mRequestIdToSessionCreationRequest.put(
                        requestId,
                        new SessionCreationOrTransferRequest(
                                requestId,
                                routeOriginalId,
                                transferReason,
                                transferInitiatorUserHandle,
                                transferInitiatorPackageName));
            }
            mActiveConnection.requestCreateSession(
                    requestId,
                    packageName,
                    routeOriginalId,
                    MediaRoute2Info.ROUTING_TYPE_REMOTE,
                    sessionHints);
            updateBinding();
        }
    }

    /**
     * Requests the creation of a privileged routing session.
     *
     * @param requestId The ID of this request.
     * @param packageName The package name of the app to create a session for.
     * @param routeOriginalId The original ID of the route.
     * @param sessionHints The optional hints for session creation.
     * @param transferReason The reason for the routing transfer.
     * @param transferInitiatorUserHandle The user handle of the user initiating the transfer.
     * @param transferInitiatorPackageName The package name of the app initiating the transfer.
     * @param routingType The routing type of the session to create.
     * @param callback The callback to notify when the session state changes.
     */
    public void requestCreatePrivilegedRoutingSession(
            long requestId,
            @NonNull String packageName,
            @NonNull String routeOriginalId,
            @Nullable Bundle sessionHints,
            @RoutingSessionInfo.TransferReason int transferReason,
            @NonNull UserHandle transferInitiatorUserHandle,
            @NonNull String transferInitiatorPackageName,
            @MediaRoute2Info.RoutingType int routingType,
            @NonNull PrivilegedRoutingSessionCallback callback) {
        if (mConnectionReady) {
            synchronized (mLock) {
                mRequestIdToSessionCreationRequest.put(
                        requestId,
                        new SessionCreationOrTransferRequest(
                                requestId,
                                routeOriginalId,
                                transferReason,
                                transferInitiatorUserHandle,
                                transferInitiatorPackageName));
                mRequestIdToPrivilegedSessionCallback.put(requestId, callback);
            }
            mActiveConnection.requestCreateSession(
                    requestId, packageName, routeOriginalId, routingType, sessionHints);
            updateBinding();
        }
    }

    @Override
    public void releaseSession(long requestId, String sessionId) {
        this.releaseSession(requestId, sessionId, /* shouldRetainFocus= */ false);
    }

    public void releaseSession(long requestId, String sessionId, boolean shouldRetainFocus) {
        if (mConnectionReady) {
            synchronized (mLock) {
                mSessionOriginalIdToTransferRequest.remove(sessionId);
            }
            mActiveConnection.releaseSession(requestId, sessionId, shouldRetainFocus);
            updateBinding();
        }
    }

    @Override
    public void updateDiscoveryPreference(
            Set<String> activelyScanningPackages, RouteDiscoveryPreference discoveryPreference,
            Map<String, RouteDiscoveryPreference> perAppPreferences) {
        mLastDiscoveryPreference = discoveryPreference;
        mLastPerAppPreferences = perAppPreferences;
        mLastDiscoveryPreferenceIncludesThisPackage =
                activelyScanningPackages.contains(mComponentName.getPackageName());
        if (mConnectionReady) {
            mActiveConnection.updateDiscoveryPreference(discoveryPreference, perAppPreferences);
        }
        updateBinding();
    }

    @Override
    public void selectRoute(
            long requestId,
            @NonNull UserHandle clientUserHandle,
            @Nullable String clientPackageName,
            String sessionId,
            String routeId) {
        if (mConnectionReady) {
            mActiveConnection.selectRoute(requestId, sessionId, routeId);
        }
    }

    @Override
    public void deselectRoute(long requestId, String sessionId, String routeId) {
        if (mConnectionReady) {
            mActiveConnection.deselectRoute(requestId, sessionId, routeId);
        }
    }

    @Override
    public void transferToRoute(
            long requestId,
            @NonNull UserHandle transferInitiatorUserHandle,
            @NonNull String transferInitiatorPackageName,
            String sessionOriginalId,
            String routeOriginalId,
            @RoutingSessionInfo.TransferReason int transferReason) {
        if (mConnectionReady) {
            synchronized (mLock) {
                mSessionOriginalIdToTransferRequest.put(
                        sessionOriginalId,
                        new SessionCreationOrTransferRequest(
                                requestId,
                                routeOriginalId,
                                transferReason,
                                transferInitiatorUserHandle,
                                transferInitiatorPackageName));
            }
            mActiveConnection.transferToRoute(requestId, sessionOriginalId, routeOriginalId);
        }
    }

    @Override
    public void setRouteVolume(long requestId, String routeOriginalId, int volume) {
        if (mConnectionReady) {
            mActiveConnection.setRouteVolume(requestId, routeOriginalId, volume);
            updateBinding();
        }
    }

    @Override
    public void setSessionVolume(long requestId, String sessionOriginalId, int volume) {
        if (mConnectionReady) {
            mActiveConnection.setSessionVolume(requestId, sessionOriginalId, volume);
            updateBinding();
        }
    }

    @Override
    public void prepareReleaseSession(@NonNull String sessionUniqueId) {
        synchronized (mLock) {
            for (RoutingSessionInfo session : mSessionInfos) {
                if (TextUtils.equals(session.getId(), sessionUniqueId)) {
                    mSessionInfos.remove(session);
                    mReleasingSessions.add(session);
                    break;
                }
            }
        }
    }

    public boolean hasComponentName(String packageName, String className) {
        return mComponentName.getPackageName().equals(packageName)
                && mComponentName.getClassName().equals(className);
    }

    public void start(boolean rebindIfDisconnected) {
        if (!mRunning) {
            if (DEBUG) {
                Slog.d(TAG, this + ": Starting");
            }
            mRunning = true;
        }
        if (rebindIfDisconnected && mActiveConnection == null && shouldBind()) {
            unbind();
            bind();
        }
    }

    public void stop() {
        if (mRunning) {
            if (DEBUG) {
                Slog.d(TAG, this + ": Stopping");
            }
            mRunning = false;
            updateBinding();
        }
    }

    private void updateBinding() {
        if (shouldBind()) {
            bind();
        } else {
            unbind();
        }
    }

    /**
     * Returns true if we should bind to the corresponding provider.
     *
     * <p>The reasons to bind are:
     *
     * <ul>
     *   <li>There's an active scan and this provider supports privileged routing.
     *   <li>There's an active routing session against this provider.
     *   <li>There's a non-empty {@link RouteDiscoveryPreference#getPreferredFeatures()} that's
     *       relevant to this provider (that is, this provider is public, or the app that owns this
     *       provider is one of the apps populating the active discovery preference).
     * </ul>
     */
    private boolean shouldBind() {
        if (!mRunning) {
            return false;
        }
        // We also bind if this provider supports privileged routing, because even if an app
        // doesn't have any registered discovery preference, we should still be able to route their
        // privileged media.
        boolean bindDueToPrivilegedRoutingSupport =
                mLastDiscoveryPreference != null
                        && mLastDiscoveryPreference.shouldPerformActiveScan()
                        && mSupportsPrivilegedRouting;
        boolean bindDueToOngoingPrivilegedRoutingSessions = false;
        if (Flags.enableMirroringInMediaRouter2()) {
            synchronized (mLock) {
                bindDueToOngoingPrivilegedRoutingSessions =
                        !mSessionIdToPrivilegedSessionCallback.isEmpty()
                                || mRequestIdToPrivilegedSessionCallback.size() > 0;
            }
        }
        if (!getSessionInfos().isEmpty()
                || bindDueToOngoingPrivilegedRoutingSessions
                || bindDueToPrivilegedRoutingSupport) {
            return true;
        }
        boolean anAppIsScanning =
                mLastDiscoveryPreference != null
                        && !mLastDiscoveryPreference.getPreferredFeatures().isEmpty();
        return anAppIsScanning
                && (mLastDiscoveryPreferenceIncludesThisPackage || !mIsSelfScanOnlyProvider);
    }

    private void bind() {
        if (!mBound) {
            if (DEBUG) {
                Slog.d(TAG, this + ": Binding");
            }

            Intent service = new Intent(MediaRoute2ProviderService.SERVICE_INTERFACE);
            service.setComponent(mComponentName);
            try {
                mBound =
                        mContext.bindServiceAsUser(
                                service,
                                mServiceConnection,
                                Context.BIND_AUTO_CREATE | Context.BIND_FOREGROUND_SERVICE,
                                new UserHandle(mUserId));
                if (!mBound && DEBUG) {
                    Slog.d(TAG, this + ": Bind failed");
                }
            } catch (SecurityException ex) {
                if (DEBUG) {
                    Slog.d(TAG, this + ": Bind failed", ex);
                }
            }
        }
    }

    private void unbind() {
        if (mBound) {
            if (DEBUG) {
                Slog.d(TAG, this + ": Unbinding");
            }

            mBound = false;
            disconnect();
            mContext.unbindService(mServiceConnection);
        }
    }

    private void onServiceConnectedInternal(IBinder service) {
        if (DEBUG) {
            Slog.d(TAG, this + ": Connected");
        }

        if (mBound) {
            disconnect();
            IMediaRoute2ProviderService serviceBinder =
                    IMediaRoute2ProviderService.Stub.asInterface(service);
            if (serviceBinder != null) {
                Connection connection = new Connection(serviceBinder);
                if (connection.register()) {
                    mActiveConnection = connection;
                } else {
                    if (DEBUG) {
                        Slog.d(TAG, this + ": Registration failed");
                    }
                }
            } else {
                Slog.e(TAG, this + ": Service returned invalid binder");
            }
        }
    }

    private void onServiceDisconnectedInternal() {
        if (DEBUG) {
            Slog.d(TAG, this + ": Service disconnected");
        }
        disconnect();
    }

    private void onBindingDiedInternal(ComponentName name) {
        unbind();
        Slog.w(
                TAG,
                TextUtils.formatSimple(
                        "Route provider service (%s) binding died, but we did not rebind.",
                        name.toString()));
    }

    private void onConnectionReady(Connection connection) {
        if (mActiveConnection == connection) {
            mConnectionReady = true;
            if (mLastDiscoveryPreference != null) {
                updateDiscoveryPreference(
                        mLastDiscoveryPreferenceIncludesThisPackage
                                ? Set.of(mComponentName.getPackageName())
                                : Set.of(),
                        mLastDiscoveryPreference,
                        mLastPerAppPreferences);
            }
        }
    }

    private void onConnectionDied(Connection connection) {
        if (mActiveConnection == connection) {
            if (DEBUG) {
                Slog.d(TAG, this + ": Service connection died");
            }
            disconnect();
        }
    }

    private void onProviderUpdated(Connection connection, MediaRoute2ProviderInfo providerInfo) {
        if (mActiveConnection != connection) {
            return;
        }
        if (DEBUG) {
            Slog.d(TAG, this + ": updated");
        }
        setAndNotifyProviderState(providerInfo);
    }

    private void onSessionCreated(Connection connection, long requestId,
            RoutingSessionInfo newSession) {
        if (mActiveConnection != connection) {
            return;
        }

        newSession = assignProviderIdForSession(newSession);
        String newSessionId = newSession.getId();

        PrivilegedRoutingSessionCallback privilegedCallback = null;
        synchronized (mLock) {
            newSession =
                    createSessionWithPopulatedTransferInitiationDataLocked(
                            requestId, /* oldSessionInfo= */ null, newSession);
            if (mSessionInfos.stream()
                    .anyMatch(session -> TextUtils.equals(session.getId(), newSessionId))
                    || mReleasingSessions.stream()
                    .anyMatch(session -> TextUtils.equals(session.getId(), newSessionId))) {
                Slog.w(TAG, "onSessionCreated: Duplicate session already exists. Ignoring.");
                return;
            }
            mSessionInfos.add(newSession);

            if (Flags.enableMirroringInMediaRouter2()) {
                privilegedCallback = mRequestIdToPrivilegedSessionCallback.get(requestId);
                if (privilegedCallback != null) {
                    mRequestIdToPrivilegedSessionCallback.remove(requestId);
                    mSessionIdToPrivilegedSessionCallback.put(
                            newSession.getOriginalId(), privilegedCallback);
                }
            }
        }
        if (privilegedCallback != null) {
            privilegedCallback.onSessionUpdate(newSession);
        } else {
            notifySessionCreated(requestId, newSession);
        }
    }

    @GuardedBy("mLock")
    private int findSessionByIdLocked(RoutingSessionInfo session) {
        for (int i = 0; i < mSessionInfos.size(); i++) {
            if (TextUtils.equals(mSessionInfos.get(i).getId(), session.getId())) {
                return i;
            }
        }
        return -1;
    }


    private void onSessionsUpdated(Connection connection, List<RoutingSessionInfo> sessions) {
        if (mActiveConnection != connection) {
            return;
        }

        int targetIndex = 0;
        synchronized (mLock) {
            for (RoutingSessionInfo session : sessions) {
                if (session == null) continue;
                session = assignProviderIdForSession(session);
                int sourceIndex = findSessionByIdLocked(session);
                if (sourceIndex < 0) {
                    mSessionInfos.add(targetIndex++, session);
                    dispatchSessionCreated(REQUEST_ID_NONE, session);
                } else if (sourceIndex < targetIndex) {
                    Slog.w(TAG, "Ignoring duplicate session ID: " + session.getId());
                } else {
                    RoutingSessionInfo oldSessionInfo = mSessionInfos.get(sourceIndex);
                    session =
                            createSessionWithPopulatedTransferInitiationDataLocked(
                                    REQUEST_ID_NONE, oldSessionInfo, session);
                    mSessionInfos.set(sourceIndex, session);
                    Collections.swap(mSessionInfos, sourceIndex, targetIndex++);
                    dispatchSessionUpdatedLocked(session);
                }
            }
            for (int i = mSessionInfos.size() - 1; i >= targetIndex; i--) {
                RoutingSessionInfo releasedSession = mSessionInfos.remove(i);
                mSessionOriginalIdToTransferRequest.remove(releasedSession.getId());
                dispatchSessionReleasedLocked(releasedSession);
            }
        }
    }

    /**
     * Returns a {@link RoutingSessionInfo} with transfer initiation data from the given {@code
     * oldSessionInfo}, and any pending transfer or session creation requests.
     */
    @GuardedBy("mLock")
    private RoutingSessionInfo createSessionWithPopulatedTransferInitiationDataLocked(
            long requestId,
            @Nullable RoutingSessionInfo oldSessionInfo,
            @NonNull RoutingSessionInfo newSessionInfo) {
        SessionCreationOrTransferRequest pendingRequest =
                oldSessionInfo != null
                        ? mSessionOriginalIdToTransferRequest.get(newSessionInfo.getOriginalId())
                        : mRequestIdToSessionCreationRequest.get(requestId);
        boolean pendingTargetRouteInSelectedRoutes =
                pendingRequest != null
                        && pendingRequest.isTargetRouteIdInRouteUniqueIdList(
                                newSessionInfo.getSelectedRoutes());
        boolean pendingTargetRouteInTransferableRoutes =
                pendingRequest != null
                        && pendingRequest.isTargetRouteIdInRouteUniqueIdList(
                                newSessionInfo.getTransferableRoutes());

        int transferReason;
        UserHandle transferInitiatorUserHandle;
        String transferInitiatorPackageName;
        if (pendingTargetRouteInSelectedRoutes) { // The pending request has been satisfied.
            transferReason = pendingRequest.mTransferReason;
            transferInitiatorUserHandle = pendingRequest.mTransferInitiatorUserHandle;
            transferInitiatorPackageName = pendingRequest.mTransferInitiatorPackageName;
        } else if (oldSessionInfo != null) {
            // No pending request, we copy the values from the old session object.
            transferReason = oldSessionInfo.getTransferReason();
            transferInitiatorUserHandle = oldSessionInfo.getTransferInitiatorUserHandle();
            transferInitiatorPackageName = oldSessionInfo.getTransferInitiatorPackageName();
        } else { // There's a new session with no associated creation request, we use defaults.
            transferReason = RoutingSessionInfo.TRANSFER_REASON_FALLBACK;
            transferInitiatorUserHandle = UserHandle.of(mUserId);
            transferInitiatorPackageName = newSessionInfo.getClientPackageName();
        }
        if (pendingTargetRouteInSelectedRoutes || !pendingTargetRouteInTransferableRoutes) {
            // The pending request has been satisfied, or the target route is no longer available.
            if (oldSessionInfo != null) {
                mSessionOriginalIdToTransferRequest.remove(newSessionInfo.getId());
            } else if (pendingRequest != null) {
                mRequestIdToSessionCreationRequest.remove(pendingRequest.mRequestId);
            }
        }
        return new RoutingSessionInfo.Builder(newSessionInfo)
                .setTransferInitiator(transferInitiatorUserHandle, transferInitiatorPackageName)
                .setTransferReason(transferReason)
                .build();
    }

    private void onSessionReleased(Connection connection, RoutingSessionInfo releasedSession) {
        if (mActiveConnection != connection) {
            return;
        }

        releasedSession = assignProviderIdForSession(releasedSession);

        boolean found = false;
        PrivilegedRoutingSessionCallback privilegedCallback;
        synchronized (mLock) {
            privilegedCallback =
                    mSessionIdToPrivilegedSessionCallback.remove(releasedSession.getOriginalId());
            mSessionOriginalIdToTransferRequest.remove(releasedSession.getId());
            for (RoutingSessionInfo session : mSessionInfos) {
                if (TextUtils.equals(session.getId(), releasedSession.getId())) {
                    mSessionInfos.remove(session);
                    found = true;
                    break;
                }
            }
            if (!found) {
                for (RoutingSessionInfo session : mReleasingSessions) {
                    if (TextUtils.equals(session.getId(), releasedSession.getId())) {
                        mReleasingSessions.remove(session);
                        return;
                    }
                }
            }
        }

        if (!found) {
            Slog.w(TAG, "onSessionReleased: Matching session info not found");
            return;
        }

        if (privilegedCallback != null) {
            privilegedCallback.onSessionReleased();
        } else {
            notifySessionReleased(releasedSession);
        }
        if (Flags.enableMirroringInMediaRouter2()) {
            // We unbind if no active sessions are left and no scanning requests are active.
            updateBinding();
        }
    }

    private void dispatchSessionCreated(long requestId, RoutingSessionInfo session) {
        mHandler.sendMessage(
                obtainMessage(this::notifySessionCreated, requestId, session));
    }

    @GuardedBy("mLock")
    private void dispatchSessionUpdatedLocked(RoutingSessionInfo session) {
        PrivilegedRoutingSessionCallback privilegedCallback =
                mSessionIdToPrivilegedSessionCallback.get(session.getOriginalId());
        if (privilegedCallback != null) {
            mHandler.post(() -> privilegedCallback.onSessionUpdate(session));
        } else {
            mHandler.sendMessage(
                    obtainMessage(
                            this::notifySessionUpdated,
                            this,
                            session,
                            /* packageNamesWithRoutingSessionOverrides= */ Set.of(),
                            /* shouldShowVolumeUi= */ false));
        }
    }

    @GuardedBy("mLock")
    private void dispatchSessionReleasedLocked(RoutingSessionInfo session) {
        PrivilegedRoutingSessionCallback privilegedCallback =
                mSessionIdToPrivilegedSessionCallback.remove(session.getOriginalId());
        if (privilegedCallback != null) {
            mHandler.post(
                    () -> {
                        privilegedCallback.onSessionReleased();
                        updateBinding();
                    });
        } else {
            mHandler.sendMessage(obtainMessage(this::notifySessionReleased, session));
        }
    }

    private RoutingSessionInfo assignProviderIdForSession(RoutingSessionInfo sessionInfo) {
        return new RoutingSessionInfo.Builder(sessionInfo)
                .setOwnerPackageName(mComponentName.getPackageName())
                .setProviderId(getUniqueId())
                .build();
    }

    private void onRequestFailed(Connection connection, long requestId, int reason) {
        synchronized (mLock) {
            mRequestIdToSessionCreationRequest.remove(requestId);
        }
        if (mActiveConnection != connection) {
            return;
        }

        if (requestId == REQUEST_ID_NONE) {
            Slog.w(TAG, "onRequestFailed: Ignoring requestId REQUEST_ID_NONE");
            return;
        }

        notifyRequestFailed(requestId, reason);
    }

    private void disconnect() {
        if (mActiveConnection != null) {
            mConnectionReady = false;
            mActiveConnection.dispose();
            mActiveConnection = null;
            setAndNotifyProviderState(null);
            synchronized (mLock) {
                for (RoutingSessionInfo sessionInfo : mSessionInfos) {
                    notifySessionReleased(sessionInfo);
                }
                mSessionInfos.clear();
                mReleasingSessions.clear();
                mRequestIdToSessionCreationRequest.clear();
                mSessionOriginalIdToTransferRequest.clear();
            }
        }
    }

    @Override
    protected String getDebugString() {
        int pendingSessionCreationCount;
        int pendingTransferCount;
        synchronized (mLock) {
            pendingSessionCreationCount = mRequestIdToSessionCreationRequest.size();
            pendingTransferCount = mSessionOriginalIdToTransferRequest.size();
        }
        return TextUtils.formatSimple(
                "ProviderServiceProxy - component: %s, bound: %b, connection (active:%b, ready:%b),"
                    + " privileged=%b, pending (session creations: %d, transfers: %d)",
                mComponentName.toString(),
                mBound,
                mActiveConnection != null,
                mConnectionReady,
                mSupportsPrivilegedRouting,
                pendingSessionCreationCount,
                pendingTransferCount);
    }

    /**
     * Callback for events related to privileged sessions.
     *
     * @see MediaRoute2Info#getSupportedRoutingTypes()
     */
    public interface PrivilegedRoutingSessionCallback {

        /**
         * Called when the corresponding session's {@link RoutingSessionInfo}, or upon the creation
         * of the given session info.
         */
        void onSessionUpdate(@NonNull RoutingSessionInfo sessionInfo);

        /** Called when the request with the given id fails for the given reason. */
        void onRequestFailed(long requestId, @Reason int reason);

        /** Called when the corresponding session is released. */
        void onSessionReleased();
    }

    // All methods in this class are called on the main thread.
    private final class ServiceConnectionImpl implements ServiceConnection {

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            mHandler.post(() -> onServiceConnectedInternal(service));
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mHandler.post(() -> onServiceDisconnectedInternal());
        }

        @Override
        public void onBindingDied(ComponentName name) {
            mHandler.post(() -> onBindingDiedInternal(name));
        }
    }

    private final class Connection implements DeathRecipient {
        private final IMediaRoute2ProviderService mService;
        private final ServiceCallbackStub mCallbackStub;

        Connection(IMediaRoute2ProviderService serviceBinder) {
            mService = serviceBinder;
            mCallbackStub = new ServiceCallbackStub(this, mSupportsPrivilegedRouting);
        }

        public boolean register() {
            try {
                mService.asBinder().linkToDeath(this, 0);
                mService.setCallback(mCallbackStub);
                mHandler.post(() -> onConnectionReady(Connection.this));
                return true;
            } catch (RemoteException ex) {
                Slog.e(
                        TAG,
                        "register: Failed to register proxy connection for "
                                + mComponentName
                                + ", cleaning up.",
                        ex);
                binderDied();
            }
            return false;
        }

        public void dispose() {
            mService.asBinder().unlinkToDeath(this, 0);
            mCallbackStub.dispose();
        }

        public void requestCreateSession(
                long requestId,
                String packageName,
                String routeId,
                int routingType,
                Bundle sessionHints) {
            try {
                mService.requestCreateSession(
                        requestId, packageName, routeId, routingType, sessionHints);
            } catch (RemoteException ex) {
                Slog.e(
                        TAG,
                        "requestCreateSession: Failed to deliver request (request id: "
                                + requestId
                                + ") for package: "
                                + packageName,
                        ex);
                // TODO: b/526584316 - Report operation failed to the calling app.
            }
        }

        public void releaseSession(long requestId, String sessionId, boolean shouldRetainFocus) {
            try {
                mService.releaseSession(requestId, sessionId, shouldRetainFocus);
            } catch (RemoteException ex) {
                Slog.e(TAG, "releaseSession: Failed to deliver request.", ex);
            }
        }

        public void updateDiscoveryPreference(RouteDiscoveryPreference discoveryPreference,
                Map<String, RouteDiscoveryPreference> perAppPreferences) {
            if (perAppPreferences == null
                    || mPackageManager.checkPermission(MEDIA_CONTENT_CONTROL,
                    mComponentName.getPackageName()) != PERMISSION_GRANTED) {
                perAppPreferences = Map.of();
            }
            try {
                mService.updateDiscoveryPreference(discoveryPreference, perAppPreferences);
            } catch (RemoteException ex) {
                Slog.e(TAG, "updateDiscoveryPreference: Failed to deliver request.", ex);
            }
        }

        public void selectRoute(long requestId, String sessionId, String routeId) {
            try {
                mService.selectRoute(requestId, sessionId, routeId);
            } catch (RemoteException ex) {
                Slog.e(TAG, "selectRoute: Failed to deliver request.", ex);
            }
        }

        public void deselectRoute(long requestId, String sessionId, String routeId) {
            try {
                mService.deselectRoute(requestId, sessionId, routeId);
            } catch (RemoteException ex) {
                Slog.e(TAG, "deselectRoute: Failed to deliver request.", ex);
            }
        }

        public void transferToRoute(long requestId, String sessionId, String routeId) {
            try {
                mService.transferToRoute(requestId, sessionId, routeId);
            } catch (RemoteException ex) {
                Slog.e(TAG, "transferToRoute: Failed to deliver request.", ex);
            }
        }

        public void setRouteVolume(long requestId, String routeId, int volume) {
            try {
                mService.setRouteVolume(requestId, routeId, volume);
            } catch (RemoteException ex) {
                Slog.e(TAG, "setRouteVolume: Failed to deliver request.", ex);
            }
        }

        public void setSessionVolume(long requestId, String sessionId, int volume) {
            try {
                mService.setSessionVolume(requestId, sessionId, volume);
            } catch (RemoteException ex) {
                Slog.e(TAG, "setSessionVolume: Failed to deliver request.", ex);
            }
        }

        @Override
        public void binderDied() {
            mHandler.post(() -> onConnectionDied(Connection.this));
        }

        void postProviderUpdated(MediaRoute2ProviderInfo providerInfo) {
            mHandler.post(() -> onProviderUpdated(Connection.this, providerInfo));
        }

        void postSessionCreated(long requestId, RoutingSessionInfo sessionInfo) {
            mHandler.post(() -> onSessionCreated(Connection.this, requestId, sessionInfo));
        }

        void postSessionsUpdated(List<RoutingSessionInfo> sessionInfo) {
            mHandler.post(() -> onSessionsUpdated(Connection.this, sessionInfo));
        }

        void postSessionReleased(RoutingSessionInfo sessionInfo) {
            mHandler.post(() -> onSessionReleased(Connection.this, sessionInfo));
        }

        void postRequestFailed(long requestId, int reason) {
            mHandler.post(() -> onRequestFailed(Connection.this, requestId, reason));
        }
    }

    private static final class ServiceCallbackStub extends
            IMediaRoute2ProviderServiceCallback.Stub {
        private final WeakReference<Connection> mConnectionRef;
        private final boolean mAllowPrivilegedMediaRoutes;

        ServiceCallbackStub(Connection connection, boolean allowPrivilegedMediaRoutes) {
            mConnectionRef = new WeakReference<>(connection);
            mAllowPrivilegedMediaRoutes = allowPrivilegedMediaRoutes;
        }

        public void dispose() {
            mConnectionRef.clear();
        }

        @Override
        public void notifyProviderUpdated(@NonNull MediaRoute2ProviderInfo providerInfo) {
            Objects.requireNonNull(providerInfo, "providerInfo must not be null");

            for (MediaRoute2Info route : providerInfo.getRoutes()) {
                if (route.isSystemRoute()) {
                    throw new SecurityException(
                            "Only the system is allowed to publish system routes. "
                                    + "Disallowed route: "
                                    + route);
                }

                if (route.getSuitabilityStatus()
                        == MediaRoute2Info.SUITABILITY_STATUS_NOT_SUITABLE_FOR_TRANSFER) {
                    throw new SecurityException(
                            "Only the system is allowed to set not suitable for transfer status. "
                                    + "Disallowed route: "
                                    + route);
                }

                if (route.isSystemRouteType()) {
                    throw new SecurityException(
                            "Only the system is allowed to publish routes with system route types. "
                                    + "Disallowed route: "
                                    + route);
                }

                if (route.supportsPrivilegedRoutingTypes() && !mAllowPrivilegedMediaRoutes) {
                    throw new SecurityException(
                            "This provider is not allowed to publish routes that support privileged"
                                    + " media routing. Disallowed route: "
                                    + route);
                }
            }

            Connection connection = mConnectionRef.get();
            if (connection != null) {
                connection.postProviderUpdated(providerInfo);
            }
        }

        private static boolean shouldDropSession(
                String methodName, @Nullable RoutingSessionInfo sessionInfo) {
            if (sessionInfo == null) {
                Slog.w(TAG, methodName + ": Ignoring null session");
                return true;
            }
            if (sessionInfo.isSystemSession()) {
                Slog.w(
                        TAG,
                        methodName
                                + ": Ignoring system session from provider service: "
                                + sessionInfo);
                return true;
            }
            return false;
        }

        @Override
        public void notifySessionCreated(long requestId, RoutingSessionInfo sessionInfo) {
            if (shouldDropSession("notifySessionCreated", sessionInfo)) {
                return;
            }
            Connection connection = mConnectionRef.get();
            if (connection != null) {
                connection.postSessionCreated(requestId, sessionInfo);
            }
        }

        @Override
        public void notifySessionsUpdated(List<RoutingSessionInfo> sessionInfos) {
            if (sessionInfos == null) {
                sessionInfos = List.of();
            }
            for (RoutingSessionInfo session : sessionInfos) {
                if (shouldDropSession("notifySessionsUpdated", session)) {
                    return;
                }
            }
            Connection connection = mConnectionRef.get();
            if (connection != null) {
                connection.postSessionsUpdated(sessionInfos);
            }
        }

        @Override
        public void notifySessionReleased(RoutingSessionInfo sessionInfo) {
            if (shouldDropSession("notifySessionReleased", sessionInfo)) {
                return;
            }
            Connection connection = mConnectionRef.get();
            if (connection != null) {
                connection.postSessionReleased(sessionInfo);
            }
        }

        @Override
        public void notifyRequestFailed(long requestId, int reason) {
            Connection connection = mConnectionRef.get();
            if (connection != null) {
                connection.postRequestFailed(requestId, reason);
            }
        }
    }
}
