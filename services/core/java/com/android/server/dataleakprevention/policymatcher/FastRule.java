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
import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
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
     * A bitmask representing allowed user affiliated states. Each bit corresponds to a {@link
     * DestinationMatcher.UserAffiliatedState}. If the i-th bit evaluates to 1 (i.e. (mask & (1 <<
     * userAffiliatedState)) != 0), the affiliated state is matched. A value of 0 means no mask is
     * applied and it matches ANY affiliated state (acting as a wildcard).
     */
    public final int stateMask;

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
        if (sm instanceof AppSourceMatcher) {
            this.sourcePackages = buildPackageSet(((AppSourceMatcher) sm).getAppMatcher());
        } else {
            this.sourcePackages = null;
        }

        int sMask = 0;
        DestinationMatcher dm = rule.getDestinationMatcher();
        if (dm instanceof AppDestinationMatcher) {
            this.destPackages = buildPackageSet(((AppDestinationMatcher) dm).getAppMatcher());
            for (int userAffiliatedState : ((AppDestinationMatcher) dm).getUserAffiliatedStates()) {
                sMask |= (1 << userAffiliatedState);
            }
        } else {
            this.destPackages = null;
        }
        this.stateMask = sMask;

        int aMask = 0;
        TransferActionMatcher tam = rule.getTransferActionMatcher();
        if (tam != null) {
            for (TransferAction action : tam.getTransferActions()) {
                aMask |= (1 << action.getActionType());
            }
        }
        this.actionMask = aMask;

        EnforcementAction action = originalRule.getEnforcementAction();
        int verdict = action.getVerdict();
        this.isIneffective =
                (verdict == EnforcementAction.VERDICT_ALLOWED || verdict == 0)
                        && !action.isReportingEnabled();
    }

    /** Gets the original rule this FastRule was built from. */
    @NonNull
    public DataLeakPreventionRule getOriginalRule() {
        return originalRule;
    }

    /**
     * Checks if a given event matches this rule's criteria.
     *
     * @param sourcePackage the source package name
     * @param destPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matches(
            @Nullable String sourcePackage,
            @Nullable String destPackage,
            int userAffiliatedState,
            int actionType) {
        return matches(
                sourcePackage,
                destPackage,
                userAffiliatedState,
                actionType,
                /* requireExplicitDestinationMatch= */ false);
    }

    /**
     * Checks if a given event matches this rule's criteria, ignoring rules that match all
     * destinations via wildcard.
     *
     * <p>This method evaluates whether a rule explicitly specifies destination package criteria
     * matching the given destination, skipping rules where destination packages are not set
     * (wildcard destination rules).
     *
     * @param sourcePackage the source package name
     * @param destPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param actionType the transfer action type
     * @return true if all criteria match and the rule explicitly specifies destination criteria
     *     matching the destination package, false otherwise.
     */
    public boolean matchesWithExplicitDestination(
            @Nullable String sourcePackage,
            @Nullable String destPackage,
            int userAffiliatedState,
            int actionType) {
        return matches(
                sourcePackage,
                destPackage,
                userAffiliatedState,
                actionType,
                /* requireExplicitDestinationMatch= */ true);
    }

    /**
     * Checks if a given partial event matches this rule's source package and action type criteria.
     *
     * @param sourcePackage the source package name
     * @param actionType the transfer action type
     * @return true if the criteria matches, false otherwise
     */
    public boolean matchesSourceAndActionType(@Nullable String sourcePackage, int actionType) {
        return matchesSource(sourcePackage) && matchesActionType(actionType);
    }

    /**
     * Checks if a given partial event matches this rule's destination criteria.
     *
     * @param destPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @return true if the criteria matches, false otherwise
     */
    public boolean matchesDestination(@Nullable String destPackage, int userAffiliatedState) {
        return matchesDestination(
                destPackage, userAffiliatedState, /* requireExplicitDestinationMatch= */ false);
    }

    private boolean matches(
            @Nullable String sourcePackage,
            @Nullable String destPackage,
            int userAffiliatedState,
            int actionType,
            boolean requireExplicitDestinationMatch) {
        return matchesSourceAndActionType(sourcePackage, actionType)
                && matchesDestination(
                        destPackage, userAffiliatedState, requireExplicitDestinationMatch);
    }

    private boolean matchesSource(@Nullable String sourcePackage) {
        return sourcePackages == null
                || (sourcePackage != null && sourcePackages.contains(sourcePackage));
    }

    private boolean matchesActionType(int actionType) {
        return actionMask == 0 || (actionMask & (1 << actionType)) != 0;
    }

    /**
     * Checks if a given partial event matches this rule's destination criteria.
     *
     * @param destPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param requireExplicitDestinationMatch whether to require explicit destination matching
     * @return true if the criteria matches, false otherwise
     */
    private boolean matchesDestination(
            @Nullable String destPackage,
            int userAffiliatedState,
            boolean requireExplicitDestinationMatch) {
        // 1. Check Destination Package.
        if (destPackages != null && (destPackage == null || !destPackages.contains(destPackage))) {
            // The destination packages of the rule are explicitly set, but the destination package
            // is not in them, no need to perform further check.
            return false;
        }

        // 2. Check Destination User Affiliated State.
        if (stateMask != 0 && (stateMask & (1 << userAffiliatedState)) == 0) {
            // The user affiliation states of this rule don't include the given state, no need to
            // perform further check.
            return false;
        }

        // As of now, the destination packages of the rule are either not set (for wildcard
        // matching) or the given destination package is in them, and the user affiliated state is
        // matched.

        // 3. Check Destination Wildcard Matching.
        if (destPackages == null && requireExplicitDestinationMatch) {
            // If the destination packages of the rule are not set, it means the rule is a wildcard
            // rule. If explicit destination matching is required, return false.
            return false;
        }

        return true;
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
}
