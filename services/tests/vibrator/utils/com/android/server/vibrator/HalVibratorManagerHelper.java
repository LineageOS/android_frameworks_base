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

package com.android.server.vibrator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.hardware.vibrator.CompositeEffect;
import android.hardware.vibrator.CompositePwleV2;
import android.hardware.vibrator.HapticGeneratorConfig;
import android.hardware.vibrator.IVibrationSession;
import android.hardware.vibrator.IVibrator;
import android.hardware.vibrator.IVibratorCallback;
import android.hardware.vibrator.IVibratorManager;
import android.hardware.vibrator.PwleV2Primitive;
import android.hardware.vibrator.VibrationEffectContent;
import android.hardware.vibrator.VibrationMetadata;
import android.hardware.vibrator.VibrationSessionConfig;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.VibrationEffect;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwlePoint;

import com.android.server.vibrator.VintfHalVibratorManager.DefaultHalVibratorManager;
import com.android.server.vibrator.VintfHalVibratorManager.LegacyHalVibratorManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Provides real {@link HalVibratorManager} implementations for testing, backed with fake and
 * configurable hardware capabilities.
 */
public class HalVibratorManagerHelper {
    private final Map<Integer, HalVibratorHelper> mVibratorHelpers = new HashMap<>();
    private final Map<Long, FakeNativeHapticSessionState> mHapticGeneratorSessions =
            new HashMap<>();
    private final Handler mHandler;

    private FakeVibrationSession mLastSession;
    private IVibratorCallback mLastTriggerSyncedCallback;

    private int mConnectCount;
    private int mPrepareSyncedCount;
    private int mTriggerSyncedCount;
    private int mCancelSyncedCount;
    private int mStartSessionCount;
    private int mEndSessionCount;
    private int mAbortSessionCount;
    private int mClearSessionsCount;
    private int mStartHapticSessionCount;
    private int mCloseHapticSessionCount;
    private int mClearHapticSessionCount;
    private int mStartHapticStreamCount;
    private int mStopHapticStreamCount;
    private int mReadHapticStreamCount;
    private int mSetVibrationMetadataCount;
    private VibrationMetadata[] mLastSetVibrationMetadata;

    private long mCapabilities;
    private int[] mVibratorIds;
    private long mSessionEndDelayMs = Long.MAX_VALUE;
    private boolean mPrepareSyncedShouldFail = false;
    private boolean mTriggerSyncedShouldFail = false;
    private boolean mStartSessionShouldFail = false;
    private boolean mStartHapticSessionShouldFail = false;
    private boolean mStartHapticStreamShouldFail = false;
    private boolean mSetVibrationMetadataShouldFail = false;
    private boolean mSetVibrationMetadataIllegalArgument = false;

    public static final int READ_STATUS_ERROR_IO = -5;
    public static final int READ_STATUS_ERROR_CLOSED = -32;
    public static final int READ_STATUS_EOF = -1;

    public HalVibratorManagerHelper(Looper looper) {
        mHandler = new Handler(looper);
    }

    /** Create new {@link DefaultHalVibratorManager} for testing. */
    public DefaultHalVibratorManager newDefaultVibratorManager() {
        HalNativeHandler nativeHandler = new FakeHalNativeHandler();
        return new DefaultHalVibratorManager(
                new FakeVibratorManagerSupplier(new FakeVibratorManager()),
                nativeHandler,
                id -> mVibratorHelpers.get(id).newDefaultVibrator(id, nativeHandler));
    }

    /** Create new {@link LegacyHalVibratorManager} for testing. */
    public LegacyHalVibratorManager newLegacyVibratorManager() {
        int vibratorId = VintfHalVibratorManager.DEFAULT_VIBRATOR_ID;
        setVibratorIds(new int[] { vibratorId });
        HalNativeHandler nativeHandler = new FakeHalNativeHandler();
        return new LegacyHalVibratorManager(mVibratorHelpers.get(vibratorId).newDefaultVibrator(
                vibratorId, nativeHandler), nativeHandler);
    }

    /** Return the helper class for given vibrator, or null if ID not found. */
    public HalVibratorHelper getVibratorHelper(int vibratorId) {
        return mVibratorHelpers.get(vibratorId);
    }

    public void setCapabilities(long... capabilities) {
        mCapabilities = Arrays.stream(capabilities).reduce(0, (a, b) -> a | b);
    }

    public void setVibratorIds(int[] vibratorIds) {
        mVibratorIds = vibratorIds;
        mVibratorHelpers.clear();
        if (vibratorIds != null) {
            for (int id : vibratorIds) {
                mVibratorHelpers.put(id, new HalVibratorHelper(mHandler.getLooper()));
            }
        }
    }

    public void setSessionEndDelayMs(long sessionEndDelayMs) {
        mSessionEndDelayMs = sessionEndDelayMs;
    }

    /** Make all prepare synced calls fail. */
    public void setPrepareSyncedToFail() {
        mPrepareSyncedShouldFail = true;
    }

    /** Make all trigger synced calls fail. */
    public void setTriggerSyncedToFail() {
        mTriggerSyncedShouldFail = true;
    }

    public VibrationMetadata[] getLastSetVibrationMetadata() {
        return mLastSetVibrationMetadata;
    }

    public int getSetVibrationMetadataCount() {
        return mSetVibrationMetadataCount;
    }

    public void setSetVibrationMetadataToFail() {
        mSetVibrationMetadataShouldFail = true;
    }

    public void setSetVibrationMetadataToIllegalArgument() {
        mSetVibrationMetadataIllegalArgument = true;
    }

    /** Make all start session calls fail. */
    public void setStartSessionToFail() {
        mStartSessionShouldFail = true;
    }

    /** Trigger session callback for last synced vibration triggered. */
    public void endLastSyncedVibration() {
        if (mLastTriggerSyncedCallback != null) {
            mHandler.post(() -> {
                try {
                    mLastTriggerSyncedCallback.onComplete();
                } catch (RemoteException e) {
                    e.rethrowAsRuntimeException();
                }
            });
        }
    }

    /** Trigger session callback for last started session. */
    public void endLastSessionAbruptly() {
        if (mLastSession != null) {
            mHandler.post(mLastSession::onComplete);
        }
    }

    public int getConnectCount() {
        return mConnectCount;
    }

    public int getPrepareSyncedCount() {
        return mPrepareSyncedCount;
    }

    public int getTriggerSyncedCount() {
        return mTriggerSyncedCount;
    }

    public int getCancelSyncedCount() {
        return mCancelSyncedCount;
    }

    public int getStartSessionCount() {
        return mStartSessionCount;
    }

    public int getEndSessionCount() {
        return mEndSessionCount;
    }

    public int getAbortSessionCount() {
        return mAbortSessionCount;
    }

    public int getClearSessionsCount() {
        return mClearSessionsCount;
    }

    public void setStartHapticSessionShouldFail(boolean shouldFail) {
        mStartHapticSessionShouldFail = shouldFail;
    }

    public void setStartHapticStreamShouldFail(boolean shouldFail) {
        mStartHapticStreamShouldFail = shouldFail;
    }

    public int getHapticGeneratorSessionStartCount() {
        return mStartHapticSessionCount;
    }

    public int getHapticGeneratorSessionCloseCount() {
        return mCloseHapticSessionCount;
    }

    public int getHapticGeneratorSessionClearCount() {
        return mClearHapticSessionCount;
    }

    public int getHapticGeneratorStreamStartCount() {
        return mStartHapticStreamCount;
    }

    public int getHapticGeneratorStreamStopCount() {
        return mStopHapticStreamCount;
    }

    public int getHapticGeneratorStreamReadCount() {
        return mReadHapticStreamCount;
    }

    public int getActiveHapticGeneratorSessionCount() {
        return (int) mHapticGeneratorSessions.values().stream()
                .filter(session -> session.mIsSessionActive)
                .count();
    }

    public List<HapticGeneratorConfig> getAllHapticGeneratorConfigs() {
        return mHapticGeneratorSessions.values().stream()
                .map(session -> session.mConfig)
                .toList();
    }

    public List<VibrationEffectContent> getAllHapticGeneratorEffects() {
        return mHapticGeneratorSessions.values().stream()
                .flatMap(session -> session.mEffects.stream())
                .toList();
    }

    /**
     * Simulates the HAL deciding to end a haptic generator session abruptly and
     * triggering the completion callback.
     */
    public void endHapticGeneratorSessionFromHal(long sessionId) {
        FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
        if (sessionState != null && sessionState.mIsSessionActive) {
            sessionState.closeSession();
            mHandler.post(() -> {
                try {
                    sessionState.mCallback.onComplete();
                } catch (RemoteException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    /**
     * Simulates the HAL deciding to end all active haptic generator sessions
     * and triggering the completion callback for each one.
     */
    public void endAllHapticGeneratorSessionsFromHal() {
        for (long sessionId : mHapticGeneratorSessions.keySet()) {
            endHapticGeneratorSessionFromHal(sessionId);
        }
    }

    private boolean hasCapability(long capability) {
        return (mCapabilities & capability) == capability;
    }

    private boolean areVibratorIdsValid(int[] ids) {
        if (mVibratorIds == null) {
            return false;
        }
        List<Integer> vibratorIds = Arrays.stream(mVibratorIds).boxed().toList();
        long validIdCount = Arrays.stream(ids).filter(vibratorIds::contains).count();
        return validIdCount > 0 && validIdCount == ids.length;
    }

    private class FakeNativeHapticSessionState {
        final HapticGeneratorConfig mConfig;
        final IVibratorCallback mCallback;
        final List<VibrationEffectContent> mEffects;
        boolean mIsSessionActive;
        boolean mIsStreamActive;
        boolean mHasSentData;

        FakeNativeHapticSessionState(HapticGeneratorConfig config, Runnable callback) {
            mConfig = config;
            mCallback = new FakeVibratorCallback(callback);
            mEffects = new ArrayList<>();
            mIsSessionActive = true;
            mIsStreamActive = false;
            mHasSentData = false;
        }

        boolean startStream(VibrationEffectContent[] effect) {
            if (!mIsSessionActive) {
                return false;
            }
            mEffects.addAll(Arrays.asList(effect));
            mIsStreamActive = true;
            return true;
        }

        boolean stopStream() {
            if (!mIsSessionActive || !mIsStreamActive) {
                return false;
            }
            mIsStreamActive = false;
            return true;
        }

        boolean closeSession() {
            if (!mIsSessionActive) {
                return false;
            }
            stopStream();
            mIsSessionActive = false;
            return true;
        }

        void markDataSent() {
            mHasSentData = true;
        }
    }

    /** Provides fake implementation of {@link HalNativeHandler} for testing. */
    public final class FakeHalNativeHandler implements HalNativeHandler {
        private HalVibratorManager.Callbacks mManagerCallbacks;
        private HalVibrator.Callbacks mVibratorCallbacks;

        @Override
        public void init(@NonNull HalVibratorManager.Callbacks managerCallbacks,
                @NonNull HalVibrator.Callbacks vibratorCallbacks) {
            mManagerCallbacks = managerCallbacks;
            mVibratorCallbacks = vibratorCallbacks;
        }

        @Override
        public boolean triggerSyncedWithCallback(long vibrationId) {
            if (mTriggerSyncedShouldFail) {
                return false;
            }
            mTriggerSyncedCount++;
            if (hasCapability(IVibratorManager.CAP_SYNC)) {
                mLastTriggerSyncedCallback = new FakeVibratorCallback(
                        () -> mManagerCallbacks.onSyncedVibrationComplete(vibrationId));
                return true;
            }
            return false;
        }

        @Override
        public boolean setVibrationMetadata(VibrationMetadata[] metadata) {
            if (mSetVibrationMetadataShouldFail) {
                return false;
            }
            mLastSetVibrationMetadata = metadata;
            mSetVibrationMetadataCount++;
            return true;
        }

        @Override
        public IVibrationSession startSessionWithCallback(long sessionId, int[] vibratorIds) {
            if (mStartSessionShouldFail) {
                return null;
            }
            mStartSessionCount++;
            if (hasCapability(IVibratorManager.CAP_START_SESSIONS)
                    && areVibratorIdsValid(vibratorIds)) {
                mLastSession = new FakeVibrationSession(
                        () -> mManagerCallbacks.onVibrationSessionComplete(sessionId));
                return mLastSession;
            }
            return null;
        }

        @Override
        public int vibrateWithCallback(int vibratorId, long vibrationId, long stepId,
                int durationMs) {
            int result = mVibratorHelpers.get(vibratorId).vibrate(durationMs);
            if (result > 0) {
                scheduleCallback(vibratorId, vibrationId, stepId, durationMs);
            }
            return result;
        }

        @Override
        public int vibrateWithCallback(int vibratorId, long vibrationId, long stepId,
                android.hardware.vibrator.VendorEffect effect) {
            VibrationEffect.VendorEffect vendorEffect = new VibrationEffect.VendorEffect(
                    effect.vendorData, effect.strength, effect.scale, effect.vendorScale);
            int result = mVibratorHelpers.get(vibratorId).vibrate(vendorEffect);
            if (result > 0) {
                scheduleCallback(vibratorId, vibrationId, stepId, result);
            }
            return result;
        }

        @Override
        public int vibrateWithCallback(int vibratorId, long vibrationId, long stepId, int effectId,
                int effectStrength) {
            int result = mVibratorHelpers.get(vibratorId).vibrate(effectId, (byte) effectStrength);
            if (result > 0) {
                scheduleCallback(vibratorId, vibrationId, stepId, result);
            }
            return result;
        }

        @Override
        public int vibrateWithCallback(int vibratorId, long vibrationId, long stepId,
                CompositeEffect[] effects) {
            PrimitiveSegment[] primitives = new PrimitiveSegment[effects.length];
            for (int i = 0; i < primitives.length; i++) {
                primitives[i] = new PrimitiveSegment(effects[i].primitive, effects[i].scale,
                        effects[i].delayMs);
            }
            int result = mVibratorHelpers.get(vibratorId).vibrate(primitives);
            if (result > 0) {
                scheduleCallback(vibratorId, vibrationId, stepId, result);
            }
            return result;
        }

        @Override
        public int vibrateWithCallback(int vibratorId, long vibrationId, long stepId,
                CompositePwleV2 composite) {
            PwlePoint[] points = new PwlePoint[composite.pwlePrimitives.length];
            for (int i = 0; i < points.length; i++) {
                PwleV2Primitive primitive = composite.pwlePrimitives[i];
                points[i] = new PwlePoint(primitive.amplitude, primitive.frequencyHz,
                        primitive.timeMillis);
            }
            int result = mVibratorHelpers.get(vibratorId).vibrate(points);
            if (result > 0) {
                scheduleCallback(vibratorId, vibrationId, stepId, result);
            }
            return result;
        }

        @Override
        public boolean startHapticGeneratorSessionWithCallback(long sessionId, int vibratorId,
                @NonNull HapticGeneratorConfig config) {
            if (mStartHapticSessionShouldFail) {
                return false;
            }

            mStartHapticSessionCount++;

            if (!hasCapability(IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                return false;
            }

            FakeNativeHapticSessionState sessionState = new FakeNativeHapticSessionState(config,
                    () -> mManagerCallbacks.onHapticGeneratorSessionComplete(sessionId));
            mHapticGeneratorSessions.put(sessionId, sessionState);
            return true;
        }

        @Override
        public boolean closeHapticGeneratorSession(long sessionId) {
            mCloseHapticSessionCount++;
            if (!hasCapability(IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                return false;
            }

            FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
            return sessionState != null && sessionState.closeSession();
        }

        @Override
        public void clearHapticGeneratorSession(long sessionId) {
            mClearHapticSessionCount++;
            FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
            if (sessionState != null) {
                sessionState.closeSession();
            }

        }

        @Override
        public boolean startHapticGeneratorStream(long sessionId, int vibratorId,
                @NonNull VibrationEffectContent[] effect) {
            if (mStartHapticStreamShouldFail) {
                return false;
            }

            mStartHapticStreamCount++;
            if (!hasCapability(IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                return false;
            }

            FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
            return sessionState != null && sessionState.startStream(effect);
        }

        @Override
        public int readHapticGeneratorStream(long sessionId, int vibratorId,
                @NonNull byte[] buffer) {
            mReadHapticStreamCount++;
            if (!hasCapability(IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                return READ_STATUS_ERROR_IO;
            }

            FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
            if (sessionState == null || !sessionState.mIsStreamActive) {
                return READ_STATUS_ERROR_CLOSED;
            }

            if (!sessionState.mHasSentData && buffer.length > 0) {
                int bytesToRead = Math.min(buffer.length, 10);
                for (int i = 0; i < bytesToRead; i++) {
                    buffer[i] = (byte) (i + 1); // Fill buffer with non-zero data
                }
                sessionState.markDataSent();
                return bytesToRead;
            }

            return READ_STATUS_EOF;
        }

        @Override
        public boolean stopHapticGeneratorStream(long sessionId, int vibratorId) {
            mStopHapticStreamCount++;
            if (!hasCapability(IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                return false;
            }

            FakeNativeHapticSessionState sessionState = mHapticGeneratorSessions.get(sessionId);
            return sessionState != null && sessionState.stopStream();
        }

        private void scheduleCallback(int vibratorId, long vibrationId, long stepId,
                int durationMs) {
            mVibratorHelpers.get(vibratorId).scheduleVibrationCallback(mVibratorCallbacks,
                    vibratorId, vibrationId, stepId, durationMs);
        }
    }

    /** Provides fake implementation of {@link IVibratorManager} for testing. */
    public final class FakeVibratorManager extends IVibratorManager.Stub {
        @Override
        public int getCapabilities() throws RemoteException {
            return (int) mCapabilities;
        }

        @Override
        public int[] getVibratorIds() throws RemoteException {
            return mVibratorIds;
        }

        @Override
        public IVibrator getVibrator(int vibratorId) throws RemoteException {
            return null;
        }

        @Override
        public void prepareSynced(int[] vibratorIds) throws RemoteException {
            if (mPrepareSyncedShouldFail) {
                throw new RemoteException();
            }
            mPrepareSyncedCount++;
            if (!hasCapability(IVibratorManager.CAP_SYNC)) {
                throw new UnsupportedOperationException();
            }
            if (!areVibratorIdsValid(vibratorIds)) {
                throw new IllegalArgumentException();
            }
        }

        @Override
        public void triggerSynced(IVibratorCallback callback) throws RemoteException {
            if (callback != null) {
                throw new IllegalArgumentException("HAL java client should not receive callbacks");
            }
            if (mTriggerSyncedShouldFail) {
                throw new RemoteException();
            }
            mTriggerSyncedCount++;
            if (!hasCapability(IVibratorManager.CAP_SYNC)) {
                throw new UnsupportedOperationException();
            }
            mLastTriggerSyncedCallback = callback;
        }

        @Override
        public void cancelSynced() throws RemoteException {
            mCancelSyncedCount++;
            if (!hasCapability(IVibratorManager.CAP_SYNC)) {
                throw new UnsupportedOperationException();
            }
        }

        @Override
        public IVibrationSession startSession(int[] vibratorIds, VibrationSessionConfig config,
                IVibratorCallback callback) throws RemoteException {
            throw new UnsupportedOperationException(
                    "HAL java client should not be used to start sessions");
        }

        @Override
        public void clearSessions() throws RemoteException {
            mClearSessionsCount++;
            if (!hasCapability(IVibratorManager.CAP_START_SESSIONS) && !hasCapability(
                    IVibratorManager.CAP_HAPTIC_GENERATOR)) {
                throw new UnsupportedOperationException();
            }
            endLastSessionAbruptly();
        }

        @Override
        public void setVibrationMetadata(android.hardware.vibrator.VibrationMetadata[] metadata)
                throws RemoteException {
            if (mSetVibrationMetadataShouldFail) {
                throw new RemoteException("Mock HAL failure");
            }
            if (mSetVibrationMetadataIllegalArgument) {
                throw new IllegalArgumentException("Mock invalid metadata");
            }
            if (!hasCapability(IVibratorManager.CAP_CONTEXT_AWARE_VIBRATION)) {
                throw new UnsupportedOperationException(
                        "Context-aware vibrations are not supported");
            }
            mLastSetVibrationMetadata = metadata;
            mSetVibrationMetadataCount++;
        }

        @Override
        public android.hardware.vibrator.HapticGeneratorSession startHapticGeneratorSession(
                int[] vibratorIds,
                HapticGeneratorConfig config, IVibratorCallback callback) throws RemoteException {
            throw new UnsupportedOperationException(
                    "HAL java client should not be used to start haptic generator sessions");
        }

        @Override
        public int getInterfaceVersion() {
            return IVibratorManager.VERSION;
        }

        @Override
        public String getInterfaceHash() {
            return IVibratorManager.HASH;
        }
    }

    /** Provides fake implementation of {@link IVibrationSession} for testing. */
    public final class FakeVibrationSession extends IVibrationSession.Stub {
        private final IBinder mToken;
        private final IVibratorCallback mCallback;

        public FakeVibrationSession(Runnable callback) {
            mToken = new Binder();
            mCallback = new FakeVibratorCallback(callback);
        }

        @Override
        public IBinder asBinder() {
            return mToken;
        }

        @Override
        public void close() {
            mEndSessionCount++;
            mHandler.postDelayed(this::onComplete, mSessionEndDelayMs);
        }

        @Override
        public void abort() {
            mAbortSessionCount++;
            mHandler.post(this::onComplete);
        }

        @Override
        public int getInterfaceVersion() {
            return IVibrationSession.VERSION;
        }

        @Override
        public String getInterfaceHash() {
            return IVibrationSession.HASH;
        }

        private void onComplete() {
            try {
                mCallback.onComplete();
            } catch (RemoteException e) {
                e.rethrowAsRuntimeException();
            }
        }
    }

    /** Provides fake implementation of {@link IVibratorCallback} for testing. */
    public final class FakeVibratorCallback extends IVibratorCallback.Stub {
        private final Runnable mRunnable;

        public FakeVibratorCallback(Runnable runnable) {
            mRunnable = runnable;
        }

        @Override
        public void onComplete() {
            mHandler.post(mRunnable);
        }

        @Override
        public int getInterfaceVersion() throws RemoteException {
            return IVibratorCallback.VERSION;
        }

        @Override
        public String getInterfaceHash() throws RemoteException {
            return IVibratorCallback.HASH;
        }
    }

    /** Provides fake implementation of {@link VintfUtils.VintfSupplier} for testing. */
    public final class FakeVibratorManagerSupplier extends
            VintfUtils.VintfSupplier<IVibratorManager> {
        private final IBinder mToken;
        private final IVibratorManager mManager;

        public FakeVibratorManagerSupplier(IVibratorManager manager) {
            mToken = new Binder();
            mManager = manager;
        }

        @Nullable
        @Override
        IBinder connectToService() {
            mConnectCount++;
            return mToken;
        }

        @NonNull
        @Override
        IVibratorManager castService(@NonNull IBinder binder) {
            return mManager;
        }
    }
}
