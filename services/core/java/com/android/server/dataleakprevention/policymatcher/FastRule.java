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

package com.android.server.dataleakprevention.policymatcher;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.util.ArraySet;

import java.util.List;

/**
 * A runtime-optimized version of DataLeakPreventionRule. Replaces List with ArraySet and integer
 * arrays with bitmasks for O(1) checks.
 */
public final class FastRule {
    private final DataLeakPreventionRule originalRule;
    private final @Nullable ArraySet<String> sourcePkgs;
    private final @Nullable ArraySet<String> destPkgs;

    /**
     * A bitmask representing allowed destination trust levels. Each bit corresponds to a {@link
     * DestinationMatcher.DestinationTrustedManagedLevel}. If the i-th bit evaluates to 1 (i.e.
     * (mask & (1 << level)) != 0), the level is matched. A value of 0 means no mask is applied and
     * it matches ANY trusted level (acting as a wildcard).
     */
    public final int destTrustedLevelMask;

    /**
     * A bitmask representing the transfer actions this rule applies to. Each bit corresponds to a
     * {@link TransferAction.ActionType}. If the i-th bit evaluates to 1 (i.e. (mask & (1 <<
     * actionType)) != 0), the action is matched. A value of 0 means no mask is applied and it
     * matches ANY action (acting as a wildcard).
     */
    public final int actionMask;

    public FastRule(@NonNull DataLeakPreventionRule rule) {
        this.originalRule = rule;

        SourceMatcher sm = rule.getSourceMatcher();
        this.sourcePkgs = buildPackageSet(sm != null ? sm.getAppMatcher() : null);

        DestinationMatcher dm = rule.getDestinationMatcher();
        this.destPkgs = buildPackageSet(dm != null ? dm.getAppMatcher() : null);

        int dtlMask = 0;
        if (dm != null) {
            for (int level : dm.getDestinationTrustedManagedLevels()) {
                dtlMask |= (1 << level);
            }
        }
        this.destTrustedLevelMask = dtlMask;

        int aMask = 0;
        TransferActionMatcher tam = rule.getTransferActionMatcher();
        if (tam != null) {
            for (TransferAction action : tam.getTransferActions()) {
                aMask |= (1 << action.getActionType());
            }
        }
        this.actionMask = aMask;
    }

    @Nullable
    private static ArraySet<String> buildPackageSet(@Nullable AppMatcher matcher) {
        if (matcher == null) {
            return null;
        }
        List<String> pkgs = matcher.getPackageNames();
        if (pkgs == null || pkgs.isEmpty()) {
            return null;
        }
        return new ArraySet<>(pkgs);
    }

    /**
     * Checks if a given event matches this rule's criteria.
     *
     * @param sourcePkg the source package name
     * @param destPkg the destination package name
     * @param destTrustedLevel the destination trusted level
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matches(
            @NonNull String sourcePkg,
            @NonNull String destPkg,
            int destTrustedLevel,
            int actionType) {
        // 1. Check Source Package
        if (sourcePkgs != null && !sourcePkgs.contains(sourcePkg)) {
            return false;
        }

        // 2. Check Destination Package
        if (destPkgs != null && !destPkgs.contains(destPkg)) {
            return false;
        }

        // 3. Check Destination Trusted Level
        if (destTrustedLevelMask != 0 && (destTrustedLevelMask & (1 << destTrustedLevel)) == 0) {
            return false;
        }

        // 4. Check Action
        if (actionMask != 0 && (actionMask & (1 << actionType)) == 0) {
            return false;
        }

        return true;
    }

    /**
     * Checks if a given partial event matches this rule's criteria.
     *
     * @param sourcePkg the source package name
     * @param actionType the transfer action type
     * @return true if the criteria potentially match, false otherwise
     */
    public boolean partiallyMatches(@NonNull String sourcePkg, int actionType) {
        // 1. Check Source Package
        if (sourcePkgs != null && !sourcePkgs.contains(sourcePkg)) {
            return false;
        }

        // 2. Check Action
        if (actionMask != 0 && (actionMask & (1 << actionType)) == 0) {
            return false;
        }

        return true;
    }

    /** Gets the original rule this FastRule was built from. */
    @NonNull
    public DataLeakPreventionRule getOriginalRule() {
        return originalRule;
    }
}
