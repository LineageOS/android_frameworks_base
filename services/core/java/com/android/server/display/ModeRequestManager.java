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

package com.android.server.display;

import static android.view.Display.Mode.INVALID_MODE_ID;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.SurfaceControl;

import com.android.graphics.surfaceflinger.flags.Flags;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.display.mode.DisplayModeDirector;
import com.android.server.display.utils.DebugUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages the state of display mode change requests as they propagate through the system.
 */
public class ModeRequestManager {
    public enum RequestStatus {
        IDLE,
        WAITING_FOR_DEVICE_INFO,
        DEVICE_INFO_CREATED,
        WAITING_FOR_MODE_SPECS,
        MODE_SPECS_SET,
        WAITING_FOR_SF,
        WAITING_FOR_HWC
    }
    private final Object mLock = new Object();
    static final String TAG = "ModeRequestManager";

    private static final boolean DEBUG = DebugUtils.isDebuggable(TAG);

    // Maps logical displayId to the current state of its mode request.
    @GuardedBy("mLock")
    private final SparseArray<RequestStatus> mStates = new SparseArray<>();

    @GuardedBy("mLock")
    private final SparseArray<RequestStatus> mPendingStates = new SparseArray<>();

    // Modes requested per displayId
    @GuardedBy("mLock")
    private final SparseArray<Display.Mode> mModes = new SparseArray<>();

    // Store modes requested per displayId
    @GuardedBy("mLock")
    private final SparseArray<Boolean> mStoreModes = new SparseArray<>();

    @GuardedBy("mLock")
    private SparseArray<DisplayInfo> mCachedDisplayInfos = new SparseArray<>();

    @GuardedBy("mLock")
    private final ArraySet<String> mPendingDisplayDevices = new ArraySet<>();
    @GuardedBy("mLock")
    private final SparseArray<PotentialModeRequest> mPendingRequests = new SparseArray<>();

    @GuardedBy("mLock")
    private final Map<DisplayDevice, DisplayModeDirector.DesiredDisplayModeSpecs> mSpecs =
            new HashMap<>();

    @GuardedBy("mLock")
    private final ArraySet<DisplayDevice> mSurfaceFlingerCallbackCache = new ArraySet<>();

    private final HandlerWrapper mHandlerWrapper;
    private static final long MODE_REQUEST_TIMEOUT_MS = 5000;
    private static final long PENDING_REQUESTS_TIMEOUT_MS = 2500;
    private final ModeSetter mModeSetter;
    private final Runnable mPerformTraversalScheduler;

    @GuardedBy("mLock")
    private IBinder mActiveApplyToken;

    private LogicalDisplayGetter mLogicalDisplayGetter;

    private final Runnable mDowngradeRunnable;

    private boolean mDowngradeEnabled =
            com.android.server.display.feature.flags.Flags.atomicModeSetDowngradeEnabled();
    private SparseArray<Display.Mode> mDowngradedModes = new SparseArray<>();
    private SparseIntArray mDowngradeCounter = new SparseIntArray();

    private final boolean mEnabled = Flags.modesetMultiDisplay();
    private volatile boolean mNextRequestReady = false;
    private volatile boolean mIsRollingBack = false;
    private boolean mActiveRequestIsRollback = false;
    @GuardedBy("mLock")
    private boolean mActiveRequestIsGlobal = false;
    @GuardedBy("mLock")
    private Display.Mode mGlobalPriorUserPreferredMode;
    @GuardedBy("mLock")
    private boolean mRestoreGlobalSettingsOnRollback;

    private final SurfaceControl.OnDisplayEventListener mDisplayEventListener =
            new SurfaceControl.OnDisplayEventListener() {
                @Override
                public void onDisplayModeChange(@NonNull IBinder applyToken,
                                               SurfaceControl.ModeChangeResult result) {
                    ModeRequestManager.this.onDisplayModeChange(applyToken, result);
                }
            };

    /**
     * Interface to get the logical display associated with a physical display device.
     */
    @FunctionalInterface
    public interface LogicalDisplayGetter {
        /**
         * Gets the logical display associated with a physical display device.
         */
        LogicalDisplay getDisplayLocked(DisplayDevice displayDevice);
    }

    /**
     * Interface for the action to be taken when a mode request times out.
     */
    @FunctionalInterface
    public interface ModeSetter {
        /**
         * Called to set a batch of requested modes - could be for a rollback, timeout, pending
         * batch flow initiation etc.
         * @param requests mode change requests to be applied
         */
        void setModes(UserPreferredModeRequest[] requests);
    }

    ModeRequestManager(Looper looper, ModeSetter modeSetter, Runnable downgradeRunnable,
                       Runnable performTraversalScheduler) {
        this(new Handler(looper), modeSetter, downgradeRunnable, performTraversalScheduler);
    }

    public void setLogicalDisplayGetter(LogicalDisplayGetter getter) {
        mLogicalDisplayGetter = getter;
    }

    @VisibleForTesting
    ModeRequestManager(Handler dmsHandler, ModeSetter modeSetter, Runnable downgradeRunnable,
                       Runnable performTraversalScheduler) {
        mHandlerWrapper = new HandlerWrapper(dmsHandler, modeSetter, this);
        mModeSetter = modeSetter;
        if (!isDisabled()) {
            SurfaceControl.addDisplayEventListener(mDisplayEventListener);
        }
        mDowngradeRunnable = downgradeRunnable;
        mPerformTraversalScheduler = performTraversalScheduler;
    }

    /**
     * Stores the initial statuses for the requests, their displayIds, requested modes, and original
     * infos
     * @param requests The requests to store and follow the status of
     * @param displays The logical displays os the LogicalDisplayMapper - used to retrieve original
     *                 infos
     * @return true if all the requests were successfully stored, false otherwise
     */
    public boolean onUserPreferredModesRequestedLocked(UserPreferredModeRequest[] requests,
                                                    SparseArray<LogicalDisplay> displays) {
        return onUserPreferredModesRequestedLocked(requests, displays, null);
    }

    /**
     * Stores the initial statuses for the requests, their displayIds, requested modes, original
     * infos, and prior global display mode (if applicable).
     * @param requests The requests to store and follow the status of
     * @param displays The logical displays of the LogicalDisplayMapper - used to retrieve original
     *                 infos
     * @param priorGlobalMode The prior global user preferred mode before this request.
     * @return true if all the requests were successfully stored, false otherwise
     */
    public boolean onUserPreferredModesRequestedLocked(UserPreferredModeRequest[] requests,
                                                    SparseArray<LogicalDisplay> displays,
                                                    @Nullable Display.Mode priorGlobalMode) {
        if (isDisabled()) {
            return false;
        }
        synchronized (mLock) {
            if (hasActiveRequests()) {
                Slog.i(TAG, "A batch request is already in progress. Adding new requests to "
                        + "pending.");
                addNewPendingRequests(requests, priorGlobalMode);
                return true;
            }
            mActiveRequestIsRollback = mIsRollingBack;
            if (!mIsRollingBack) {
                mActiveRequestIsGlobal = false;
            }
            SparseArray<DisplayInfo> originalInfos = new SparseArray<>();
            for (UserPreferredModeRequest request : requests) {
                if (request.mDisplayId == Display.INVALID_DISPLAY) {
                    mActiveRequestIsGlobal = true;
                    if (!mIsRollingBack) {
                        mGlobalPriorUserPreferredMode = priorGlobalMode;
                        mRestoreGlobalSettingsOnRollback = request.mStoreMode;
                    }
                    for (int i = 0; i < displays.size(); i++) {
                        LogicalDisplay display = displays.valueAt(i);
                        int displayId = display.getDisplayIdLocked();
                        if (isRequestInProgress(displayId)) {
                            Slog.w(TAG, "Mode request already in progress for display "
                                    + displayId);
                            return false;
                        }
                        originalInfos.put(displayId, display.getDisplayInfoLocked());
                        mStates.put(displayId, RequestStatus.IDLE);
                        mModes.put(displayId, request.mMode);
                        mStoreModes.put(displayId, request.mStoreMode);
                    }
                } else {
                    if (isRequestInProgress(request.mDisplayId)) {
                        Slog.w(TAG, "Mode request already in progress for display "
                                + request.mDisplayId);
                        return false;
                    }
                    LogicalDisplay display = displays.get(request.mDisplayId);
                    originalInfos.put(request.mDisplayId, display != null
                                    ? display.getDisplayInfoLocked() : null);
                    mStates.put(request.mDisplayId, RequestStatus.IDLE);
                    mModes.put(request.mDisplayId, request.mMode);
                    mStoreModes.put(request.mDisplayId, request.mStoreMode);
                }
            }
            mHandlerWrapper.scheduleTimeout(MODE_REQUEST_TIMEOUT_MS);
            mCachedDisplayInfos = originalInfos;
            mActiveApplyToken = new Binder();
            return true;
        }
    }

    /**
     * Called when the display mode change request has been applied on the hardware level.
     * @param applyToken The token used for applying the display mode change request.
     * @param result The result of the display mode change request given by Hardware Composer.
     */
    public void onDisplayModeChange(@NonNull IBinder applyToken,
                                   SurfaceControl.ModeChangeResult result) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            if (mActiveApplyToken == null || !mActiveApplyToken.equals(applyToken)) {
                Slog.w(TAG, "Invalid apply token for display mode change request. "
                        + "applyToken=" + applyToken + " activeApplyToken="
                        + mActiveApplyToken);
                return;
            }
            mActiveApplyToken = null;
        }
        if (result == SurfaceControl.ModeChangeResult.SUCCESS) {
            Slog.i(TAG, "Display mode change complete with success. Clearing requests.");
            clearRequests();
        } else if (result == SurfaceControl.ModeChangeResult.REJECTED) {
            Slog.d(TAG, "Mode change rejected, starting downgrade");
            startDowngrade();
        } else {
            Slog.d(TAG, "Mode change result = " + result + " canceling request");
            cancelAndRollback();
        }
    }

    /**
     * Clears all requests.
     */
    public void clearRequests() {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            mStates.clear();
            mModes.clear();
            mCachedDisplayInfos.clear();
            mStoreModes.clear();
            mHandlerWrapper.cancelTimeout();
            mSurfaceFlingerCallbackCache.clear();
            mActiveApplyToken = null;
            mSpecs.clear();
            mDowngradedModes.clear();
            mDowngradeCounter.clear();
            mActiveRequestIsRollback = false;
            if (!mIsRollingBack) {
                mActiveRequestIsGlobal = false;
                mGlobalPriorUserPreferredMode = null;
                mRestoreGlobalSettingsOnRollback = false;
            }
        }
        // apply the next pending batch if ready
        if (mNextRequestReady) {
            mNextRequestReady = false;
            addPendingRequestsToFlow();
        }
    }

    /**
     * Removes a display from the batch (e.g. if it was unplugged).
     */
    public void onDisplayRemoved(int displayId) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            mStates.remove(displayId);
            mModes.remove(displayId);
            mCachedDisplayInfos.remove(displayId);
            mStoreModes.remove(displayId);
            mPendingRequests.remove(displayId);

            if (mLogicalDisplayGetter != null) {
                ArrayList<DisplayDevice> devicesToRemove = new ArrayList<>();
                for (DisplayDevice device : mSpecs.keySet()) {
                    LogicalDisplay display = mLogicalDisplayGetter.getDisplayLocked(device);
                    if (display != null && display.getDisplayIdLocked() == displayId) {
                        devicesToRemove.add(device);
                    }
                }
                for (DisplayDevice device : mSurfaceFlingerCallbackCache) {
                    LogicalDisplay display = mLogicalDisplayGetter.getDisplayLocked(device);
                    if (display != null && display.getDisplayIdLocked() == displayId) {
                        if (!devicesToRemove.contains(device)) {
                            devicesToRemove.add(device);
                        }
                    }
                }
                for (DisplayDevice device : devicesToRemove) {
                    mSpecs.remove(device);
                    mSurfaceFlingerCallbackCache.remove(device);
                }
            }
        }
    }

    /**
     * Returns the array of requests which would revert any potential changes made. Clears all
     * requests.
     */
    public UserPreferredModeRequest[] getRollbackData() {
        synchronized (mLock) {
            ArrayList<UserPreferredModeRequest> requests = new ArrayList<>();
            for (int i = 0; i < mStates.size(); i++) {
                if (mStates.valueAt(i).ordinal() >= RequestStatus.DEVICE_INFO_CREATED.ordinal()) {
                    int displayId = mStates.keyAt(i);
                    DisplayInfo originalInfo = mCachedDisplayInfos.get(displayId);
                    Display.Mode originalMode = findMode(originalInfo);
                    boolean storeMode = !mActiveRequestIsGlobal
                            && mStoreModes.get(displayId, false);
                    requests.add(new UserPreferredModeRequest(displayId,
                            originalMode, storeMode));
                }
            }
            return requests.toArray(UserPreferredModeRequest[]::new);
        }
    }

    void startDowngrade() {
        if (!mDowngradeEnabled) {
            cancelAndRollback();
        } else {
            mDowngradeRunnable.run();
        }
    }

    List<Integer> downgradePreferredModesLocked(SparseArray<LogicalDisplay> logicalDisplays) {
        int deviceToDowngradeId = Display.INVALID_DISPLAY;
        DisplayDevice deviceForDowngrade = null;
        Display.Mode modeForDowngrade = null;
        long modeWeightDiff = -1;

        for (int i = 0; i < logicalDisplays.size(); i++) {
            LogicalDisplay logicalDisplay = logicalDisplays.valueAt(i);
            int displayId = logicalDisplay.getDisplayIdLocked();
            DisplayInfo displayInfo = logicalDisplay.getDisplayInfoLocked();
            int displayType = displayInfo.type;

            boolean isEnabled = logicalDisplay.isEnabledLocked();
            if (!isEnabled || displayType != Display.TYPE_EXTERNAL) {
                Slog.d(TAG, "downgrade : display=" + displayId + ";enabled=" + isEnabled
                        + ";type=" + displayType + " : skipping this display");
                continue;
            }

            DisplayDevice displayDevice = logicalDisplay.getPrimaryDisplayDeviceLocked();
            Display.Mode userPreferredMode = displayDevice.getUserPreferredDisplayModeLocked();
            Display.Mode activeMode = displayInfo.getMode();
            Display.Mode currentDowngradedMode;
            float downgradeWeight;
            synchronized (mLock) {
                currentDowngradedMode = mDowngradedModes.get(displayId);
                downgradeWeight =  1f / (mDowngradeCounter.get(displayId, 0) + 1);
            }

            Display.Mode modeToDowngrade;

            if (currentDowngradedMode == null && userPreferredMode == null) {
                Slog.d(TAG, "downgrade : display=" + displayId
                        + " : using active mode for downgrade : mode ="
                        + activeMode);
                modeToDowngrade = activeMode;
            } else if (getModeWeight(currentDowngradedMode) < getModeWeight(userPreferredMode)) {
                Slog.d(TAG, "downgrade : display=" + displayId
                        + " : using downgraded mode for downgrade : mode ="
                        + currentDowngradedMode);
                modeToDowngrade = currentDowngradedMode;
            } else {
                Slog.d(TAG, "downgrade : display=" + displayId
                        + " : using userPreferred mode for downgrade : mode ="
                        + userPreferredMode);
                modeToDowngrade = userPreferredMode;
            }

            Display.Mode[] supportedModes = displayInfo.supportedModes;

            long modeToDowngradeWeight = getModeWeight(modeToDowngrade);
            Display.Mode supportedCandidateMode = null;
            long supportedCandidateDiff = Long.MAX_VALUE;

            // for each display we will try to find mode with lower or same resolution, lower
            // weight and min weight difference.
            for (int j = 0; j < supportedModes.length; j++) {
                Display.Mode candidate = supportedModes[j];
                if (modeToDowngrade.getPhysicalHeight() >= candidate.getPhysicalHeight()
                        && modeToDowngrade.getPhysicalWidth() >= candidate.getPhysicalWidth()
                ) {
                    long candidateDiff = modeToDowngradeWeight - getModeWeight(candidate);
                    if (candidateDiff > 0 && candidateDiff < supportedCandidateDiff) {
                        supportedCandidateMode = candidate;
                        supportedCandidateDiff = candidateDiff;
                    } else if (candidateDiff > 0 && candidateDiff == supportedCandidateDiff
                            && candidate.getRefreshRate()
                            < supportedCandidateMode.getRefreshRate()) {
                        // for same diff modes, select mode with higher resolution (lower rr)
                        supportedCandidateMode = candidate;
                    }
                }
            }

            // scale down diff, so that we are not downgrading same display constantly
            // more downgrades -> lower downgradeWeight
            supportedCandidateDiff = (long) (supportedCandidateDiff * downgradeWeight);

            Slog.d(TAG, "downgrade : display=" + displayId
                    + " : downgrade candidate : mode=" + supportedCandidateMode);
            // max weight diff between displays
            if (supportedCandidateMode != null
                    && (deviceForDowngrade == null
                    || modeWeightDiff < supportedCandidateDiff)) {
                deviceToDowngradeId = displayId;
                deviceForDowngrade = displayDevice;
                modeForDowngrade = supportedCandidateMode;
                modeWeightDiff = supportedCandidateDiff;
            }
        }

        if (deviceForDowngrade != null) {
            Slog.d(TAG, "downgrading : display=" + deviceToDowngradeId
                    + " : downgrade candidate : mode=" + modeForDowngrade);
            synchronized (mLock) {
                mDowngradedModes.put(deviceToDowngradeId, modeForDowngrade);
                mDowngradeCounter.put(
                        deviceToDowngradeId, mDowngradeCounter.get(deviceToDowngradeId, 0) + 1);
                setAllStatuses(RequestStatus.DEVICE_INFO_CREATED);
                updateStatus(deviceToDowngradeId, RequestStatus.WAITING_FOR_DEVICE_INFO, true);
                mActiveApplyToken = new Binder(); // reset the apply token
            }

            deviceForDowngrade.setDowngradedPreferredModeLocked(modeForDowngrade);
            storeMode(deviceToDowngradeId, modeForDowngrade);
            return List.of(deviceToDowngradeId);
        } else {
            Slog.e(TAG, "downgrade failed");
            return List.of();
        }
    }

    private long getModeWeight(Display.Mode mode) {
        if (mode == null) {
            return Long.MAX_VALUE;
        }
        return (long) (mode.getPhysicalWidth() * mode.getPhysicalHeight()
                * Math.ceil(mode.getRefreshRate()));
    }

    private Display.Mode findMode(@Nullable DisplayInfo info) {
        if (info == null) {
            return null;
        }
        int modeId = info.userPreferredModeId;
        if (modeId == INVALID_MODE_ID) {
            return null;
        }
        for (var mode : info.supportedModes) {
            if (mode.getModeId() == modeId) {
                return mode;
            }
        }
        return null;
    }

    /**
     * Called by DisplayManagerService to notify that the display info has been updated.
     *
     * @param displayId The display ID.
     * @param displayInfo The updated DisplayInfo.
     */
    public boolean infoUpdated(int displayId, DisplayInfo displayInfo) {
        return infoUpdated(displayId, id -> displayInfo);
    }

    /**
     * Called by DisplayManagerService to notify that the display info has been updated.
     *
     * @param displayId The display ID, or Display.INVALID_DISPLAY to verify all displays in
     *                  the request.
     * @param displayInfoProvider A provider to fetch DisplayInfo for a given display ID.
     * @return true if the id in info matches the one requested and we can continue with the
     * process. Will break the flow otherwise.
     */
    public boolean infoUpdated(int displayId,
            java.util.function.IntFunction<DisplayInfo> displayInfoProvider) {
        if (isDisabled()) {
            return false;
        }
        if (displayId == Display.INVALID_DISPLAY) {
            int[] displayIds;
            synchronized (mLock) {
                int size = mStates.size();
                displayIds = new int[size];
                for (int i = 0; i < size; i++) {
                    displayIds[i] = mStates.keyAt(i);
                }
            }
            DisplayInfo[] displayInfos = new DisplayInfo[displayIds.length];
            for (int i = 0; i < displayIds.length; i++) {
                displayInfos[i] = displayInfoProvider.apply(displayIds[i]);
            }
            synchronized (mLock) {
                boolean success = true;
                for (int i = 0; i < displayIds.length; i++) {
                    int id = displayIds[i];
                    if (mStates.indexOfKey(id) >= 0) {
                        DisplayInfo displayInfo = displayInfos[i];
                        if (!infoUpdatedLocked(id, displayInfo)) {
                            success = false;
                        }
                    }
                }
                return success;
            }
        } else {
            boolean containsDisplay;
            synchronized (mLock) {
                containsDisplay = mStates.indexOfKey(displayId) >= 0;
            }
            if (!containsDisplay) {
                return false;
            }
            DisplayInfo displayInfo = displayInfoProvider.apply(displayId);
            synchronized (mLock) {
                if (mStates.indexOfKey(displayId) < 0) {
                    return false;
                }
                return infoUpdatedLocked(displayId, displayInfo);
            }
        }
    }

    @GuardedBy("mLock")
    private boolean infoUpdatedLocked(int displayId, DisplayInfo displayInfo) {
        Display.Mode downgradedMode = mDowngradedModes.get(displayId);
        Display.Mode requestedMode = downgradedMode != null ? downgradedMode
                : mModes.get(displayId);
        int requestedModeId = requestedMode == null ? Display.Mode.INVALID_MODE_ID
                : requestedMode.getModeId();
        if (displayInfo != null && requestedModeId == displayInfo.userPreferredModeId) {
            updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);
            return true;
        } else {
            Slog.w(TAG, "Mismatch between info and expected mode id. Clearing the"
                    + " requests");
            return false;
        }
    }

    /**
     * Stores the display which will potentially become a part of a batched request
     */
    public void onDisplayConnected(String uniqueId) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            mPendingDisplayDevices.add(uniqueId);
        }
    }

    /**
     * Stores the DisplayInfo which will potentially become a part of a batched request, maps to
     * already recorded unique device ID
     * @param deviceUniqueId The unique ID of the device
     * @param info The DisplayInfo to store
     */
    public void mapAddedLogicalDisplay(String deviceUniqueId, DisplayInfo info) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            if (mPendingDisplayDevices.contains(deviceUniqueId)) {
                mPendingRequests.put(info.displayId, new PotentialModeRequest(info.displayId,
                        /* mode= */ null, /* storeMode= */ false, info));
                mHandlerWrapper.scheduleInfoAddition(PENDING_REQUESTS_TIMEOUT_MS);
                mPendingStates.put(info.displayId, RequestStatus.WAITING_FOR_MODE_SPECS);
            }
        }
    }

    /**
     * Adds a display to the flow which is (recently) enabled
     * @param displayId Logical display ID
     * @param info The DisplayInfo to store
     */
    public void addEnabledDisplay(int displayId, DisplayInfo info) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            if (mPendingRequests.indexOfKey(displayId) < 0 && mStates.indexOfKey(displayId) < 0) {
                mPendingRequests.put(displayId, new PotentialModeRequest(displayId,
                        /* mode= */ null, /* storeMode= */ false, info));
                mHandlerWrapper.scheduleInfoAddition(PENDING_REQUESTS_TIMEOUT_MS);
                mPendingStates.put(displayId, RequestStatus.WAITING_FOR_MODE_SPECS);
            }
        }
    }

    /**
     * Updates the status of a display mode request after the votes are set.
     */
    public void votesReady(int displayId, int userPreferredModeId) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            Display.Mode downgradedMode = mDowngradedModes.get(displayId);
            Display.Mode requestedMode = downgradedMode != null ? downgradedMode
                    : mModes.get(displayId);
            int requestedModeId = requestedMode == null ? Display.Mode.INVALID_MODE_ID
                    : requestedMode.getModeId();
            if (requestedModeId != userPreferredModeId) {
                return;
            }
            updateStatus(displayId, RequestStatus.WAITING_FOR_MODE_SPECS);
        }
    }

    /**
     * Updates the status of a display mode request after the overlay is ready (since it does not
     * use specs to update modes)
     * @param userPreferredModeId The user preferred mode id that the overlay is setting
     */
    public void overlayReady(int userPreferredModeId) {
        if (isDisabled()) {
            return;
        }
        // since we can guarantee that modes are unique for a display, if we can find a mode id in
        // the modes in progress, we can say that display has an update in progress
        for (int i = 0; i < mModes.size(); i++) {
            Display.Mode mode = mModes.valueAt(i);
            if ((mode != null) && (mode.getModeId() == userPreferredModeId)) {
                synchronized (mLock) {
                    updateStatus(mModes.keyAt(i), RequestStatus.WAITING_FOR_MODE_SPECS);
                }
            }

        }
    }

    /**
     * Called when the mode and frame rate overrides have changed (or skipped).
     * @param displayDevice the physical device awaiting logical display update
     * @param hasChanges true if there were actual changes, false otherwise
     */
    public void onModeAndFrameRateOverridesChanged(DisplayDevice displayDevice,
                                                    boolean hasChanges) {
        if (isDisabled()) {
            return;
        }
        if (mLogicalDisplayGetter == null) {
            return;
        }
        LogicalDisplay display = mLogicalDisplayGetter.getDisplayLocked(displayDevice);
        synchronized (mLock) {
            if (hasChanges) {
                mSurfaceFlingerCallbackCache.add(displayDevice);
            } else {
                if (display != null) {
                    int displayId = display.getDisplayIdLocked();
                    if (mStates.contains(displayId)
                            && mStates.get(displayId) == RequestStatus.WAITING_FOR_SF) {
                        mStates.remove(displayId);
                    }
                }
            }
        }
    }

    /**
     * Updates the status of a display mode request after the mode and frame rate overrides are set
     * by SurfaceFlinger.
     * @param displayId The displayId of the request
     * @param displayInfo The display info to be updated
     */
    public boolean onLogicalDisplayUpdated(int displayId, DisplayInfo displayInfo,
                                        DisplayDevice displayDevice) {
        if (isDisabled()) {
            return false;
        }
        synchronized (mLock) {
            if (!mSurfaceFlingerCallbackCache.contains(displayDevice)
                    || !mStates.contains(displayId)
                    || mStates.get(displayId) != RequestStatus.WAITING_FOR_SF) {
                return false;
            }

            if (displayInfo != null
                    && displayInfo.modeId != displayDevice.getDisplayDeviceInfoLocked().modeId) {
                Slog.w(TAG, "Logical display updated, but not in sync with the physical display yet"
                        + ", waiting for the next update call.");
                return false;
            }
            Slog.i(TAG, "Logical display updated. Caching DisplayInfo containing new changes.");

            mSurfaceFlingerCallbackCache.remove(displayDevice);
            updateStatus(displayId, RequestStatus.WAITING_FOR_HWC);
            mCachedDisplayInfos.put(displayId, displayInfo);
            return true;
        }
    }

    /**
     * Updates the status of a display mode request after the mode specs are set. This is the final
     * state.
     * @param displayId The displayId of the request
     */
    boolean onSpecsSet(int displayId, DisplayModeDirector.DesiredDisplayModeSpecs specs) {
        if (isDisabled()) {
            return false;
        }
        if (specs.baseModeId <= 0) {
            return false;
        }
        synchronized (mLock) {
            if (getStatus(displayId) == RequestStatus.WAITING_FOR_MODE_SPECS) {
                updateStatus(displayId, RequestStatus.MODE_SPECS_SET);
                return true;
            }
            if (mPendingStates.get(displayId) == RequestStatus.WAITING_FOR_MODE_SPECS) {
                mPendingStates.put(displayId, RequestStatus.MODE_SPECS_SET);
                return true;
            }
        }
        return false;
    }

    void waitingForDeviceInfo(int displayId) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            if (displayId == Display.INVALID_DISPLAY) {
                // Apply to all displays in this global request
                for (int i = 0; i < mStates.size(); i++) {
                    int id = mStates.keyAt(i);
                    if (getStatus(id) == RequestStatus.IDLE) {
                        updateStatus(id, RequestStatus.WAITING_FOR_DEVICE_INFO);
                    }
                }
            } else {
                if (getStatus(displayId) == RequestStatus.IDLE) {
                    updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
                }
            }
        }
    }

    void storeMode(int displayId, Display.Mode mode) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            mModes.put(displayId, mode);
        }
    }

    /**
     * Updates the status for a specific display.
     */
    @VisibleForTesting
    void updateStatus(int displayId, RequestStatus newStatus) {
        updateStatus(displayId, newStatus, false);
    }

    private void updateStatus(int displayId, RequestStatus newStatus, boolean skipValidation) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            RequestStatus oldStatus = mStates.get(displayId);
            if (skipValidation) {
                mStates.put(displayId, newStatus);
                if (DEBUG) {
                    Slog.i(TAG, "Display " + displayId + " state: " + oldStatus + " -> "
                            + newStatus + " (no validation)");
                }
            } else if (oldStatus == null && newStatus == RequestStatus.IDLE) {
                mStates.put(displayId, newStatus);
                if (DEBUG) {
                    Slog.i(TAG, "Display " + displayId + " state: null -> " + newStatus);
                }
            } else if (oldStatus != null && oldStatus.ordinal() + 1 == newStatus.ordinal()) {
                mStates.put(displayId, newStatus);
                if (DEBUG) {
                    Slog.i(TAG, "Display " + displayId + " state: " + oldStatus + " -> "
                            + newStatus);
                }
            } else {
                if (DEBUG) {
                    Slog.w(TAG, "Invalid request to switch states for display: " + displayId
                            + " state: " + oldStatus + " -> " + newStatus);
                }
            }
        }
    }

    /**
     * Returns the current status of a display mode request.
     */
    RequestStatus getStatus(int displayId) {
        if (isDisabled()) {
            return null;
        }
        synchronized (mLock) {
            RequestStatus status = mStates.get(displayId);
            return status != null ? status : RequestStatus.IDLE;
        }
    }

    /**
     * Returns true if there is an active request for the given display.
     */
    boolean isRequestInProgress(int displayId) {
        if (isDisabled()) {
            return false;
        }
        synchronized (mLock) {
            return mStates.indexOfKey(displayId) >= 0;
        }
    }

    /**
     * Returns true if there is an active request for the given display device.
     */
    boolean isRequestInProgress(DisplayDevice device) {
        if (isDisabled() || (mLogicalDisplayGetter == null)) {
            return false;
        }
        LogicalDisplay logicalDisplay = mLogicalDisplayGetter.getDisplayLocked(device);
        if (logicalDisplay == null) {
            return false;
        }
        int displayId = logicalDisplay.getDisplayIdLocked();
        synchronized (mLock) {
            return mStates.indexOfKey(displayId) >= 0;
        }
    }

    /**
     * Returns true if there is a request with one of the modes from the list in progress.
     * Same behavior as isRequestInProgress since we can guarantee that modes are unique for
     * different displays.
     * @param modes The modes to check for
     */
    boolean shouldPostponeModeSpecsUpdate(SparseArray<LocalDisplayAdapter.DisplayModeRecord> modes,
                                          String deviceId) {
        if (isDisabled()) {
            return false;
        }
        synchronized (mLock) {
            // already received request on hotplug or reboot for this device, so will be in progress
            // soon.
            if (mPendingDisplayDevices.contains(deviceId)) {
                return true;
            }
            for (int i = 0; i < modes.size(); i++) {
                LocalDisplayAdapter.DisplayModeRecord mode = modes.valueAt(i);
                if (mModes.indexOfValue(mode.mMode) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    void setSpecs(int displayId, DisplayDevice device,
                  DisplayModeDirector.DesiredDisplayModeSpecs specs) {
        if (isDisabled()) {
            return;
        }
        if (specs.baseModeId <= 0) {
            return;
        }
        synchronized (mLock) {
            updateStatus(displayId, RequestStatus.MODE_SPECS_SET);
            mSpecs.put(device, specs);
        }
    }

    Map<DisplayDevice, DisplayModeDirector.DesiredDisplayModeSpecs> getSpecs() {
        if (isDisabled()) {
            return null;
        }
        synchronized (mLock) {
            return Map.copyOf(mSpecs);
        }
    }

    /**
     * Returns true if there are any active requests.
     */
    boolean hasActiveRequests() {
        if (isDisabled()) {
            return false;
        }
        synchronized (mLock) {
            return mStates.size() > 0;
        }
    }

    /**
     * Checks if all displays in a batch have reached a specific status.
     */
    boolean allDisplaysReachedStatus(RequestStatus expectedStatus) {
        if (isDisabled() || !hasActiveRequests()) {
            return false;
        }
        synchronized (mLock) {
            for (int i = 0; i < mStates.size(); i++) {
                RequestStatus actualStatus = mStates.valueAt(i);
                if (expectedStatus != actualStatus) {
                    return false;
                }
            }
        }
        return true;
    }

    DisplayInfo getDisplayInfo(int displayId, DisplayInfo defaultDisplayInfo) {
        synchronized (mLock) {
            RequestStatus currentStatus = mStates.get(displayId);
            if (currentStatus == null || currentStatus == RequestStatus.IDLE) {
                return defaultDisplayInfo;
            } else {
                DisplayInfo cachedInfo = mCachedDisplayInfos.get(displayId);
                return cachedInfo != null ? cachedInfo : defaultDisplayInfo;
            }
        }
    }

    void addNewPendingRequests(UserPreferredModeRequest[] requests) {
        addNewPendingRequests(requests, null);
    }

    void addNewPendingRequests(UserPreferredModeRequest[] requests,
            @Nullable Display.Mode priorGlobalMode) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            for (UserPreferredModeRequest request : requests) {
                if (request.mDisplayId == Display.INVALID_DISPLAY && !mIsRollingBack) {
                    mGlobalPriorUserPreferredMode = priorGlobalMode;
                    mRestoreGlobalSettingsOnRollback = request.mStoreMode;
                    mActiveRequestIsGlobal = true;
                }
                mPendingRequests.put(request.mDisplayId, new PotentialModeRequest(
                        request.mDisplayId, request.mMode, request.mStoreMode, /* info= */ null));
            }
            mHandlerWrapper.scheduleInfoAddition(PENDING_REQUESTS_TIMEOUT_MS);
        }
    }

    IBinder getActiveApplyToken() {
        synchronized (mLock) {
            return mActiveApplyToken;
        }
    }

    private void addPendingRequestsToFlow() {
        if (isDisabled()) {
            return;
        }
        if (hasActiveRequests()) {
            // wait until the current requests finish processing
            mNextRequestReady = true;
            return;
        }
        ArrayList<UserPreferredModeRequest> newRequests = new ArrayList<>();
        SparseArray<PotentialModeRequest> requestsWithInfo = new SparseArray<>();
        synchronized (mLock) {
            for (int i = 0; i < mPendingRequests.size(); i++) {
                PotentialModeRequest modeRequest = mPendingRequests.valueAt(i);
                if (modeRequest.mInfo != null) {
                    requestsWithInfo.put(mPendingRequests.keyAt(i), modeRequest);
                } else {
                    newRequests.add(new UserPreferredModeRequest(modeRequest.mDisplayId,
                            modeRequest.mMode, modeRequest.mStoreMode));
                }
            }
            mPendingRequests.clear();
            mPendingDisplayDevices.clear();
            mDowngradedModes.clear();
            if (requestsWithInfo.size() == 0) {
                mPendingStates.clear();
            }
        }
        if (!newRequests.isEmpty()) {
            mModeSetter.setModes(newRequests.toArray(UserPreferredModeRequest[]::new));
        }
        if (requestsWithInfo.size() > 0) {
            addDisplaysWithInfoToFlow(requestsWithInfo);
        }
        // triggering perform traversal in case specs were sent and ignored in pending state
        mPerformTraversalScheduler.run();
    }

    private void addDisplaysWithInfoToFlow(SparseArray<PotentialModeRequest> requests) {
        synchronized (mLock) {
            for (int i = 0; i < requests.size(); i++) {
                PotentialModeRequest modeRequest = requests.valueAt(i);
                mStates.put(modeRequest.mDisplayId,
                        mPendingStates.contains(modeRequest.mDisplayId)
                                ? mPendingStates.get(modeRequest.mDisplayId)
                                : RequestStatus.WAITING_FOR_MODE_SPECS);
                mPendingStates.remove(modeRequest.mDisplayId);
                mCachedDisplayInfos.put(modeRequest.mDisplayId, modeRequest.mInfo);
            }
            if (mActiveApplyToken == null) {
                mActiveApplyToken = new Binder();
            }
            mPendingStates.clear();
            mHandlerWrapper.scheduleTimeout(MODE_REQUEST_TIMEOUT_MS);
        }
    }

    void cancelAndRollback() {
        if (!hasActiveRequests()) {
            return;
        }
        synchronized (mLock) {
            mActiveApplyToken = null;
        }
        mHandlerWrapper.rollbackNow();
    }

    void onSpecsSentToSf() {
        setAllStatuses(RequestStatus.WAITING_FOR_SF);
    }

    private void setAllStatuses(RequestStatus status) {
        if (isDisabled()) {
            return;
        }
        synchronized (mLock) {
            for (int i = 0; i < mStates.size(); i++) {
                updateStatus(mStates.keyAt(i), status);
            }
            mSpecs.clear();
        }
    }

    boolean isRollingBack() {
        return mIsRollingBack;
    }

    boolean isGlobalRequestInProgress() {
        synchronized (mLock) {
            return mActiveRequestIsGlobal;
        }
    }

    Display.Mode getGlobalPriorUserPreferredMode() {
        synchronized (mLock) {
            return mGlobalPriorUserPreferredMode;
        }
    }

    boolean shouldRestoreGlobalSettingsOnRollback() {
        synchronized (mLock) {
            return mRestoreGlobalSettingsOnRollback;
        }
    }

    boolean isDisabled() {
        return !mEnabled;
    }

    private class HandlerWrapper {
        private final Handler mDmsHandler;
        private final ModeSetter mModeSetter;
        private final ModeRequestManager mModeRequestManager;

        private final Runnable mInfoAdditionRunner;

        // Executes the onTimeoutAction provided by DMS.
        private final Runnable mTimeoutRunner;

        HandlerWrapper(Handler dmsHandler, ModeSetter modeSetter,
                       ModeRequestManager modeRequestManager) {
            mDmsHandler = dmsHandler;
            mModeSetter = modeSetter;
            mTimeoutRunner = () -> {
                Slog.i(TAG, "DmsHandlerWrapper: Timeout triggered, executing onTimeoutAction.");
                synchronized (mLock) {
                    if (mActiveRequestIsRollback) {
                        Slog.w(TAG, "Timeout triggered during rollback! Clearing requests.");
                        modeRequestManager.clearRequests();
                        return;
                    }
                }
                ModeRequestManager.UserPreferredModeRequest[] rollbackData =
                        getRollbackData().clone();
                mIsRollingBack = true;
                try {
                    modeRequestManager.clearRequests();
                    mModeSetter.setModes(rollbackData);
                } finally {
                    mIsRollingBack = false;
                    synchronized (mLock) {
                        mActiveRequestIsGlobal = false;
                        mGlobalPriorUserPreferredMode = null;
                        mRestoreGlobalSettingsOnRollback = false;
                    }
                }
            };
            mModeRequestManager = modeRequestManager;
            mInfoAdditionRunner = () -> {
                Slog.i(TAG, "DmsHandlerWrapper: Adding pending infos to flow.");
                mModeRequestManager.addPendingRequestsToFlow();
            };
        }

        void scheduleInfoAddition(long delayMillis) {
            mDmsHandler.removeCallbacks(mInfoAdditionRunner);
            mDmsHandler.postDelayed(mInfoAdditionRunner, delayMillis);
        }

        void cancelTimeout() {
            mDmsHandler.removeCallbacks(mTimeoutRunner);
        }

        void scheduleTimeout(long delayMillis) {
            mDmsHandler.removeCallbacks(mTimeoutRunner);
            mDmsHandler.postDelayed(mTimeoutRunner, delayMillis);
        }

        void rollbackNow() {
            Slog.i(TAG, "DmsHandlerWrapper: Manually running onTimeoutAction now.");
            mDmsHandler.removeCallbacks(mTimeoutRunner);
            synchronized (mLock) {
                if (mActiveRequestIsRollback) {
                    Slog.w(TAG, "rollbackNow triggered during rollback! Clearing requests.");
                    mModeRequestManager.clearRequests();
                    return;
                }
            }
            UserPreferredModeRequest[] rollbackData = getRollbackData().clone();
            mIsRollingBack = true;
            try {
                mModeRequestManager.clearRequests();
                if (rollbackData.length > 0) {
                    mModeSetter.setModes(rollbackData);
                }
            } finally {
                mIsRollingBack = false;
                synchronized (mLock) {
                    mActiveRequestIsGlobal = false;
                    mGlobalPriorUserPreferredMode = null;
                    mRestoreGlobalSettingsOnRollback = false;
                }
            }
        }
    }

    static class UserPreferredModeRequest {
        int mDisplayId;
        @Nullable Display.Mode mMode;
        boolean mStoreMode;

        UserPreferredModeRequest(int displayId, @Nullable Display.Mode mode, boolean storeMode) {
            mDisplayId = displayId;
            mMode = mode;
            mStoreMode = storeMode;
        }
    }

    private static class PotentialModeRequest {
        final int mDisplayId;
        @Nullable
        final Display.Mode mMode;
        final boolean mStoreMode;
        @Nullable
        final DisplayInfo mInfo;

        PotentialModeRequest(int displayId, @Nullable Display.Mode mode, boolean storeMode,
                              @Nullable DisplayInfo info) {
            mDisplayId = displayId;
            mMode = mode;
            mStoreMode = storeMode;
            mInfo = info;
        }
    }
}

