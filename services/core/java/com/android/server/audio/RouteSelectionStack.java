/*
 * Copyright 2025 The Android Open Source Project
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

import static android.media.AudioDeviceInfo.convertDeviceTypeToInternalDevice;
import static com.android.server.audio.AudioService.anonymizeBluetoothAddress;
import static com.android.server.utils.EventLogger.Event.ALOGI;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.AttributionSource;
import android.media.AudioDeviceAttributes;
import android.media.AudioSystem;
import android.media.audio.DeviceIdentity;
import android.media.audio.IAudioModeSession;
import android.media.audio.IAudioModeSession.Route;
import android.os.IBinder;
import android.os.RemoteException;

import com.android.internal.annotations.GuardedBy;
import com.android.server.utils.EventLogger;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Maintains a stack of preferred devices for a set of clients. The latest added session is the
 * winner, unless a mode owner is present, in which case it always wins.
 */
public class RouteSelectionStack implements IBinder.DeathRecipient {
    private final Consumer<RouteClient> mDeathCb;
    private final EventLogger mLogger;

    // Invariant: client.getToken is unique per client
    @GuardedBy("this") private final List<RouteClient> mClients = new ArrayList<>();

    // Token of the current mode owner (matching the route client)
    @GuardedBy("this") private IBinder mModeOwnerToken;

    // threading note: deathCallable should post
    RouteSelectionStack(Consumer<RouteClient> deathCallable, EventLogger logger) {
        mDeathCb = deathCallable;
        mLogger = logger;
    }

    public synchronized void addClient(RouteClient client) {
        if (removeClient(client.getToken()) != null) {
            mLogger.enqueueAndSlog("client replacement: " + client, ALOGI);
        }
        mClients.add(client);
        if (!client.isForModeSession()) {
            try {
                client.getToken().linkToDeath(this, 0);
            } catch (RemoteException e) {
                mDeathCb.accept(client);
            }
        }
        mLogger.enqueueAndSlog("addClient: " + client + " -> " + getStackStateString(), ALOGI);
    }

    public synchronized boolean updateClient(
            IBinder token, Optional<AudioDeviceAttributes> device) {
        for (var client : mClients) {
            if (client.getToken().equals(token)) {
                client.setDevice(device);
                mLogger.enqueueAndSlog(
                        "updateClient: " + token + " -> " + getStackStateString(), ALOGI);
                return true;
            }
        }
        return false;
    }

    public synchronized RouteClient removeClient(IBinder token) {
        RouteClient client = null;
        // really Java..
        for (int i = mClients.size() - 1; i >= 0; i--) {
            if (mClients.get(i).getToken().equals(token)) {
                if (!mClients.get(i).isForModeSession()) {
                    token.unlinkToDeath(this, 0);
                }
                client = mClients.remove(i);
                break;
            }
        }
        mLogger.enqueueAndSlog("removeClient: " + client + " -> " + getStackStateString(), ALOGI);
        return client;
    }

    public synchronized void removeClientPreference(Predicate<AudioDeviceAttributes> pred) {
        for (var client : mClients) {
            if (client.isForModeSession()) {
                continue;
            }
            client.setDevice(client.getDevice().filter(pred.negate()));
        }
        mLogger.enqueueAndSlog("removeClientPreference: " + getStackStateString(), ALOGI);
    }

    /**
     * Returns the device corresponding to the communication client with the highest priority: In
     * all cases, if the client is disabled, it is still the owning client, but this method will
     * return empty. If the mode is set: <br>
     * 1) the client which owns the audio mode, if it is priv or has a device <br>
     * 2) the top privileged client with a device <br>
     * 3) the client which owns the audio mode (unpriv and w/o device) <br>
     * Else: - top active client
     *
     * @return the audio device which should drive the APM strategy
     */
    public synchronized Optional<AudioDeviceAttributes> selectedDevice() {
        return topClient().flatMap(x -> x.getDevice());
    }

    public synchronized Optional<RouteClient> topClient() {
        Optional<RouteClient> modeOwner = Optional.empty();
        Optional<RouteClient> topPrivilegedWithDevice = Optional.empty();
        Optional<RouteClient> topModeSession = Optional.empty();
        Optional<RouteClient> topClient = Optional.empty();

        for (var client : mClients) {
            if (client.getToken().equals(mModeOwnerToken)) {
                modeOwner = Optional.of(client);
            }
            if (client.isActive()) {
                topClient = Optional.of(client);
                if (client.isForModeSession() && !client.isDisabled()) {
                    topModeSession = Optional.of(client);
                }
            }
            if (client.isPrivileged() && client.getDevice().isPresent()) {
                topPrivilegedWithDevice = Optional.of(client);
            }
        }

        if (topModeSession.isPresent()) {
            return topModeSession;
        }

        if (mModeOwnerToken != null) {
            boolean isModeOwnerValid =
                    modeOwner
                            .filter(o -> !o.isClientPaused()
                                    && (o.isPrivileged() || o.getDevice().isPresent()))
                            .isPresent();

            topClient =
                    (isModeOwnerValid || topPrivilegedWithDevice.isEmpty())
                            ? modeOwner
                            : topPrivilegedWithDevice;
        }
        return topClient.filter(x -> !x.isDisabled());
    }

    /**
     * Set the token corresponding to the current mode owner (i.e. the same as the token in the
     * route client). Null to clear.
     */
    public synchronized void setModeOwnerToken(@Nullable IBinder who) {
        mModeOwnerToken = who;
        mLogger.enqueueAndSlog("setModeOwnerToken: " + who + " -> " + getStackStateString(), ALOGI);
    }

    /**
     * Disable, or un-disable the preference of all clients whose device preference based on a
     * predicate.
     *
     * @param pred Input: client device pref -> Non-null ADA iff client selecting this device
     *         should be enabled, with the ADA updated to this value
     * TODO: temporary until this logic is folded in.
     */
    public synchronized void applyDeviceRestrictions(
            Function<AudioDeviceAttributes, AudioDeviceAttributes> pred) {
        for (var client : mClients) {
            if (!client.getDevice().isPresent() || client.isForModeSession()) {
                continue;
            }
            var newDevice = pred.apply(client.getDevice().get());
            if (newDevice != null && !newDevice.equals(client.getDevice().get())) {
                // Routing fixup
                client.setDevice(Optional.of(newDevice));
            }
            client.setDisabled(newDevice == null);
        }
        mLogger.enqueueAndSlog("applyDeviceRestrictions " + getStackStateString(), ALOGI);
    }

    public synchronized Optional<RouteClient> getClientForToken(IBinder token) {
        for (var client : mClients) {
            if (client.getToken().equals(token)) {
                return Optional.of(client);
            }
        }
        return Optional.empty();
    }

    // TODO: All identification should be binder-mediated, either via static tokens generated in
    // AudioManager for existing/legacy clients (which moves matching from uid to process, but this
    // is better, and almost certainly non-breaking), or via API exposed sessions which hold
    // explicit tokens.
    public synchronized RouteClient getClientForUid(int uid) {
        for (var client : mClients) {
            if (client.getUid() == uid) {
                return client;
            }
        }
        return null;
    }

    public synchronized boolean updateActiveForUid(int uid, boolean active) {
        boolean updated = false;
        for (var client : mClients) {
            if (client.getUid() != uid) {
                continue;
            }
            boolean wasActive = client.isActive();
            client.setStreamActive(active);
            updated = client.isActive() != wasActive;
        }
        if (updated) {
            mLogger.enqueueAndSlog(
                    "updateActiveForUid " + uid + active + getStackStateString(), ALOGI);
        }
        return updated;
    }

    @Override
    public void binderDied() {
        throw new IllegalStateException("Unexpected binderDied cb called");
    }

    // TODO: layer inversion
    @Override
    public void binderDied(IBinder who) {
        mDeathCb.accept(getClientForToken(who).orElse(null));
    }

    public synchronized void dump(PrintWriter pw, String prefix) {
        pw.println(prefix + "RouteSelectionStack:");
        pw.println(prefix + "  Mode owner token: " + mModeOwnerToken);
        pw.println(prefix + "  Clients (top of stack first):");
        for (int i = mClients.size() - 1; i >= 0; i--) {
            RouteClient client = mClients.get(i);
            String ownerSuffix = client.getToken() == mModeOwnerToken ? " (mode owner)" : "";
            pw.println(prefix + "    " + client + ownerSuffix);
        }
    }

    private synchronized String getStackStateString() {
        synchronized (this) {
            return mClients.stream()
                    .map(c
                            -> c.toShortString() + ":"
                                    + (c.getToken() == mModeOwnerToken ? "o" : ""))
                    .collect(Collectors.joining(", ", "[", "]"));
        }
    }

    public interface RouteClient {
        IBinder getToken();
        AttributionSource getAttributionSource();
        default int getUid() {
            return getAttributionSource().getUid();
        }
        boolean isPrivileged();
        default boolean isForModeSession() {
            return false;
        }
        default Optional<AudioModeSession> getAudioModeSession() {
            return Optional.empty();
        }
        default boolean isClientPaused() {
            return false;
        }
        default boolean isDisabled() {
            return false;
        }
        default void setClientPaused(boolean paused) {}
        Optional<IAudioModeSession.Route> getRoute();
        boolean isActive();
        void setRoute(Optional<IAudioModeSession.Route> route);
        default void setDevice(Optional<AudioDeviceAttributes> device) {
            setRoute(device.map(AudioDeviceBroker::toRoute));
        }
        default Optional<AudioDeviceAttributes> getDevice() {
            return getRoute().map(AudioDeviceBroker::toAudioDeviceAttributes);
        }
        default void setStreamActive(boolean active) {}
        default void setDisabled(boolean disabled) {}
        default String toShortString() {
            var abbrevDev = getRoute()
                    .filter(r -> r.output != null)
                    .map(r -> AudioSystem.getDeviceName(
                            convertDeviceTypeToInternalDevice(r.output.type)))
                    .map(x -> clampedSubstr(x, 0, 3))
                    .orElse(null);
            var anonymizedAddr = getRoute()
                    .filter(r -> r.output != null)
                    .map(r -> anonymizeBluetoothAddress(
                            convertDeviceTypeToInternalDevice(r.output.type),
                            r.output.address))
                    .orElse(null);
            return String.valueOf(getUid()) + "("
                    + abbrevPackage(getAttributionSource().getPackageName()) + ")"
                    + "|" + abbrevDev + "_" + anonymizedAddr
                    + "|" + (isActive() ? "a" : "i") + "|" + (isDisabled() ? "d" : "e")
                    + (isForModeSession() ? "|s" : "");
        }
    }

    private static String formatClientString(
            String className, RouteClient client, String extra) {
        return "[" + className + ": " + client.getUid() + "("
                + client.getAttributionSource().getPackageName() + ")"
                + " mRoute: " + client.getRoute() + " mIsPrivileged: " + client.isPrivileged()
                + " mStreamActive: " + client.isActive() + " mDisabled: " + client.isDisabled()
                + extra + "]";
    }

    public static class CommunicationRouteClient implements RouteClient {
        private final IBinder mToken;
        private final AttributionSource mAttributionSource;
        private final boolean mIsPrivileged;
        private Optional<IAudioModeSession.Route> mRoute;
        private boolean mStreamActive;

        // Route selection should not be considered due to device invalidation
        private boolean mDisabled;

        CommunicationRouteClient(IBinder cb, @NonNull AttributionSource attributionSource,
                AudioDeviceAttributes device, boolean isPrivileged) {
            mToken = cb;
            mAttributionSource = attributionSource;
            mRoute = Optional.ofNullable(AudioDeviceBroker.toRoute(device));
            mIsPrivileged = isPrivileged;
            mStreamActive = true;
            mDisabled = false;
        }

        @Override
        public IBinder getToken() {
            return mToken;
        }

        @Override
        @NonNull
        public AttributionSource getAttributionSource() {
            return mAttributionSource;
        }

        @Override
        public boolean isPrivileged() {
            return mIsPrivileged;
        }

        @Override
        public Optional<IAudioModeSession.Route> getRoute() {
            return mRoute;
        }

        @Override
        public boolean isActive() {
            return mIsPrivileged || mStreamActive;
        }

        @Override
        public boolean isDisabled() {
            return mDisabled;
        }

        @Override
        public void setRoute(Optional<IAudioModeSession.Route> route) {
            mRoute = route;
        }

        @Override
        public void setStreamActive(boolean active) {
            mStreamActive = active;
        }

        @Override
        public void setDisabled(boolean disabled) {
            mDisabled = disabled;
        }

        @Override
        public String toString() {
            return formatClientString("CommunicationRouteClient", this, "");
        }
    }

    public static class SessionRouteClient implements RouteClient {
        private final AudioModeSession mSession;
        private final IBinder mToken;
        private final AttributionSource mAttributionSource;
        private Optional<IAudioModeSession.Route> mRoute;
        private boolean mIsClientPaused;

        SessionRouteClient(AudioModeSession session) {
            mSession = session;
            mToken = session.getCallbackBinder();
            mAttributionSource = session.getAttributionSource();
            mRoute = Optional.empty();
            mIsClientPaused = false;
        }

        @Override
        public Optional<AudioModeSession> getAudioModeSession() {
            return Optional.of(mSession);
        }

        @Override
        public void setClientPaused(boolean paused) {
            mIsClientPaused = paused;
        }

        @Override
        public IBinder getToken() {
            return mToken;
        }

        @Override
        @NonNull
        public AttributionSource getAttributionSource() {
            return mAttributionSource;
        }

        @Override
        public boolean isPrivileged() {
            return true;
        }

        @Override
        public boolean isForModeSession() {
            return true;
        }

        @Override
        public Optional<IAudioModeSession.Route> getRoute() {
            return mRoute;
        }

        @Override
        public boolean isActive() {
            return !mIsClientPaused;
        }

        @Override
        public void setRoute(Optional<IAudioModeSession.Route> route) {
            mRoute = route;
        }

        @Override
        public boolean isClientPaused() {
            return mIsClientPaused;
        }

        @Override
        public boolean isDisabled() {
            return false;
        }

        @Override
        public String toString() {
            return formatClientString(
                    "SessionRouteClient", this, " clientPaused: " + isClientPaused());
        }
    }

    private static String abbrevPackage(String packageName) {
        if (packageName == null) {
            return "";
        }
        var cursor = packageName.lastIndexOf('.') + 1;
        return clampedSubstr(packageName, cursor, cursor + 5);
    }

    private static String clampedSubstr(String str, int beginInd, int endInd) {
        return str.substring(Math.max(0, beginInd), Math.min(endInd, str.length()));
    }
}
