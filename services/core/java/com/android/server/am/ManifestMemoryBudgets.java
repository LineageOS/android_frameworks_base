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
import android.content.pm.MemoryBudget;
import android.content.pm.PackageManager;
import android.content.pm.ProcessInfo;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Holds the memory budget information for an application and its processes. This is derived from
 * the app's manifest.
 */
@Hide
@RavenwoodKeepWholeClass
public final class ManifestMemoryBudgets {

    private final List<MemoryBudget> mAppBudgets;
    private final List<MemoryBudget> mProcBudgets;

    public ManifestMemoryBudgets(@NonNull ApplicationInfo appInfo, @Nullable ProcessInfo procInfo) {
        mAppBudgets = appInfo.memoryBudgets;
        mProcBudgets = (procInfo != null) ? procInfo.memoryBudgets : Collections.emptyList();
    }

    /**
     * Returns the MemoryBudgets that can apply to this app.
     */
    public List<MemoryBudget> getApplicableAppBudgets(Context context,
            @MemoryBudget.State int state) {
        return getApplicableBudgets(context, mAppBudgets, state);
    }

    /**
     * Returns the MemoryBudgets that can apply to this process.
     */
    public List<MemoryBudget> getApplicableProcessBudgets(Context context,
            @MemoryBudget.State int state) {
        return getApplicableBudgets(context, mProcBudgets, state);
    }

    private static List<MemoryBudget> getApplicableBudgets(Context context,
            List<MemoryBudget> budgets, @MemoryBudget.State int state) {
        PackageManager pm = null;
        Boolean isAuto = null;
        Boolean isTv = null;
        Boolean isWatch = null;

        ArrayList<MemoryBudget> applicableBudgets = new ArrayList<>();
        for (MemoryBudget budget : budgets) {
            // If this budget is for a less important state, it cannot apply.
            @MemoryBudget.State int budgetState = budget.getState();
            if (budgetState > state) {
                continue;
            }
            boolean applicable = false;
            String feature = budget.getFeature();
            // feature should be non-null but it can't hurt to check.
            if (feature == null || feature.isEmpty()) {
                applicable = true;
            } else {
                if (pm == null) {
                    pm = context.getPackageManager();
                }
                if (feature.equals(PackageManager.FEATURE_AUTOMOTIVE)) {
                    if (isAuto == null) {
                        isAuto = pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE);
                    }
                    applicable = isAuto;
                } else if (feature.equals(PackageManager.FEATURE_LEANBACK)) {
                    if (isTv == null) {
                        isTv = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK);
                    }
                    applicable = isTv;
                } else if (feature.equals(PackageManager.FEATURE_WATCH)) {
                    if (isWatch == null) {
                        isWatch = pm.hasSystemFeature(PackageManager.FEATURE_WATCH);
                    }
                    applicable = isWatch;
                }
            }
            if (applicable) {
                applicableBudgets.add(budget);
            }
        }
        return Collections.unmodifiableList(applicableBudgets);
    }
}
