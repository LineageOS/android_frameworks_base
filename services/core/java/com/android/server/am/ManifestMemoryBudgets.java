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

package com.android.server.am;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.MemoryBudgetInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProcessInfo;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Collections;
import java.util.List;

/**
 * Holds the memory budget information for an application and its processes. This is derived from
 * the app's manifest.
 */
@Hide
@RavenwoodKeepWholeClass
public final class ManifestMemoryBudgets {

    // The feature, if any, that is active on this device.
    private static volatile @MemoryBudgetInfo.Feature int sFeature =
            MemoryBudgetInfo.FEATURE_UNSPECIFIED;

    // Determine the feature that is active on this device.  It may be that none of the supported
    // features are active.  This is not a problem.  Note that this can be called multiple times,
    // if it is believed that the feature set may have changed (as for tests).
    // The logic assumes that exactly one of the features is active in the platform.
    static void initialize(Context context) {
        PackageManager pm = context.getPackageManager();
        if (pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) {
            sFeature = MemoryBudgetInfo.FEATURE_AUTOMOTIVE;
        } else if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            sFeature = MemoryBudgetInfo.FEATURE_LEANBACK;
        } else if (pm.hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            sFeature = MemoryBudgetInfo.FEATURE_WATCH;
        } else {
            sFeature = MemoryBudgetInfo.FEATURE_UNSPECIFIED;
        }
    }

    // Allow a test to force the local feature to the desired value.
    @VisibleForTesting
    static void initialize(@MemoryBudgetInfo.Feature int feature) {
        sFeature = feature;
    }

    // The list of application budgets from the manifest.
    @NonNull
    private final List<MemoryBudgetInfo> mAppBudgets;

    // The list of process budgets from the manifest.
    @NonNull
    private final List<MemoryBudgetInfo> mProcBudgets;

    /**
     * Directly initialize the memory budget information.
     */
    @VisibleForTesting
    public ManifestMemoryBudgets(@Nullable List<MemoryBudgetInfo> pkg,
            @Nullable List<MemoryBudgetInfo> proc) {
        mAppBudgets = (pkg != null) ? pkg : Collections.emptyList();
        mProcBudgets = (proc != null) ? proc : Collections.emptyList();
    }

    /**
     * Initialize the memory budget information from the package/process manifest.
     */
    public ManifestMemoryBudgets(@NonNull ApplicationInfo appInfo, @Nullable ProcessInfo procInfo) {
        this(appInfo.memoryBudgets, (procInfo != null) ? procInfo.memoryBudgets : null);
    }

    /**
     * Returns the package-level MemoryBudgetInfo for the given state.  Currently, this is the last
     * matching budget that was found.
     */
    @Nullable
    MemoryBudgetInfo getPackageBudget(@MemoryBudgetInfo.State int state) {
        return getLastApplicableBudget(mAppBudgets, state);
    }

    /**
     * Returns the process-level MemoryBudgetInfo for the given state.  Currently, this is the last
     * matching budget that was found.
     */
    @Nullable
    MemoryBudgetInfo getProcessBudget(@MemoryBudgetInfo.State int state) {
        return getLastApplicableBudget(mProcBudgets, state);
    }

    /**
     * Return the last applicable budget.  Budgets are saved in the order in which there appeared
     * in the manifest, so the ordering is signicant.
     */
    @Nullable
    private static MemoryBudgetInfo getLastApplicableBudget(List<MemoryBudgetInfo> budgets,
            @MemoryBudgetInfo.State int state) {
        for (int i = budgets.size() - 1; i >= 0; i--) {
            MemoryBudgetInfo budget = budgets.get(i);
            // If this budget is for a less important state, it cannot apply.
            @MemoryBudgetInfo.State int budgetState = budget.getState();
            if (budgetState > state) {
                continue;
            }
            int feature = budget.getFeature();
            if (feature == MemoryBudgetInfo.FEATURE_UNSPECIFIED || feature == sFeature) {
                return budget;
            }
        }
        return null;
    }
}
