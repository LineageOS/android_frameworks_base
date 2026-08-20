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

package com.android.server.audio;

import static android.media.AudioModeSession.ROUTING_RESULT_FAILED;
import static android.media.AudioModeSession.ROUTING_RESULT_PREEMPTED;
import static android.media.AudioModeSession.ROUTING_RESULT_SUCCESSFUL;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.content.AttributionSource;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.IAudioFocusDispatcher;
import android.media.audio.AudioModeSessionRequest;
import android.media.audio.DeviceIdentity;
import android.media.audio.IAudioModeSession;
import android.media.audio.IAudioModeSessionCallback;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.FunctionalUtils;
import com.android.server.utils.EventLogger;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Service-side implementation of the {@link android.media.AudioModeSession} interface. Tracks the
 * state of a single client's unified routing and mode session. All operations on this session apply
 * to state internally within this class, in a synchronous manner. However, the application of the
 * route/mode (when the session is in an unpaused state), is asynchronous, and results are reported
 * separately to the client.
 *
 * <p>Threading note: We are currently *above* the AudioService locks (i.e. we call into
 * AudioService synchronously, holding locks).
 */
public class AudioModeSession extends IAudioModeSession.Stub
        implements IBinder.DeathRecipient {
    private static final String TAG = "AudioSvc.ModeSession";

    private static final EventLogger sEventLogger =
            new EventLogger(50, "AudioModeSession events:", TAG);

    private static final AudioAttributes CALL_AUDIO_ATTRIBUTES =
            new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .build();

    private final String mShortId;
    private final Object mLock = new Object();
    private final IAudioModeSessionCallback mCallback;
    private final AttributionSource mAttributionSource;
    private final AttributionSource mClientAttribution;
    private final AudioService mAudioService;
    private final int[] mNoFocusModes;
    private final AudioDeviceBroker mDeviceBroker;
    private final Executor mExecutor;

    // Intentionally no-op; session focus is locked, so doesn't have to respond to loss
    private final IAudioFocusDispatcher mAudioFocusDispatcher =
            new IAudioFocusDispatcher.Stub() {
                @Override
                @RequiresNoPermission
                public void dispatchAudioFocusChange(int focusChange, String clientId) {}

                @Override
                @RequiresNoPermission
                public void dispatchFocusResultFromExtPolicy(int requestResult, String clientId) {}
            };

    private void logEvent(String msg) {
        sEventLogger.enqueue(
                new EventLogger.StringEvent("[" + mShortId + "] " + msg)
                        .printSlog(EventLogger.Event.ALOGD, TAG));
    }

    private void logEventW(String msg) {
        sEventLogger.enqueue(
                new EventLogger.StringEvent("[" + mShortId + "] " + msg)
                        .printSlog(EventLogger.Event.ALOGW, TAG));
    }

    private static String formatAttribution(@Nullable AttributionSource attr) {
        if (attr == null) {
            return "none";
        }
        return "uid=" + attr.getUid()
                + " pid=" + attr.getPid()
                + " pkg=" + attr.getPackageName()
                + (attr.getAttributionTag() != null ? " tag=" + attr.getAttributionTag() : "");
    }

    @VisibleForTesting
    public String getShortId() {
        return mShortId;
    }

    // Session State
    @GuardedBy("mLock")
    private int mMode;

    @GuardedBy("mLock")
    private boolean mIsDisplayActiveUseCase;

    @GuardedBy("mLock")
    private IAudioModeSession.Route mRequestedRoute;

    @GuardedBy("mLock")
    private boolean mIsClientPaused = false;

    @GuardedBy("mLock")
    private boolean mIsServerPaused = true;

    @GuardedBy("mLock")
    private boolean mIsClosed = false;

    @GuardedBy("mLock")
    private boolean mHasFocus = false;

    @GuardedBy("mLock")
    private List<IAudioModeSession.Route> mRoutes = new ArrayList<>();

    @GuardedBy("mLock")
    private List<IAudioModeSession.Route> mFilteredRoutes = new ArrayList<>();

    @GuardedBy("mLock")
    private int mCurrentRequestId = 42;

    @GuardedBy("mLock")
    private int mPendingRequestId = 0;

    @GuardedBy("mLock")
    private IAudioModeSession.Route mPendingRoute = null;

    @GuardedBy("mLock")
    private IAudioModeSession.Route mSelectedRoute = null;

    @GuardedBy("mLock")
    private IAudioModeSession.Route mSetCommRoute = null;

    /**
     * Called from broker when the available routes to route communication to changes (output
     * routes for now).
     */
    public void onAvailableRoutesChanged(List<IAudioModeSession.Route> availableRoutes) {
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            final List<IAudioModeSession.Route> oldRoutes = mFilteredRoutes;
            mRoutes = availableRoutes;
            mFilteredRoutes = getFilteredSessionRoutes(availableRoutes);
            if (Objects.equals(oldRoutes, mFilteredRoutes)) {
                return;
            }
            logEvent("onAvailableRoutesChanged: " + availableRoutes
                    + " (filtered: " + mFilteredRoutes + ")");

            final var routes = new ArrayList<>(mFilteredRoutes);
            dispatchRemote(() -> mCallback.onAvailableRoutesChanged(routes));
            if (!isLive()) {
                return;
            }
            // update routing
            if (mRequestedRoute != null) {
                boolean shouldPreempt = !mFilteredRoutes.contains(mRequestedRoute);
                if (!shouldPreempt) {
                    final IAudioModeSession.Route preferred =
                            mDeviceBroker.getPreferredCommunicationRoute();
                    final int requestedScore = getDeviceScore(mRequestedRoute, preferred);
                    for (IAudioModeSession.Route r : mFilteredRoutes) {
                        if (!oldRoutes.contains(r)) {
                            if (getDeviceScore(r, preferred) <= requestedScore) {
                                shouldPreempt = true;
                                break;
                            }
                        }
                    }
                }
                if (shouldPreempt) {
                    preemptClientRoute(null);
                }
            } else {
                updateDefaultRouting();
            }
        }
    }

    public static record SessionDeviceInfo(
            @NonNull AudioModeSession session,
            @Nullable IAudioModeSession.Route route,
            int requestId) {}

    public boolean initializeState(
            @Nullable IAudioModeSession.Route stableRoute,
            @NonNull List<IAudioModeSession.Route> availableRoutes) {
        synchronized (mLock) {
            if (mIsClosed) {
                return false;
            }
            mSetCommRoute = stableRoute;
            mRoutes = availableRoutes;
            mFilteredRoutes = getFilteredSessionRoutes(availableRoutes);
            logEvent("initializeState: stableRoute=" + stableRoute
                    + " availableRoutes=" + availableRoutes
                    + " (filtered: " + mFilteredRoutes + ")");
            updateAudioFocus();
            mAudioService.setModeForSession(mMode, mCallback.asBinder(), mAttributionSource);
            final var routes = new ArrayList<>(mFilteredRoutes);
            dispatchRemote(() -> mCallback.onAvailableRoutesChanged(routes));
            return true;
        }
    }

    public void onRequestFulfilled(
            int reqId, boolean success, @Nullable IAudioModeSession.Route appliedRoute) {
        synchronized (mLock) {
            if (reqId == mPendingRequestId) {
                mSetCommRoute = appliedRoute;
                final IAudioModeSession.Route pRoute = mPendingRoute;
                mPendingRoute = null;
                mPendingRequestId = 0;
                logEvent("onRequestFulfilled: reqId=" + reqId
                        + " success=" + success
                        + " appliedRoute=" + appliedRoute
                        + " (requestedRoute=" + pRoute + ")");
                dispatchRemote(
                        () ->
                                mCallback.onRoutingResult(
                                        reqId,
                                        pRoute,
                                        success
                                                ? ROUTING_RESULT_SUCCESSFUL
                                                : ROUTING_RESULT_FAILED));
                if (!success) {
                    IAudioModeSession.Route fallback = getFallbackRoute(pRoute);
                    if (fallback != null && !fallback.equals(pRoute)) {
                        preemptClientRoute(fallback);
                    }
                }
            } else {
                logEventW("onRequestFulfilled: ignored mismatch reqId=" + reqId
                        + " (pending=" + mPendingRequestId + ")"
                        + " success=" + success
                        + " appliedRoute=" + appliedRoute);
            }
        }
    }

    public @Nullable IAudioModeSession.Route getSetCommRoute() {
        synchronized (mLock) {
            return mSetCommRoute;
        }
    }

    public void onAudioServerDied() {
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            if (mPendingRequestId != 0) {
                final int pRequestId = mPendingRequestId;
                final IAudioModeSession.Route pRoute = mPendingRoute;
                mPendingRoute = null;
                logEventW("onAudioServerDied: failing pending reqId=" + pRequestId
                        + " route=" + pRoute);
                dispatchRemote(
                        () -> mCallback.onRoutingResult(pRequestId, pRoute, ROUTING_RESULT_FAILED));
                mPendingRequestId = 0;
            } else {
                logEventW("onAudioServerDied");
            }
        }
    }

    public void onAudioServerConnected() {
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            logEvent("onAudioServerConnected: requestedRoute=" + mRequestedRoute);
            if (mRequestedRoute != null && !mFilteredRoutes.contains(mRequestedRoute)) {
                mRequestedRoute = null;
            }
            applyRouteAndTrack();
        }
    }

    @GuardedBy("mLock")
    private void updateAudioFocus() {
        // TODO(b/539741488): Re-evaluate audio focus management during pause
        boolean shouldHaveFocus = !mIsClosed && !ArrayUtils.contains(mNoFocusModes, mMode);

        if (shouldHaveFocus && !mHasFocus) {
            int res =
                    mAudioService.requestAudioFocusForModeSession(
                            mAttributionSource,
                            mCallback.asBinder(),
                            CALL_AUDIO_ATTRIBUTES,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                            mAudioFocusDispatcher);
            if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                mHasFocus = true;
            } else {
                sEventLogger.enqueue(new EventLogger.StringEvent(
                        "[" + mShortId + "] updateAudioFocus: unexpected focus result=" + res));
                Slog.wtf(TAG, "[" + mShortId + "] Unexpected focus result: " + res);
            }
        } else if (!shouldHaveFocus && mHasFocus) {
            mAudioService.abandonAudioFocusForModeSession(
                    mAttributionSource,
                    mCallback.asBinder(),
                    CALL_AUDIO_ATTRIBUTES,
                    mAudioFocusDispatcher);
            mHasFocus = false;
        }
    }

    public AudioModeSession(
            @NonNull AudioService audioService,
            @NonNull AudioDeviceBroker deviceBroker,
            @NonNull AudioModeSessionRequest request,
            @NonNull IAudioModeSessionCallback callback,
            @NonNull Executor executor) {
        mAudioService = audioService;
        mDeviceBroker = deviceBroker;
        mCallback = callback;
        mAttributionSource = new AttributionSource(request.attributionSource);
        mClientAttribution =
                request.clientAttribution == null
                        ? null
                        : new AttributionSource(request.clientAttribution);
        mExecutor = executor;
        mShortId = String.format(
                Locale.ROOT, "%04x", System.identityHashCode(callback.asBinder()) & 0xFFFF);

        synchronized (mLock) {
            // Initialize state from request
            mMode = request.mode;
            mIsDisplayActiveUseCase = request.isDisplayActiveUseCase;
            mNoFocusModes = request.noFocusModes != null
                    ? request.noFocusModes.clone()
                    : new int[0];
        }
        logEvent("create: actual=" + formatAttribution(mAttributionSource)
                + " onBehalfOf=" + formatAttribution(mClientAttribution)
                + " token=" + mCallback.asBinder()
                + " reqMode=" + AudioSystem.modeToString(request.mode)
                + " (" + request.mode + ")"
                + " isDisplayActive=" + request.isDisplayActiveUseCase
                + (mNoFocusModes.length > 0
                        ? " noFocusModes=" + Arrays.toString(mNoFocusModes) : ""));
        try {
            mCallback.asBinder().linkToDeath(this, 0);
        } catch (RemoteException e) {
            close();
        }
    }

    public boolean isClientPaused() {
        synchronized (mLock) {
            return mIsClientPaused;
        }
    }

    public boolean isServerPaused() {
        synchronized (mLock) {
            return mIsServerPaused;
        }
    }

    public boolean isClosed() {
        synchronized (mLock) {
            return mIsClosed;
        }
    }

    public IBinder getCallbackBinder() {
        return mCallback.asBinder();
    }

    public AttributionSource getAttributionSource() {
        return mAttributionSource;
    }

    public AttributionSource getClientAttribution() {
        return mClientAttribution;
    }

    @Override
    @PermissionManuallyEnforced
    public void setDisplayActiveUseCase(boolean isDisplayActiveUseCase) {
        synchronized (mLock) {
            if (mIsClosed) {
                logEventW("setDisplayActiveUseCase: rejected (session closed), "
                        + isDisplayActiveUseCase);
                return;
            }
            if (mIsDisplayActiveUseCase == isDisplayActiveUseCase) {
                return;
            }
            logEvent("setDisplayActiveUseCase: " + isDisplayActiveUseCase);
            mIsDisplayActiveUseCase = isDisplayActiveUseCase;
            if (mRequestedRoute == null) {
                updateDefaultRouting();
            }
        }
    }

    @Override
    @PermissionManuallyEnforced
    public void setMode(int mode) {
        synchronized (mLock) {
            if (mIsClosed) {
                logEventW("setMode: rejected (session closed), mode="
                        + AudioSystem.modeToString(mode) + " (" + mode + ")");
                return;
            }
            if (mMode == mode) {
                return;
            }
            mMode = mode;
            logEvent("setMode: " + AudioSystem.modeToString(mode) + " (" + mode + ")");
            List<IAudioModeSession.Route> routes = getFilteredSessionRoutes(mRoutes);
            mFilteredRoutes = routes;
            dispatchRemote(() -> mCallback.onAvailableRoutesChanged(routes));
            if (isLive()) {
                updateAudioFocus();
                mAudioService.setModeForSession(mode, mCallback.asBinder(), mAttributionSource);
                if (mRequestedRoute != null) {
                    if (!routes.contains(mRequestedRoute)) {
                        preemptClientRoute(null);
                    }
                } else {
                    updateDefaultRouting();
                }
            }
        }
    }

    @Override
    @PermissionManuallyEnforced
    public int setRequestedRoute(@Nullable IAudioModeSession.Route route) {
        synchronized (mLock) {
            if (mIsClosed || mIsClientPaused) {
                logEventW("setRequestedRoute: rejected (invalid lifecycle), route=" + route);
                return -1;
            }
            if (route != null) {
                Objects.requireNonNull(
                        route.output, "setRequestedRoute: route.output must be non-null");
                if (!mFilteredRoutes.contains(route)) {
                    logEventW("setRequestedRoute: rejected (ineligible for mode "
                            + AudioSystem.modeToString(mMode) + "), route=" + route);
                    return -1;
                }
            }
            mRequestedRoute = route;
            int reqId = applyRouteAndTrack();
            logEvent("setRequestedRoute: route=" + route + " reqId=" + reqId);
            return reqId;
        }
    }

    @Override
    @PermissionManuallyEnforced
    public void setClientPaused(boolean isPaused) {
        synchronized (mLock) {
            if (mIsClosed || mIsClientPaused == isPaused) {
                return;
            }
            logEvent("setClientPaused: " + isPaused);
            mIsClientPaused = isPaused;
            mDeviceBroker.pauseAudioModeSession(this, isPaused);
            if (mIsClientPaused) {
                preemptPending();
                mAudioService.setModeForSession(
                        AudioManager.MODE_NORMAL, mCallback.asBinder(), mAttributionSource);
            } else {
                mAudioService.setModeForSession(mMode, mCallback.asBinder(), mAttributionSource);
            }
        }
    }

    @Override
    @PermissionManuallyEnforced
    public List<IAudioModeSession.Route> getAvailableRoutes() {
        synchronized (mLock) {
            return new ArrayList<>(mFilteredRoutes);
        }
    }

    @Override
    @PermissionManuallyEnforced
    public void close() {
        final CompletableFuture<Void> modeTeardownFuture;
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            mIsClosed = true;
            logEvent("close: actual=" + formatAttribution(mAttributionSource)
                    + " onBehalfOf=" + formatAttribution(mClientAttribution)
                    + " token=" + mCallback.asBinder());
            try {
                mCallback.asBinder().unlinkToDeath(this, 0);
            } catch (NoSuchElementException e) {
            }
            mDeviceBroker.removeAudioModeSession(this);
            preemptPending();
            modeTeardownFuture = mAudioService.setModeForSession(
                    AudioManager.MODE_NORMAL, mCallback.asBinder(), mAttributionSource);
        }

        try {
            modeTeardownFuture.get(1000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            logEventW("close: interrupted waiting for mode teardown (" + e.getMessage() + ")");
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            logEventW("close: mode teardown future completed with exception or timeout ("
                    + e.getMessage() + ")");
        } finally {
            synchronized (mLock) {
                updateAudioFocus();
                dispatchRemote(() -> mCallback.onClosed());
            }
        }
    }

    @Override
    public void binderDied() {
        logEventW("binderDied: actual=" + formatAttribution(mAttributionSource)
                + " onBehalfOf=" + formatAttribution(mClientAttribution)
                + " token=" + mCallback.asBinder());
        close();
    }

    /** Message from the stack that this is no longer the owning session. */
    public void serverPause() {
        synchronized (mLock) {
            if (mIsClosed || mIsServerPaused) {
                return;
            }
            mIsServerPaused = true;
            if (mPendingRequestId != 0) {
                final int pRequestId = mPendingRequestId;
                final IAudioModeSession.Route pRoute = mPendingRoute;
                mPendingRoute = null;
                logEvent("serverPause: isServerPaused=true preempting reqId="
                        + pRequestId + " route=" + pRoute);
                dispatchRemote(
                        () ->
                                mCallback.onRoutingResult(
                                        pRequestId, pRoute, ROUTING_RESULT_PREEMPTED));
                mPendingRequestId = 0;
            } else {
                logEvent("serverPause: isServerPaused=true");
            }
            dispatchRemote(() -> mCallback.onPaused());
        }
    }

    /** Message from the stack that this is now the owning session. */
    @Nullable
    public SessionDeviceInfo serverResume() {
        synchronized (mLock) {
            mIsServerPaused = false;
            if (!isLive()) {
                logEvent("serverResume: not live (clientPaused=" + mIsClientPaused + ")");
                return null;
            }
            mSelectedRoute = mRequestedRoute != null ? mRequestedRoute : getComputedRoute();
            final IAudioModeSession.Route route = mSelectedRoute;
            int requestId = generateNextRequestId();
            mPendingRequestId = requestId;
            mPendingRoute = route;
            logEvent("serverResume: reqId=" + requestId
                    + " selectedRoute=" + route
                    + (mRequestedRoute != null
                            ? " (requested)" : " (default from " + mFilteredRoutes + ")"));
            dispatchRemote(
                    () -> {
                        mCallback.onResumed(requestId);
                    });
            return new SessionDeviceInfo(this, route, requestId);
        }
    }

    /*
     * Iff this particular route is routed to (either by user preference *or* default,
     * force routing back to earpiece/speaker.
     * Typically used for HFP remote endpoint audio disconnect.
     */
    public void preemptRoute(@Nullable IAudioModeSession.Route route) {
        if (route == null) {
            return;
        }
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            var winningRoute = mRequestedRoute != null ? mRequestedRoute : getComputedRoute();
            if (winningRoute != null && winningRoute.equals(route)) {
                IAudioModeSession.Route fallback = getFallbackRoute(route);
                logEvent("preemptRoute: route=" + route + " -> fallback=" + fallback);
                preemptClientRoute(fallback);
            }
        }
    }

    @GuardedBy("mLock")
    private IAudioModeSession.Route getFallbackRoute(
            @Nullable IAudioModeSession.Route failedRoute) {
        IAudioModeSession.Route earpiece = null;
        IAudioModeSession.Route speaker = null;
        for (IAudioModeSession.Route route : mFilteredRoutes) {
            if (route != null) {
                if (route.output.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    earpiece = route;
                } else if (route.output.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    speaker = route;
                }
            }
        }

        IAudioModeSession.Route primary = mIsDisplayActiveUseCase ? speaker : earpiece;
        IAudioModeSession.Route secondary = mIsDisplayActiveUseCase ? earpiece : speaker;
        if (primary == null) {
            primary = secondary;
            secondary = null;
        }

        if (Objects.equals(failedRoute, secondary)) {
            return null;
        }
        if (Objects.equals(failedRoute, primary)) {
            return secondary;
        }
        return primary;
    }

    public void preemptClientRoute(@Nullable IAudioModeSession.Route route) {
        if (route != null) {
            Objects.requireNonNull(
                    route.output, "preemptClientRoute: route.output must be non-null");
        }
        synchronized (mLock) {
            if (mIsClosed || (mPendingRequestId == 0 && Objects.equals(route, mRequestedRoute))) {
                return;
            }
            mRequestedRoute = route;
            int requestId = applyRouteAndTrack();
            logEvent("preemptClientRoute: route=" + route + " reqId=" + requestId);
            if (requestId != -1) {
                dispatchRemote(() -> mCallback.onExternalRequestedRouteChanged(route, requestId));
            }
        }
    }

    @GuardedBy("mLock")
    private int applyRouteAndTrack() {
        mSelectedRoute = mRequestedRoute != null ? mRequestedRoute : getComputedRoute();
        if (!isLive()) {
            return -1;
        }
        int requestId = generateNextRequestId();
        if (mSelectedRoute == null) {
            return -1;
        }
        // Preempt previous if exists
        if (mPendingRequestId != 0) {
            final int pRequestId = mPendingRequestId;
            final IAudioModeSession.Route pRoute = mPendingRoute;
            dispatchRemote(
                    () -> mCallback.onRoutingResult(pRequestId, pRoute, ROUTING_RESULT_PREEMPTED));
        }
        SessionDeviceInfo deviceInfo = new SessionDeviceInfo(this, mSelectedRoute, requestId);
        mDeviceBroker.setCommunicationDeviceForSession(deviceInfo);
        mPendingRequestId = requestId;
        mPendingRoute = mSelectedRoute;
        return requestId;
    }

    @GuardedBy("mLock")
    private int generateNextRequestId() {
        return ++mCurrentRequestId;
    }

    private void dispatchRemote(FunctionalUtils.ThrowingRunnable r) {
        mExecutor.execute(
                () -> {
                    try {
                        r.runOrThrow();
                    } catch (Exception e) {
                        sEventLogger.enqueue(new EventLogger.StringEvent(
                                "[" + mShortId + "] dispatchRemote: client died: "
                                        + e.getMessage()));
                        Slog.wtf(TAG, "[" + mShortId + "] Client died", e);
                    }
                });
    }

    @GuardedBy("mLock")
    private void preemptPending() {
        if (mPendingRequestId != 0) {
            final int pRequestId = mPendingRequestId;
            final IAudioModeSession.Route pRoute = mPendingRoute;
            mPendingRoute = null;
            dispatchRemote(
                    () -> mCallback.onRoutingResult(pRequestId, pRoute, ROUTING_RESULT_PREEMPTED));
            mPendingRequestId = 0;
        }
    }

    @GuardedBy("mLock")
    private boolean isLive() {
        return !mIsClosed && !mIsClientPaused && !mIsServerPaused;
    }

    @GuardedBy("mLock")
    private void updateDefaultRouting() {
        if (!isLive()) {
            return;
        }
        IAudioModeSession.Route newRoute = getComputedRoute();
        if (mPendingRequestId != 0 || !Objects.equals(mSelectedRoute, newRoute)) {
            int reqId = applyRouteAndTrack();
            logEvent("updateDefaultRouting: selectedRoute=" + newRoute + " from="
                    + mFilteredRoutes + " reqId=" + reqId);
        }
    }

    @GuardedBy("mLock")
    private int getDeviceScore(
            @NonNull IAudioModeSession.Route route, @Nullable IAudioModeSession.Route preferred) {
        int score = getDevicePriority(route, mIsDisplayActiveUseCase);
        if (score > 40 && route.equals(preferred)) {
            score = 40;
        }
        return score;
    }

    @GuardedBy("mLock")
    private IAudioModeSession.Route getComputedRoute() {
        final IAudioModeSession.Route preferred = mDeviceBroker.getPreferredCommunicationRoute();
        IAudioModeSession.Route bestRoute = null;
        int bestScore = Integer.MAX_VALUE;
        for (IAudioModeSession.Route route : mFilteredRoutes) {
            if (route == null) {
                continue;
            }
            int score = getDeviceScore(route, preferred);
            if (score <= bestScore) {
                bestScore = score;
                bestRoute = route;
            }
        }
        return bestRoute;
    }

    @GuardedBy("mLock")
    private @NonNull List<IAudioModeSession.Route> getFilteredSessionRoutes(
            @Nullable List<IAudioModeSession.Route> routes) {
        if (routes == null) {
            return List.of();
        }
        List<IAudioModeSession.Route> filtered = new ArrayList<>();
        for (IAudioModeSession.Route route : routes) {
            if (route != null) {
                if (mDeviceBroker.isRouteEligibleForMode(route, mMode)) {
                    filtered.add(route);
                }
            }
        }
        return filtered;
    }

    private static int getDevicePriority(
            @Nullable IAudioModeSession.Route route, boolean isDisplayActiveUseCase) {
        if (route == null) {
            return Integer.MAX_VALUE;
        }
        return switch (route.output.type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 10;
            case AudioDeviceInfo.TYPE_BLE_HEADSET -> 10;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> 30;
            // 40 is external strategy
            case AudioDeviceInfo.TYPE_BLE_HEARING_AID, AudioDeviceInfo.TYPE_HEARING_AID -> 50;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_LINE_ANALOG ->
                    60;
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> isDisplayActiveUseCase ? 80 : 70;
            // TODO: This is not relevant at the moment since the dock type isn't valid for comm
            case AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_DOCK_ANALOG -> 72;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 75;
            // For compat when neither earpiece nor speaker exist
            case AudioDeviceInfo.TYPE_HDMI,
                    AudioDeviceInfo.TYPE_AUX_LINE,
                    AudioDeviceInfo.TYPE_BUS ->
                    90;
            default -> Integer.MAX_VALUE;
        };
    }

    public void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        synchronized (mLock) {
            pw.println(prefix + "AudioModeSession [" + mShortId + "]:");
            pw.println(prefix + "  token: " + mCallback.asBinder());
            pw.println(prefix + "  actual caller: " + formatAttribution(mAttributionSource));
            pw.println(prefix + "  on-behalf-of: " + formatAttribution(mClientAttribution));
            pw.println(prefix + "  mode: " + AudioSystem.modeToString(mMode) + " (" + mMode + ")");
            pw.println(prefix + "  isDisplayActiveUseCase: " + mIsDisplayActiveUseCase);
            pw.println(prefix + "  lifecycle: clientPaused=" + mIsClientPaused
                    + " serverPaused=" + mIsServerPaused
                    + " closed=" + mIsClosed
                    + " hasFocus=" + mHasFocus
                    + " isLive=" + isLive());
            pw.println(prefix + "  requestedRoute: " + mRequestedRoute);
            pw.println(prefix + "  selectedRoute: " + mSelectedRoute);
            pw.println(prefix + "  appliedRoute: " + mSetCommRoute);
            pw.println(prefix + "  pendingRequest: reqId=" + mPendingRequestId
                    + " route=" + mPendingRoute
                    + " (currentReqId=" + mCurrentRequestId + ")");
            pw.println(prefix + "  availableRoutes: " + mRoutes);
            pw.println(prefix + "  filteredRoutes: " + mFilteredRoutes);
            if (mNoFocusModes.length > 0) {
                pw.println(prefix + "  noFocusModes: " + Arrays.toString(mNoFocusModes));
            }
        }
    }

    public void dump(@NonNull PrintWriter pw) {
        dump(pw, "");
    }

    public static void dumpEvents(@NonNull PrintWriter pw, @NonNull String prefix) {
        sEventLogger.dump(pw, prefix);
    }

    public static void dumpEvents(@NonNull PrintWriter pw) {
        dumpEvents(pw, "");
    }
}
