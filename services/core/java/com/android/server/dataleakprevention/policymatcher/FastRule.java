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
import android.app.admin.dataleakprevention.PortableStorageMatcher;
import android.app.admin.dataleakprevention.SharedStorageMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.app.admin.dataleakprevention.StorageDestinationMatcher;
import android.app.admin.dataleakprevention.StorageMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.util.ArraySet;

import java.util.List;

/**
 * A runtime-optimized version of DataLeakPreventionRule. Replaces List with ArraySet and integer
 * arrays with bitmasks for O(1) checks.
 */
public final class FastRule {
    private static final int DESTINATION_TYPE_ANY = 0;
    private static final int DESTINATION_TYPE_APP = 1;
    private static final int DESTINATION_TYPE_SHARED_STORAGE = 2;
    private static final int DESTINATION_TYPE_PORTABLE_STORAGE = 3;

    /**
     * The index of the rule in the original list of rules. Smaller value indicates higher priority.
     */
    private final int indexInPoliciesList;

    private final DataLeakPreventionRule originalRule;
    private final @Nullable ArraySet<String> sourcePackages;
    private final @Nullable ArraySet<String> destinationPackages;

    /**
     * A bitmask representing allowed user affiliated states. Each bit corresponds to a {@link
     * DestinationMatcher.UserAffiliatedState}. If the i-th bit evaluates to 1 (i.e. (mask & (1 <<
     * userAffiliatedState)) != 0), the affiliated state is matched. A value of 0 means no mask is
     * applied and it matches ANY affiliated state (acting as a wildcard).
     *
     * <p>Note that this field is only used for App destination matchers and shared storage
     * destination matchers, and will be zero for portable storage destination matchers.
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

    /** The type of the destination matching. */
    private final int destinationType;

    /**
     * Constructs a FastRule from a DataLeakPreventionRule.
     *
     * @param indexInPoliciesList the index of the rule in the original list of rules
     * @param rule the DataLeakPreventionRule to convert
     */
    public FastRule(int indexInPoliciesList, @NonNull DataLeakPreventionRule rule) {
        this.indexInPoliciesList = indexInPoliciesList;
        this.originalRule = rule;

        SourceMatcher sourceMatcher = rule.getSourceMatcher();
        if (sourceMatcher instanceof AppSourceMatcher appSourceMatcher) {
            this.sourcePackages = buildPackageSet(appSourceMatcher.getAppMatcher());
        } else {
            this.sourcePackages = null;
        }

        int stateMask = 0;
        DestinationMatcher destinationMatcher = rule.getDestinationMatcher();
        if (destinationMatcher instanceof AppDestinationMatcher appDestinationMatcher) {
            this.destinationType = DESTINATION_TYPE_APP;
            this.destinationPackages = buildPackageSet(appDestinationMatcher.getAppMatcher());
            for (int userAffiliatedState : appDestinationMatcher.getUserAffiliatedStates()) {
                stateMask |= (1 << userAffiliatedState);
            }
        } else if (destinationMatcher
                instanceof StorageDestinationMatcher storageDestinationMatcher) {
            this.destinationPackages = null;
            StorageMatcher storageMatcher = storageDestinationMatcher.getStorageMatcher();
            if (storageMatcher instanceof SharedStorageMatcher sharedStorageMatcher) {
                this.destinationType = DESTINATION_TYPE_SHARED_STORAGE;
                for (int userAffiliatedState : sharedStorageMatcher.getUserAffiliatedStates()) {
                    stateMask |= (1 << userAffiliatedState);
                }
            } else if (storageMatcher instanceof PortableStorageMatcher) {
                this.destinationType = DESTINATION_TYPE_PORTABLE_STORAGE;
            } else {
                throw new IllegalArgumentException(
                        "Unsupported storage matcher: " + storageMatcher);
            }
        } else if (destinationMatcher == null) {
            this.destinationType = DESTINATION_TYPE_ANY;
            this.destinationPackages = null;
        } else {
            throw new IllegalArgumentException(
                    "Unsupported destination matcher: " + destinationMatcher);
        }
        this.stateMask = stateMask;

        int actionMask = 0;
        TransferActionMatcher transferActionMatcher = rule.getTransferActionMatcher();
        if (transferActionMatcher != null) {
            for (TransferAction action : transferActionMatcher.getTransferActions()) {
                actionMask |= (1 << action.getActionType());
            }
        }
        this.actionMask = actionMask;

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
     * @param destinationPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matches(
            @Nullable String sourcePackage,
            @Nullable String destinationPackage,
            int userAffiliatedState,
            int actionType) {
        return matches(
                sourcePackage,
                destinationPackage,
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
     * @param destinationPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param actionType the transfer action type
     * @return true if all criteria match and the rule explicitly specifies destination criteria
     *     matching the destination package, false otherwise.
     */
    public boolean matchesWithExplicitDestination(
            @Nullable String sourcePackage,
            @Nullable String destinationPackage,
            int userAffiliatedState,
            int actionType) {
        return matches(
                sourcePackage,
                destinationPackage,
                userAffiliatedState,
                actionType,
                /* requireExplicitDestinationMatch= */ true);
    }

    /**
     * Checks if a given event matches this rule's criteria for shared storage destinations.
     *
     * <p>This method is a specialized version of rule matching method for shared storage
     * destinations.
     *
     * @param sourcePackage the source package name
     * @param userAffiliatedState the user affiliated state
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matchesWithSharedStorageDestination(
            @Nullable String sourcePackage, int userAffiliatedState, int actionType) {
        return matchesSourceAndActionType(sourcePackage, actionType)
                && matchesSharedStorageDestination(userAffiliatedState);
    }

    /**
     * Checks if a given event matches this rule's criteria for portable storage destinations.
     *
     * <p>This method is a specialized version of rule matching method for portable storage
     * destinations.
     *
     * @param sourcePackage the source package name
     * @param actionType the transfer action type
     * @return true if all criteria match, false otherwise.
     */
    public boolean matchesWithPortableStorageDestination(
            @Nullable String sourcePackage, int actionType) {
        return matchesSourceAndActionType(sourcePackage, actionType)
                && matchesPortableStorageDestination();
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
     * @param destinationPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @return true if the criteria matches, false otherwise
     */
    public boolean matchesAppDestination(
            @Nullable String destinationPackage, int userAffiliatedState) {
        return matchesAppDestination(
                destinationPackage,
                userAffiliatedState,
                /* requireExplicitDestinationMatch= */ false);
    }

    /**
     * Resolves the most restrictive rule between two FastRules.
     *
     * <p>Priority of the rule in their original list is not considered in this method.
     *
     * @param firstRule the first FastRule
     * @param secondRule the second FastRule
     * @return the most restrictive FastRule, or null if both are null
     */
    public static FastRule resolveMostRestrictive(
            @Nullable FastRule firstRule, @Nullable FastRule secondRule) {
        if (firstRule == null) {
            return secondRule;
        }
        if (secondRule == null) {
            return firstRule;
        }
        return firstRule
                        .getOriginalRule()
                        .equals(
                                DataLeakPreventionRule.resolveMostRestrictive(
                                        firstRule.getOriginalRule(), secondRule.getOriginalRule()))
                ? firstRule
                : secondRule;
    }

    /**
     * Resolves the higher priority rule between two FastRules.
     *
     * <p>The priority of the rule is determined by the index in their original list, the smaller
     * the index, the higher the priority.
     *
     * @param firstRule the first FastRule
     * @param secondRule the second FastRule
     * @return the higher priority FastRule, or null if both are null
     */
    public static FastRule resolveHigherPriority(
            @Nullable FastRule firstRule, @Nullable FastRule secondRule) {
        if (firstRule == null) {
            return secondRule;
        }
        if (secondRule == null) {
            return firstRule;
        }
        return firstRule.indexInPoliciesList <= secondRule.indexInPoliciesList
                ? firstRule
                : secondRule;
    }

    private boolean matches(
            @Nullable String sourcePackage,
            @Nullable String destinationPackage,
            int userAffiliatedState,
            int actionType,
            boolean requireExplicitDestinationMatch) {
        return matchesSourceAndActionType(sourcePackage, actionType)
                && matchesAppDestination(
                        destinationPackage, userAffiliatedState, requireExplicitDestinationMatch);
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
     * @param destinationPackage the destination package name
     * @param userAffiliatedState the user affiliated state
     * @param requireExplicitDestinationMatch whether to require explicit destination matching
     * @return true if the criteria matches, false otherwise
     */
    private boolean matchesAppDestination(
            @Nullable String destinationPackage,
            int userAffiliatedState,
            boolean requireExplicitDestinationMatch) {
        if (destinationType != DESTINATION_TYPE_APP && destinationType != DESTINATION_TYPE_ANY) {
            // This rule is not an app destination rule.
            return false;
        }
        // 1. Check Destination Package.
        if (destinationPackages != null
                && (destinationPackage == null
                        || !destinationPackages.contains(destinationPackage))) {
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
        if (destinationPackages == null && requireExplicitDestinationMatch) {
            // If the destination packages of the rule are not set, it means the rule is a wildcard
            // rule. If explicit destination matching is required, return false.
            return false;
        }

        return true;
    }

    /**
     * Checks if a given partial event matches this rule's shared storage destination criteria.
     *
     * <p>If the destination type is DESTINATION_TYPE_ANY (original rule doesn't specify destination
     * matcher), this method returns true regardless of the {@code userAffiliatedState}.
     *
     * <p>If the destination type is DESTINATION_TYPE_SHARED_STORAGE (original rule specifies {@link
     * SharedStorageMatcher}), it matches the given user affiliated state if it is in the expected
     * state mask, or matches any state if the expected state mask is 0.
     *
     * <p>Otherwise, it returns false.
     *
     * @param userAffiliatedState the user affiliated state
     * @return true if the criteria matches, false otherwise
     */
    private boolean matchesSharedStorageDestination(int userAffiliatedState) {
        if (destinationType == DESTINATION_TYPE_ANY) {
            return true;
        }

        if (destinationType == DESTINATION_TYPE_SHARED_STORAGE) {
            return stateMask == 0 || (stateMask & (1 << userAffiliatedState)) != 0;
        }

        return false;
    }

    /**
     * Checks if a given partial event matches this rule's portable storage destination criteria.
     *
     * <p>If the destination type is DESTINATION_TYPE_ANY (original rule doesn't specify destination
     * matcher), this method returns true.
     *
     * <p>If the destination type is DESTINATION_TYPE_PORTABLE_STORAGE (original rule specifies
     * {@link PortableStorageMatcher}), this method returns true.
     *
     * <p>Otherwise, it returns false.
     *
     * @return true if the criteria matches, false otherwise
     */
    private boolean matchesPortableStorageDestination() {
        return destinationType == DESTINATION_TYPE_ANY
                || destinationType == DESTINATION_TYPE_PORTABLE_STORAGE;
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
