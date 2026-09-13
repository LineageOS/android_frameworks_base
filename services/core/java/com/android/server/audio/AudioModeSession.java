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
import android.bluetooth.BluetoothDevice;
import android.content.AttributionSource;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.IAudioFocusDispatcher;
import android.media.audio.AudioModeSessionRequest;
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
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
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

    // Max timeout to wait for volume applied callback on LE Audio devices before releasing focus
    private static final int LE_AUDIO_FOCUS_TEARDOWN_TIMEOUT_MS = 3000;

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

    // Last mode dispatched to AudioService; tracks downstream state to avoid redundant calls.
    @GuardedBy("mLock")
    private int mSentMode = AudioSystem.MODE_INVALID;

    @GuardedBy("mLock")
    private boolean mIsDisplayActiveUseCase;

    @GuardedBy("mLock")
    private Optional<IAudioModeSession.Route> mRequestedRoute = Optional.empty();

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
    private Optional<IAudioModeSession.Route> mPendingRoute = Optional.empty();

    @GuardedBy("mLock")
    private Optional<IAudioModeSession.Route> mAppliedRoute = Optional.empty();

    @GuardedBy("mLock")
    private boolean mIsCloseFinalized = false;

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
            if (mRequestedRoute.isPresent()) {
                IAudioModeSession.Route requested = mRequestedRoute.get();
                boolean shouldPreempt = !mFilteredRoutes.contains(requested);
                if (!shouldPreempt) {
                    Optional<IAudioModeSession.Route> preferred =
                            mDeviceBroker.getPreferredCommunicationRoute();
                    final int requestedScore = getDeviceScore(requested, preferred);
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
                    overrideRequestedRoute(Optional.empty());
                }
            } else {
                updateDefaultRouting();
            }
        }
    }

    public static record SessionDeviceRequest(
            AudioModeSession session,
            IAudioModeSession.Route route,
            int requestId) {}

    public boolean initializeState(@NonNull List<IAudioModeSession.Route> availableRoutes) {
        synchronized (mLock) {
            if (mIsClosed) {
                return false;
            }
            mRoutes = availableRoutes;
            mFilteredRoutes = getFilteredSessionRoutes(availableRoutes);
            logEvent("initializeState: availableRoutes=" + availableRoutes
                    + " (filtered: " + mFilteredRoutes + ")");
            final var routes = new ArrayList<>(mFilteredRoutes);
            dispatchRemote(() -> mCallback.onAvailableRoutesChanged(routes));
            return true;
        }
    }

    public void onRequestFulfilled(
            int reqId,
            boolean success,
            Optional<IAudioModeSession.Route> appliedRoute) {
        synchronized (mLock) {
            if (reqId == mPendingRequestId) {
                mAppliedRoute = appliedRoute;
                final var pRoute = mPendingRoute;
                mPendingRoute = Optional.empty();
                mPendingRequestId = 0;
                logEvent("onRequestFulfilled: reqId=" + reqId
                        + " success=" + success
                        + " appliedRoute=" + appliedRoute
                        + " (requestedRoute=" + pRoute + ")");
                dispatchRemote(
                        () ->
                                mCallback.onRoutingResult(
                                       reqId,
                                       pRoute.orElse(null),
                                       success
                                               ? ROUTING_RESULT_SUCCESSFUL
                                               : ROUTING_RESULT_FAILED));
                if (!success && pRoute.isPresent()) {
                    Optional<IAudioModeSession.Route> fallback =
                            getFallbackRoute(pRoute.get());
                    if (fallback.isPresent() && !fallback.equals(pRoute)) {
                        overrideRequestedRoute(fallback);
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

    public void onAudioServerDied() {
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            if (mPendingRequestId != 0) {
                final int pRequestId = mPendingRequestId;
                final var pRoute = mPendingRoute.orElse(null);
                mPendingRoute = Optional.empty();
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
            mRequestedRoute = mRequestedRoute.filter(mFilteredRoutes::contains);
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

    @GuardedBy("mLock")
    private void updateAudioMode() {
        int targetMode = (mIsClosed || mIsClientPaused) ? AudioManager.MODE_NORMAL : mMode;
        if (mSentMode != targetMode) {
            var unused = mAudioService.setModeForSession(
                    targetMode, mCallback.asBinder(), mAttributionSource);
            mSentMode = targetMode;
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
            if (mRequestedRoute.isEmpty()) {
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
                updateAudioMode();
                if (mRequestedRoute.isPresent()) {
                    if (!routes.contains(mRequestedRoute.get())) {
                        overrideRequestedRoute(Optional.empty());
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
        if (route != null) {
            Objects.requireNonNull(
                    route.output, "setRequestedRoute: route.output must be non-null");
            Objects.requireNonNull(
                    route.output.address,
                    "setRequestedRoute: route.output.address must be non-null");
            if (route.input != null) {
                Objects.requireNonNull(
                        route.input.address,
                        "setRequestedRoute: route.input.address must be non-null");
            }
        }
        synchronized (mLock) {
            if (mIsClosed || mIsClientPaused) {
                logEventW("setRequestedRoute: rejected (invalid lifecycle), route=" + route);
                return -1;
            }
            if (route != null && !mFilteredRoutes.contains(route)) {
                logEventW("setRequestedRoute: rejected (ineligible for mode "
                        + AudioSystem.modeToString(mMode) + "), route=" + route);
                return -1;
            }
            mRequestedRoute = Optional.ofNullable(route);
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
                updateAudioMode();
            } else if (isLive()) {
                updateAudioMode();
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
        final boolean isLeAudio;
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            mIsClosed = true;
            isLeAudio = isLeAudio();
            logEvent("close: actual=" + formatAttribution(mAttributionSource)
                    + " onBehalfOf=" + formatAttribution(mClientAttribution)
                    + " token=" + mCallback.asBinder()
                    + " isLeAudio=" + isLeAudio);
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
            if (isLeAudio) {
                logEvent("close: waiting for volume applied callback (timeout: "
                        + LE_AUDIO_FOCUS_TEARDOWN_TIMEOUT_MS + "ms)");
                mDeviceBroker.postModeSessionCloseTimeout(
                        this, LE_AUDIO_FOCUS_TEARDOWN_TIMEOUT_MS);
            } else {
                finalizeClose();
            }
        }
    }

    /*package*/ void finalizeClose() {
        synchronized (mLock) {
            if (mIsCloseFinalized) {
                return;
            }
            mIsCloseFinalized = true;
            logEvent("finalizeClose: releasing audio focus");
            updateAudioFocus();
            dispatchRemote(() -> mCallback.onClosed());
        }
    }

    @VisibleForTesting
    /*package*/ boolean isLeAudio() {
        synchronized (mLock) {
            return mDeviceBroker.isBluetoothLeAudioActive()
                    || mDeviceBroker.isBluetoothLeAudioRequested();
        }
    }

    /*package*/ boolean matchesLeAudioDevice(@Nullable BluetoothDevice device) {
        if (device == null) {
            return false;
        }
        synchronized (mLock) {
            return mAppliedRoute.or(() -> mRequestedRoute)
                    .map(r -> r.output != null
                            && Objects.equals(r.output.address, device.getAddress()))
                    .orElse(false);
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
                final var pRoute = mPendingRoute.orElse(null);
                mPendingRoute = Optional.empty();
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
    public Optional<SessionDeviceRequest> serverResume() {
        synchronized (mLock) {
            mIsServerPaused = false;
            if (!isLive()) {
                logEvent("serverResume: not live (clientPaused=" + mIsClientPaused + ")");
                return Optional.empty();
            }
            updateAudioFocus();
            updateAudioMode();
            var target = mRequestedRoute.or(this::getComputedRoute);
            if (target.isEmpty()) {
                return Optional.empty();
            }
            int requestId = generateNextRequestId();
            mPendingRequestId = requestId;
            mPendingRoute = target;
            logEvent("serverResume: reqId=" + requestId
                    + " target=" + target.get()
                    + (mRequestedRoute.isPresent()
                            ? " (requested)" : " (default from " + mFilteredRoutes + ")"));
            dispatchRemote(
                    () -> {
                        mCallback.onResumed(requestId);
                    });
            return Optional.of(new SessionDeviceRequest(this, target.get(), requestId));
        }
    }

    /*
     * Iff this particular route is routed to (either by user preference *or* default),
     * force routing back to earpiece/speaker.
     * Typically used for HFP remote endpoint audio disconnect.
     */
    public void evictRouteIfActive(@NonNull IAudioModeSession.Route route) {
        Objects.requireNonNull(route, "evictRouteIfActive: route must be non-null");
        synchronized (mLock) {
            if (mIsClosed) {
                return;
            }
            Optional<IAudioModeSession.Route> winningRoute =
                    mRequestedRoute.or(this::getComputedRoute);
            if (winningRoute.isEmpty() || !winningRoute.get().equals(route)) {
                return;
            }
            Optional<IAudioModeSession.Route> fallback = getFallbackRoute(route);
            logEvent("evictRouteIfActive: route=" + route + " -> fallback=" + fallback);
            overrideRequestedRoute(fallback);
        }
    }

    @GuardedBy("mLock")
    private Optional<IAudioModeSession.Route> getFallbackRoute(
            @NonNull IAudioModeSession.Route failedRoute) {
        Objects.requireNonNull(failedRoute, "getFallbackRoute: failedRoute must be non-null");
        IAudioModeSession.Route foundWired = null;
        IAudioModeSession.Route foundEarpiece = null;
        IAudioModeSession.Route foundSpeaker = null;

        for (IAudioModeSession.Route route : mFilteredRoutes) {
            if (route == null) {
                continue;
            }
            switch (route.output.type) {
                case AudioDeviceInfo.TYPE_WIRED_HEADSET,
                     AudioDeviceInfo.TYPE_USB_HEADSET -> foundWired = route;
                case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> foundEarpiece = route;
                case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> foundSpeaker = route;
                default -> {}
            }
        }

        final Optional<IAudioModeSession.Route> wired = Optional.ofNullable(foundWired);
        final Optional<IAudioModeSession.Route> earpiece = Optional.ofNullable(foundEarpiece);
        final Optional<IAudioModeSession.Route> speaker = Optional.ofNullable(foundSpeaker);

        final Optional<IAudioModeSession.Route> primary =
                wired.or(() -> mIsDisplayActiveUseCase ? speaker : earpiece)
                     .or(() -> mIsDisplayActiveUseCase ? earpiece : speaker);

        final Optional<IAudioModeSession.Route> secondary = switch (primary) {
            case Object p when p.equals(wired) -> mIsDisplayActiveUseCase
                    ? speaker.or(() -> earpiece)
                    : earpiece.or(() -> speaker);
            case Object p when p.equals(earpiece) -> speaker;
            case Object p when p.equals(speaker) -> earpiece;
            default -> Optional.empty();
        };

        if (Objects.equals(failedRoute, secondary.orElse(null))) {
            return Optional.empty();
        }
        return primary.filter(r -> !r.equals(failedRoute)).or(() -> secondary);
    }

    public void overrideRequestedRoute(Optional<IAudioModeSession.Route> route) {
        synchronized (mLock) {
            if (mIsClosed || (mPendingRequestId == 0 && Objects.equals(route, mRequestedRoute))) {
                return;
            }
            mRequestedRoute = route;
            int requestId = applyRouteAndTrack();
            logEvent("overrideRequestedRoute: route=" + route + " reqId=" + requestId);
            if (requestId == -1) {
                return;
            }
            dispatchRemote(() -> mCallback.onExternalRequestedRouteChanged(
                    route.orElse(null), requestId));
        }
    }

    @GuardedBy("mLock")
    private int applyRouteAndTrack() {
        var target = mRequestedRoute.or(this::getComputedRoute);
        if (!isLive() || target.isEmpty()) {
            return -1;
        }
        int requestId = generateNextRequestId();
        // Preempt previous if exists
        if (mPendingRequestId != 0) {
            final int pRequestId = mPendingRequestId;
            final var pRoute = mPendingRoute.orElse(null);
            dispatchRemote(
                    () -> mCallback.onRoutingResult(pRequestId, pRoute, ROUTING_RESULT_PREEMPTED));
        }
        SessionDeviceRequest deviceRequest =
                new SessionDeviceRequest(this, target.get(), requestId);
        mDeviceBroker.setCommunicationDeviceForSession(deviceRequest);
        mPendingRequestId = requestId;
        mPendingRoute = target;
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
                        Slog.w(TAG, "[" + mShortId + "] Client died", e);
                    }
                });
    }

    @GuardedBy("mLock")
    private void preemptPending() {
        if (mPendingRequestId != 0) {
            final int pRequestId = mPendingRequestId;
            final var pRoute = mPendingRoute;
            mPendingRoute = Optional.empty();
            dispatchRemote(
                    () -> mCallback.onRoutingResult(
                            pRequestId, pRoute.orElse(null), ROUTING_RESULT_PREEMPTED));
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
        Optional<IAudioModeSession.Route> newRoute = getComputedRoute();
        if (mPendingRequestId != 0 || !mAppliedRoute.equals(newRoute)) {
            int reqId = applyRouteAndTrack();
            logEvent("updateDefaultRouting: selectedRoute=" + newRoute + " from="
                    + mFilteredRoutes + " reqId=" + reqId);
        }
    }

    @GuardedBy("mLock")
    private int getDeviceScore(
            IAudioModeSession.Route route,
            Optional<IAudioModeSession.Route> preferred) {
        int score = getDevicePriority(route, mIsDisplayActiveUseCase);
        if (score > 40 && preferred.isPresent() && route.equals(preferred.get())) {
            score = 40;
        }
        return score;
    }

    @GuardedBy("mLock")
    private Optional<IAudioModeSession.Route> getComputedRoute() {
        IAudioModeSession.Route bestRoute = null;
        int bestScore = Integer.MAX_VALUE;
        Optional<IAudioModeSession.Route> preferred =
                mDeviceBroker.getPreferredCommunicationRoute();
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
        return Optional.ofNullable(bestRoute);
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
            pw.println(prefix + "  appliedRoute: " + mAppliedRoute);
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
