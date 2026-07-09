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
import android.app.admin.dataleakprevention.EnforcementAction;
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
    private final @Nullable ArraySet<String> sourcePackages;
    private final @Nullable ArraySet<String> destPackages;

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

    /** True if this rule has no enforcement consequence. */
    public final boolean isIneffective;

    public FastRule(@NonNull DataLeakPreventionRule rule) {
        this.originalRule = rule;

        SourceMatcher sm = rule.getSourceMatcher();
        this.sourcePackages = buildPackageSet(sm != null ? sm.getAppMatcher() : null);

        DestinationMatcher dm = rule.getDestinationMatcher();
        this.destPackages = buildPackageSet(dm != null ? dm.getAppMatcher() : null);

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

        EnforcementAction action = originalRule.getEnforcementAction();
        int ac = action.getAccessControl();
        int rp = action.getReporting();
        this.isIneffective =
                (ac == EnforcementAction.ACCESS_CONTROL_ALLOWED || ac == 0)
                        && (rp == EnforcementAction.REPORTING_DISABLED || rp == 0);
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
     * @param sourcePackage the source package name
     * @param destPackage the destination package name
     * @param destTrustedLevel the destination trusted level
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matches(
            @NonNull String sourcePackage,
            @NonNull String destPackage,
            int destTrustedLevel,
            int actionType) {
        return matchesSourceAndActionType(sourcePackage, actionType)
                && matchesDestination(destPackage, destTrustedLevel);
    }

    /**
     * Checks if a given partial event matches this rule's source package and action type criteria.
     *
     * @param sourcePackage the source package name
     * @param actionType the transfer action type
     * @return true if the criteria matches, false otherwise
     */
    public boolean matchesSourceAndActionType(@NonNull String sourcePackage, int actionType) {
        return matchesSource(sourcePackage) && matchesActionType(actionType);
    }

    private boolean matchesSource(@NonNull String sourcePackage) {
        return sourcePackages == null || sourcePackages.contains(sourcePackage);
    }

    private boolean matchesActionType(int actionType) {
        return actionMask == 0 || (actionMask & (1 << actionType)) != 0;
    }

    /**
     * Checks if a given partial event matches this rule's destination criteria.
     *
     * @param destPackage the destination package name
     * @param destTrustedLevel the destination trusted level
     * @return true if the criteria matches, false otherwise
     */
    public boolean matchesDestination(@NonNull String destPackage, int destTrustedLevel) {
        // 1. Check Destination Package
        if (destPackages != null && !destPackages.contains(destPackage)) {
            return false;
        }

        // 2. Check Destination Trusted Level
        if (destTrustedLevelMask != 0 && (destTrustedLevelMask & (1 << destTrustedLevel)) == 0) {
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
