/*
 * Copyright 2026 The Android Open Source Project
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

import android.annotation.Nullable;
import android.hardware.display.DisplayTopology;
import android.os.Environment;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;

import androidx.annotation.VisibleForTesting;

import com.android.server.display.feature.flags.Flags;

import java.io.File;
import java.io.PrintWriter;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Saves and restores {@link DisplayTopology} to/from the file system.
 * There are 4 topology stores:
 * - vendor and product, for pre-defined, immutable topologies
 * - system, for the most recently used topologies, that are restored during the log-in screen or
 * when a user does not have a saved topology yet for a certain set of displays
 * - user, for topologies stored per user.
 */
class DisplayTopologyStoreManager {
    static final String TAG = "DisplayManager.DisplayTopologyStoreManager";
    private static final String ETC_DIR = "etc";
    private static final String DISPLAY_CONFIG_DIR = "displayconfig";

    static File getUserTopologyFile(int userId, String fileName) {
        return new File(Environment.getDataSystemCeDirectory(userId), fileName);
    }

    @VisibleForTesting
    static File getVendorTopologyFile(String fileName) {
        return Environment.buildPath(Environment.getVendorDirectory(),
                ETC_DIR, DISPLAY_CONFIG_DIR, fileName);
    }

    @VisibleForTesting
    static File getProductTopologyFile(String fileName) {
        return Environment.buildPath(Environment.getProductDirectory(),
                ETC_DIR, DISPLAY_CONFIG_DIR, fileName);
    }

    @VisibleForTesting
    static File getSystemTopologyFile(String fileName) {
        return new File(Environment.getDataSystemDirectory(), fileName);
    }

    private int mUserId = UserHandle.USER_NULL;
    private final String mFileName;
    private final DisplayTopologyStore mVendorStore;
    private final DisplayTopologyStore mProductStore;
    @Nullable
    private final DisplayTopologyStore mSystemStore;
    private final DisplayTopologyStore mUserStore;
    private boolean mMainStoresLoaded;
    private final Runnable mTopologySavedCallback;
    private final Executor mExecutor;

    DisplayTopologyStoreManager(SparseArray<String> displayIdToUniqueIdMapping,
            Map<String, Integer> uniqueIdToDisplayIdMapping, String fileName,
            DisplayTopologyStoreBuilder storeBuilder, Runnable topologySavedCallback,
            Executor executor) {
        mFileName = fileName;
        mTopologySavedCallback = topologySavedCallback;
        mExecutor = executor;

        mUserStore = storeBuilder.build(displayIdToUniqueIdMapping, uniqueIdToDisplayIdMapping,
                "user", /* immutable= */ false);
        mVendorStore = storeBuilder.build(displayIdToUniqueIdMapping, uniqueIdToDisplayIdMapping,
                "vendor", /* immutable= */ true);
        mProductStore = storeBuilder.build(displayIdToUniqueIdMapping, uniqueIdToDisplayIdMapping,
                "product", /* immutable= */ true);
        if (Flags.lastUsedTopologiesStore()) {
            mSystemStore = storeBuilder.build(displayIdToUniqueIdMapping,
                    uniqueIdToDisplayIdMapping, "system", /* immutable= */ false);
        } else {
            mSystemStore = null;
        }
    }

    /**
     * Save the topology both into the user store, and into the system store as the most recently
     * used topology.
     * Executes the callback if saved into the user store.
     */
    void saveTopology(DisplayTopology topology) {
        if (mVendorStore.containsTopology(topology) || mProductStore.containsTopology(topology)) {
            Slog.w(TAG, "saveTopology: Cannot overwrite an immutable topology");
            return;
        }
        if (mSystemStore != null) {
            mSystemStore.saveTopology(topology);
        }
        if (shouldUseUserStore() && mUserStore.saveTopology(topology)) {
            mExecutor.execute(mTopologySavedCallback);
        }
    }

    /**
     * Restore the given topology.
     * Falls back to the system store, and then the vendor and product stores, if not found in the
     * user store.
     * Executes the callback if saved into the user store.
     *
     * @return null if topology is not found, or the new restored topology otherwise.
     */
    @Nullable
    DisplayTopology restoreTopology(DisplayTopology topology) {
        DisplayTopology restoredTopology = null;
        if (shouldUseUserStore()) {
            restoredTopology = mUserStore.restoreTopology(topology);
            // Save this topology as the last used topology for this set of displays.
            if (mSystemStore != null && restoredTopology != null) {
                mSystemStore.saveTopology(restoredTopology);
            }
        }
        if (restoredTopology == null && mSystemStore != null) {
            restoredTopology = mSystemStore.restoreTopology(topology);
            if (restoredTopology != null && shouldUseUserStore()) {
                // Save this topology for the user for consistent use in the future.
                mUserStore.saveTopology(restoredTopology);
                mExecutor.execute(mTopologySavedCallback);
            }
        }
        if (restoredTopology == null) {
            restoredTopology = mVendorStore.restoreTopology(topology);
        }
        if (restoredTopology == null) {
            restoredTopology = mProductStore.restoreTopology(topology);
        }
        return restoredTopology;
    }

    /**
     * Load the topology stores.
     * The user store should be loaded separately using {@link #reloadUserTopologies}.
     */
    void loadTopologies() {
        if (mMainStoresLoaded) {
            return;
        }
        mVendorStore.reloadTopologies(getVendorTopologyFile(mFileName));
        mProductStore.reloadTopologies(getProductTopologyFile(mFileName));
        if (mSystemStore != null) {
            mSystemStore.reloadTopologies(getSystemTopologyFile(mFileName));
        }
        mMainStoresLoaded = true;
    }

    /**
     * Reload the user store.
     *
     * @param userId The user ID
     * @return True if the store was reloaded
     */
    boolean reloadUserTopologies(int userId) {
        if (mUserId == userId) {
            return false;
        }
        Slog.d(TAG, "reloadUserTopologies mUserId=" + mUserId + "->userId=" + userId);
        mUserId = userId;
        if (mUserId < 0) {
            Slog.e(TAG, "Can't reload topologies for userId=" + mUserId);
            return false;
        }
        if (!shouldUseUserStore()) {
            return false;
        }
        mUserStore.reloadTopologies(getUserTopologyFile(userId, mFileName));
        return true;
    }

    /**
     * Print the object's state and debug information into the given stream.
     * @param pw The stream to dump information to.
     */
    void dump(PrintWriter pw) {
        pw.println("Display Topology Store Manager:");
        pw.println("----------------------------------------");
        IndentingPrintWriter idpw = new IndentingPrintWriter(pw);
        idpw.increaseIndent();
        idpw.println("mUserId=" + mUserId);
        idpw.println("shouldUseUserStore=" + shouldUseUserStore());
        pw.println();
        mVendorStore.dump(idpw);
        pw.println();
        mProductStore.dump(idpw);
        if (mSystemStore != null) {
            pw.println();
            mSystemStore.dump(idpw);
        }
        pw.println();
        mUserStore.dump(idpw);
        idpw.decreaseIndent();
    }

    /**
     * @return True if the user store should be used. A headless system user relies on the last used
     * topologies saved in the system store only.
     * If the feature flag is off, mSystemStore is null, so this always returns true.
     */
    private boolean shouldUseUserStore() {
        return mSystemStore == null || mUserId != UserHandle.USER_SYSTEM
                || !UserManager.isHeadlessSystemUserMode();
    }

    abstract static class DisplayTopologyStoreBuilder {
        abstract DisplayTopologyStore build(SparseArray<String> displayIdToUniqueIdMapping,
                Map<String, Integer> uniqueIdToDisplayIdMapping, String name, boolean immutable);
    }
}
