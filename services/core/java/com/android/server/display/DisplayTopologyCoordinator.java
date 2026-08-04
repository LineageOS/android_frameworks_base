/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static com.android.server.display.DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY;

import android.annotation.Nullable;
import android.hardware.display.DisplayTopology;
import android.hardware.display.DisplayTopologyGraph;
import android.os.Trace;
import android.util.IndentingPrintWriter;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.display.feature.flags.Flags;

import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Manages the relative placement (topology) of extended displays. Responsible for updating and
 * persisting the topology.
 */
class DisplayTopologyCoordinator {
    private static final String TAG = "DisplayTopologyCoordinator";

    @Nullable
    private static String getUniqueId(DisplayInfo info) {
        if (info.displayId == Display.DEFAULT_DISPLAY && info.type == Display.TYPE_INTERNAL) {
            return "internal";
        }
        return info.uniqueId;
    }

    // Persistent data store for display topologies.
    @GuardedBy("mSyncRoot")
    private final DisplayTopologyStoreManager mTopologyStoreManager;

    // The default position provider must be lazy (IntSupplier) because the resource value
    // config_defaultExternalDisplayPosition can change at runtime (e.g., due to Runtime
    // Resource Overlays or configuration updates). Evaluating it statically at construction
    // time would cache a stale value.
    private final IntSupplier mDefaultPositionProvider;

    @GuardedBy("mSyncRoot")
    private DisplayTopology mTopology;

    @GuardedBy("mSyncRoot")
    private final Map<String, Integer> mUniqueIdToDisplayIdMapping = new HashMap<>();

    @GuardedBy("mSyncRoot")
    private final SparseArray<String> mDisplayIdToUniqueIdMapping = new SparseArray<>();

    /**
     * Check if extended displays are allowed. If not, a topology is not needed.
     */
    private final BooleanSupplier mIsExtendedDisplayAllowed;

    /**
     * Check if the default display should be included in the topology when there are other displays
     * present. If not, remove the default when another display is added, and add the default
     * display back to the topology when all other displays are removed.
     */
    private final BooleanSupplier mShouldIncludeDefaultDisplayInTopology;

    /**
     * Callback used to send topology updates.
     * Should be invoked from the corresponding executor.
     * A copy of the topology should be sent that will not be modified by the system.
     */
    private final Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> mOnTopologyChangedCallback;
    private final Executor mTopologyChangeExecutor;
    private final DisplayManagerService.SyncRoot mSyncRoot;
    private final Runnable mTopologySavedCallback;
    private final DisplayManagerService.DisplayInfoProvider mDisplayInfoProvider;
    private final DisplayManagerService.DisplayDeviceInfoProvider mDisplayDeviceInfoProvider;

    DisplayTopologyCoordinator(BooleanSupplier isExtendedDisplayAllowed,
            IntSupplier defaultPositionProvider,
            BooleanSupplier shouldIncludeDefaultDisplayInTopology,
            Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
            Executor topologyChangeExecutor, DisplayManagerService.SyncRoot syncRoot,
            Runnable topologySavedCallback,
            DisplayManagerService.DisplayInfoProvider displayInfoProvider,
            DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
        this(new Injector(), isExtendedDisplayAllowed, defaultPositionProvider,
                shouldIncludeDefaultDisplayInTopology,
                onTopologyChangedCallback, topologyChangeExecutor, syncRoot, topologySavedCallback,
                displayInfoProvider, displayDeviceInfoProvider);
    }

    @VisibleForTesting
    DisplayTopologyCoordinator(Injector injector, BooleanSupplier isExtendedDisplayAllowed,
            IntSupplier defaultPositionProvider,
            BooleanSupplier shouldIncludeDefaultDisplayInTopology,
            Consumer<Pair<DisplayTopology, DisplayTopologyGraph>> onTopologyChangedCallback,
            Executor topologyChangeExecutor, DisplayManagerService.SyncRoot syncRoot,
            Runnable topologySavedCallback,
            DisplayManagerService.DisplayInfoProvider displayInfoProvider,
            DisplayManagerService.DisplayDeviceInfoProvider displayDeviceInfoProvider) {
        mDefaultPositionProvider = defaultPositionProvider;
        mTopology = injector.getTopology();
        mTopology.setDefaultPosition(mDefaultPositionProvider.getAsInt());
        mIsExtendedDisplayAllowed = isExtendedDisplayAllowed;
        mShouldIncludeDefaultDisplayInTopology = shouldIncludeDefaultDisplayInTopology;
        mOnTopologyChangedCallback = onTopologyChangedCallback;
        mTopologyChangeExecutor = topologyChangeExecutor;
        mSyncRoot = syncRoot;
        mTopologyStoreManager = injector.createTopologyStoreManager(
                mDisplayIdToUniqueIdMapping, mUniqueIdToDisplayIdMapping);
        mTopologySavedCallback = topologySavedCallback;
        mDisplayInfoProvider = displayInfoProvider;
        mDisplayDeviceInfoProvider = displayDeviceInfoProvider;
    }

    /**
     * Add a display to the topology.
     * @param info The display info
     */
    void onDisplayAdded(DisplayInfo info) {
        if (!isDisplayAllowedInTopology(info, /* shouldLog= */ true)) {
            return;
        }
        boolean isTopologySaved = false;
        synchronized (mSyncRoot) {
            addDisplayIdMappingLocked(info);
            int currentDefaultPosition = mDefaultPositionProvider.getAsInt();
            mTopology.setDefaultPosition(currentDefaultPosition);
            mTopology.addDisplay(
                    info.displayId, info.logicalWidth, info.logicalHeight, info.logicalDensityDpi);
            Slog.i(TAG, "Display " + info.displayId + " added, new topology: " + mTopology);

            // If the default display should not be included in the topology, then when a
            // non-default display is added, remove the default display from the topology.
            if (info.displayId != Display.DEFAULT_DISPLAY
                    && !mShouldIncludeDefaultDisplayInTopology.getAsBoolean()
                    && mTopology.hasMultipleDisplays()
                    && mTopology.containsDisplay(Display.DEFAULT_DISPLAY)) {
                onDisplayRemoved(Display.DEFAULT_DISPLAY);
                // onDisplayRemoved will send the update, so no need to send it here.
            } else {
                if (!restoreAndApplyTopologyLocked()) {
                    // Save this topology for consistent use in the future.
                    isTopologySaved = mTopologyStoreManager.saveTopology(mTopology);
                }
                sendTopologyUpdateLocked();
            }
        }
        if (isTopologySaved) {
            mTopologySavedCallback.run();
        }
    }

    /**
     * Update the topology with display changes.
     * @param info The new display info
     */
    void onDisplayChanged(DisplayInfo info) {
        if (!isDisplayAllowedInTopology(info)) {
            return;
        }
        boolean topologySaved = false;
        synchronized (mSyncRoot) {
            boolean topologyUpdated = mTopology.updateDisplay(info.displayId, info.logicalWidth,
                    info.logicalHeight, info.logicalDensityDpi);

            boolean topologyRestored = false;
            boolean mappingUpdated = false;
            String uniqueId = getUniqueId(info);
            String oldUniqueId = mDisplayIdToUniqueIdMapping.get(info.displayId);
            if (uniqueId != null && oldUniqueId != null && !uniqueId.equals(oldUniqueId)) {
                addDisplayIdMappingLocked(info);
                mappingUpdated = true;

                // Restore the displays' positions by unique ID
                topologyRestored = restoreAndApplyTopologyLocked();
            }

            if ((topologyUpdated || mappingUpdated) && !topologyRestored) {
                // Save this topology for consistent use in the future.
                topologySaved = mTopologyStoreManager.saveTopology(mTopology);
            }

            if (topologyUpdated || topologyRestored) {
                sendTopologyUpdateLocked();
            }
        }
        if (topologySaved) {
            mTopologySavedCallback.run();
        }
    }

    /**
     * Remove a display from the topology.
     * @param displayId The logical display ID
     */
    void onDisplayRemoved(int displayId) {
        boolean isTopologySaved = false;
        synchronized (mSyncRoot) {
            if (mTopology.removeDisplay(displayId)) {
                Slog.i(TAG, "Display " + displayId + " removed, new topology: " + mTopology);
                removeDisplayIdMappingLocked(displayId);

                // If the default display should not be included in the topology, then when all
                // non-default displays are removed, add the default display back to the topology.
                if (displayId != Display.DEFAULT_DISPLAY
                        && !mShouldIncludeDefaultDisplayInTopology.getAsBoolean()
                        && mTopology.isEmpty()) {
                    onDisplayAdded(mDisplayInfoProvider.get(Display.DEFAULT_DISPLAY));
                    // onDisplayAdded will send the update, so no need to send it here.
                } else {
                    if (!restoreAndApplyTopologyLocked()) {
                        // Save this topology for consistent use in the future.
                        isTopologySaved = mTopologyStoreManager.saveTopology(mTopology);
                    }
                    sendTopologyUpdateLocked();
                }
            }
        }
        if (isTopologySaved) {
            mTopologySavedCallback.run();
        }
    }

    /**
     * Loads topologies from the persistent topology store.
     * User topologies should be loaded separately using {@link #reloadUserTopologies}.
     */
    void loadTopologies() {
        synchronized (mSyncRoot) {
            mTopologyStoreManager.loadTopologies();
        }
    }

    /**
     * Loads user topologies from the persistent topology store for the given userId.
     * @param userId the user id, same as returned from
     *              {@link android.app.ActivityManagerInternal#getCurrentUserId()}.
     * @param isUserSwitching whether the id of the user is currently switching.
     */
    void reloadUserTopologies(int userId, boolean isUserSwitching) {
        boolean isTopologySaved = false;
        synchronized (mSyncRoot) {
            if (!mTopologyStoreManager.reloadUserTopologies(userId)) {
                return;
            }
            boolean isTopologyRestored = restoreAndApplyTopologyLocked();
            if (isTopologyRestored) {
                sendTopologyUpdateLocked();
            }
            if (isUserSwitching && !isTopologyRestored) {
                // During user switch, if topology is not restored - last user topology is the
                // good initial guess. Save this topology for consistent use in the future.
                isTopologySaved = mTopologyStoreManager.saveTopology(mTopology);
            }
        }

        if (isTopologySaved) {
            mTopologySavedCallback.run();
        }
    }

    /**
     * @return A deep copy of the topology.
     */
    DisplayTopology getTopology() {
        synchronized (mSyncRoot) {
            return mTopology.copy();
        }
    }

    void setTopology(DisplayTopology topology) {
        final boolean isTopologySaved;
        synchronized (mSyncRoot) {
            Trace.traceBegin(Trace.TRACE_TAG_POWER, "setTopology");
            try {
                verifyRearrangement(mTopology, topology);
                topology.setDefaultPosition(mDefaultPositionProvider.getAsInt());
                topology.normalize();
                mTopology = topology;
                sendTopologyUpdateLocked();
                isTopologySaved = mTopologyStoreManager.saveTopology(mTopology);
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_POWER);
            }
        }

        if (isTopologySaved) {
            mTopologySavedCallback.run();
        }
    }

    /**
     * Print the object's state and debug information into the given stream.
     * @param pw The stream to dump information to.
     */
    void dump(PrintWriter pw) {
        pw.println("Display Topology Coordinator:");
        pw.println("----------------------------------------");
        IndentingPrintWriter idpw = new IndentingPrintWriter(pw);
        synchronized (mSyncRoot) {
            idpw.increaseIndent();
            idpw.println("isExtendedDisplayAllowed=" + mIsExtendedDisplayAllowed.getAsBoolean());
            idpw.println("shouldIncludeDefaultDisplayInTopology="
                    + mShouldIncludeDefaultDisplayInTopology.getAsBoolean());

            mTopology.dump(idpw);
            idpw.decreaseIndent();

            idpw.println();
            mTopologyStoreManager.dump(idpw);
        }
    }

    @GuardedBy("mSyncRoot")
    private void removeDisplayIdMappingLocked(final int displayId) {
        final String uniqueId = mDisplayIdToUniqueIdMapping.get(displayId);
        if (null == uniqueId) {
            Slog.e(TAG, "Can't find uniqueId for displayId=" + displayId);
            return;
        }
        mDisplayIdToUniqueIdMapping.remove(displayId);
        mUniqueIdToDisplayIdMapping.remove(uniqueId);
    }

    @GuardedBy("mSyncRoot")
    private void addDisplayIdMappingLocked(DisplayInfo info) {
        final String uniqueId = getUniqueId(info);
        if (null == uniqueId) {
            Slog.e(TAG, "Can't find uniqueId for displayId=" + info.displayId);
            return;
        }
        mUniqueIdToDisplayIdMapping.put(uniqueId, info.displayId);
        mDisplayIdToUniqueIdMapping.put(info.displayId, uniqueId);
    }

    boolean isDisplayAllowedInTopology(DisplayInfo info) {
        return isDisplayAllowedInTopology(info, /* shouldLog= */ false);
    }

    private boolean isDisplayAllowedInTopology(DisplayInfo info, boolean shouldLog) {
        if (info == null) {
            return false;
        }
        if (info.type != Display.TYPE_INTERNAL && info.type != Display.TYPE_EXTERNAL
                && info.type != Display.TYPE_OVERLAY && !(Flags.virtualSecondaryDisplays()
                && info.type == Display.TYPE_VIRTUAL)) {
            if (shouldLog) {
                Slog.d(TAG, "Display " + info.displayId + " not allowed in topology because "
                        + "type is " + Display.typeToString(info.type));
            }
            return false;
        }
        if (info.type == Display.TYPE_INTERNAL && info.displayId != Display.DEFAULT_DISPLAY) {
            if (shouldLog) {
                Slog.d(TAG, "Display " + info.displayId + " not allowed in topology because "
                        + "it is a non-default internal display");
            }
            return false;
        }
        if ((info.type == Display.TYPE_EXTERNAL || info.type == Display.TYPE_OVERLAY || (
                Flags.virtualSecondaryDisplays() && info.type == Display.TYPE_VIRTUAL))
                && !mIsExtendedDisplayAllowed.getAsBoolean()) {
            if (shouldLog) {
                Slog.d(TAG, "Display " + info.displayId + " not allowed in topology because "
                        + "type is " + Display.typeToString(info.type)
                        + " and !mIsExtendedDisplayAllowed");
            }
            return false;
        }
        return true;
    }

    /**
     * Get the logical ID of the display that will become the default display after the given
     * display events.
     * If mShouldIncludeDefaultDisplayInTopology returns true, the restored topology dictates
     * which display should become the default display. If it returns false, the default display
     * is not in the topology, so the restored topology cannot decide which display should become
     * the default display and the method returns {@link Display.INVALID_DISPLAY}.
     */
    int lookUpIdOfDefaultSecondaryDisplay(List<DisplayInfo> displaysToAdd,
            List<DisplayInfo> displaysToRemove) {
        if (!mShouldIncludeDefaultDisplayInTopology.getAsBoolean()) {
            return Display.INVALID_DISPLAY;
        }

        synchronized (mSyncRoot) {
            DisplayTopology topology = mTopology.copy();
            for (DisplayInfo info : displaysToAdd) {
                // Make sure the display is in the mapping
                addDisplayIdMappingLocked(info);
                topology.addDisplay(info.displayId, info.logicalWidth, info.logicalHeight,
                        info.logicalDensityDpi);
            }
            for (DisplayInfo info : displaysToRemove) {
                topology.removeDisplay(info.displayId);
            }

            DisplayTopology restoredTopology = mTopologyStoreManager.restoreTopology(topology);
            if (restoredTopology != null
                    && restoredTopology.getPrimaryDisplayId() != Display.INVALID_DISPLAY) {
                String uniqueId = mDisplayIdToUniqueIdMapping.get(
                        restoredTopology.getPrimaryDisplayId());
                DisplayDeviceInfo deviceInfo = mDisplayDeviceInfoProvider.get(
                        restoredTopology.getPrimaryDisplayId());
                if (deviceInfo == null) {
                    Slog.d(TAG,
                            "Cannot use default secondary display from restored topology: "
                                    + "logicalId="
                                    + restoredTopology.getPrimaryDisplayId() + " uniqueId="
                                    + uniqueId + ": device info null");
                } else if ((deviceInfo.flags & FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY) == 0) {
                    Slog.d(TAG,
                            "Cannot use default secondary display from restored topology: "
                                    + "logicalId="
                                    + restoredTopology.getPrimaryDisplayId() + " uniqueId="
                                    + uniqueId + ": display no longer allowed to be default");
                } else {
                    Slog.i(TAG, "Default secondary display from restored topology: logicalId="
                            + restoredTopology.getPrimaryDisplayId() + " uniqueId=" + uniqueId);
                    return restoredTopology.getPrimaryDisplayId();
                }
            }

            int idOfNewDefaultDisplay = Display.INVALID_DISPLAY;
            if (topology.getPrimaryDisplayId() == Display.DEFAULT_DISPLAY) {
                // No change to default display
                idOfNewDefaultDisplay = Display.DEFAULT_DISPLAY;
            } else if (topology.getRoot() != null) {
                // The default display has been removed. Perform a breadth-first search to find a
                // new default display.
                Queue<DisplayTopology.TreeNode> queue = new ArrayDeque<>();
                queue.add(topology.getRoot());
                while (!queue.isEmpty()) {
                    var node = queue.poll();
                    DisplayDeviceInfo deviceInfo = mDisplayDeviceInfoProvider.get(
                            node.getDisplayId());
                    if (deviceInfo != null
                            && (deviceInfo.flags & FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY) != 0) {
                        idOfNewDefaultDisplay = node.getDisplayId();
                        break;
                    }
                    queue.addAll(node.getChildren());
                }
            }
            if (idOfNewDefaultDisplay == Display.INVALID_DISPLAY) {
                return Display.INVALID_DISPLAY;
            }

            String uniqueId = mDisplayIdToUniqueIdMapping.get(idOfNewDefaultDisplay);
            Slog.i(TAG, "Default secondary display from computed topology: logicalId="
                    + idOfNewDefaultDisplay + " uniqueId=" + uniqueId);
            // Save this topology for use after the given display events. Skip
            // mTopologySavedCallback for now, because this method is called with the lock held.
            topology.setPrimaryDisplayId(idOfNewDefaultDisplay);
            mTopologyStoreManager.saveTopology(topology);
            return idOfNewDefaultDisplay;
        }
    }

    /**
     * Restores {@link #mTopology} from {@link #mTopologyStoreManager}, saves it in
     * {@link #mTopology}.
     *
     * @return true if the topology was restored, false otherwise.
     */
    @GuardedBy("mSyncRoot")
    private boolean restoreAndApplyTopologyLocked() {
        var restoredTopology = mTopologyStoreManager.restoreTopology(mTopology);
        if (restoredTopology == null) {
            return false;
        }
        mTopology = restoredTopology;
        mTopology.setDefaultPosition(mDefaultPositionProvider.getAsInt());
        mTopology.normalize();
        return true;
    }

    @GuardedBy("mSyncRoot")
    private void sendTopologyUpdateLocked() {
        DisplayTopology copy = mTopology.copy();
        mTopologyChangeExecutor.execute(() -> {
            Trace.traceBegin(Trace.TRACE_TAG_POWER, "sendTopologyUpdateLocked");
            try {
                mOnTopologyChangedCallback.accept(new Pair<>(copy, copy.getGraph()));
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_POWER);
            }
        });
    }

    private void verifyRearrangement(DisplayTopology oldTopology, DisplayTopology newTopology) {
        if (newTopology == null) {
            throw new IllegalArgumentException("Newly set topology cannot be null");
        }
        Map<Integer, DisplayTopology.TreeNode> oldTopologyNodes = oldTopology.allNodesIdMap();
        Map<Integer, DisplayTopology.TreeNode> newTopologyNodes = newTopology.allNodesIdMap();
        if (!oldTopologyNodes.keySet().equals(newTopologyNodes.keySet())) {
            throw new IllegalArgumentException("Newly set topology cannot add or remove displays");
        }
        for (int displayId : oldTopologyNodes.keySet()) {
            DisplayTopology.TreeNode oldDisplay = oldTopologyNodes.get(displayId);
            DisplayTopology.TreeNode newDisplay = newTopologyNodes.get(displayId);
            if (oldDisplay.getLogicalDensity() != newDisplay.getLogicalDensity()
                    || oldDisplay.getLogicalWidth() != newDisplay.getLogicalWidth()
                    || oldDisplay.getLogicalHeight() != newDisplay.getLogicalHeight()) {
                throw new IllegalArgumentException(
                        "Newly set topology cannot change a display's density or size");
            }
        }
    }

    @VisibleForTesting
    static class Injector {
        DisplayTopology getTopology() {
            return new DisplayTopology();
        }

        DisplayTopologyStoreManager createTopologyStoreManager(
                SparseArray<String> displayIdToUniqueIdMapping,
                Map<String, Integer> uniqueIdToDisplayIdMapping) {
            DisplayTopologyXmlStore.Injector injector = new DisplayTopologyXmlStore.Injector() {
                @Override
                public SparseArray<String> getDisplayIdToUniqueIdMapping() {
                    return displayIdToUniqueIdMapping;
                }

                @Override
                public Map<String, Integer> getUniqueIdToDisplayIdMapping() {
                    return uniqueIdToDisplayIdMapping;
                }
            };
            return new DisplayTopologyStoreManager(displayIdToUniqueIdMapping,
                    uniqueIdToDisplayIdMapping, DisplayTopologyXmlStore.FILE_NAME,
                    new DisplayTopologyStoreManager.DisplayTopologyStoreBuilder() {
                        @Override
                        DisplayTopologyStore build(SparseArray<String> displayIdToUniqueIdMapping,
                                Map<String, Integer> uniqueIdToDisplayIdMapping, String name,
                                boolean immutable) {
                            return new DisplayTopologyXmlStore(injector, name, immutable);
                        }
                    });
        }
    }
}
