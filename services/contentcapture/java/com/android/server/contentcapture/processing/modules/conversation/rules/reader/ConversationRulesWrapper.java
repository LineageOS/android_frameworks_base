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

package com.android.server.contentcapture.processing.modules.conversation.rules.reader;

import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Helper class for loading, processing, and accessing {@link ConversationRule} configurations for
 * different packages and activities. This class is immutable.
 */
public final class ConversationRulesWrapper {
    private static final String TAG = "ConvRulesWrapper";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final List<ConversationRule> mRuleSets;
    private final Map<String, ConversationRule> mPackageNameRuleSet;
    private final Set<String> mPackages;
    private final Map<String, Set<String>> mPackageNameActivityNameMap;

  /**
     * Constructs an immutable ConversationRulesWrapper with the initial list of RuleSets.
     *
     * @param initialRuleSets The list of RuleSet objects to process.
     * @param context The Context used for querying package info.
     */
    public ConversationRulesWrapper(
            @Nullable List<ConversationRule> initialRuleSets, Context context) {
        List<ConversationRule> safeRuleSets =
                initialRuleSets != null
                        ? new ArrayList<>(initialRuleSets)
                        : Collections.emptyList();
        this.mRuleSets = Collections.unmodifiableList(safeRuleSets);

        Map<String, ConversationRule> packageNameToRuleSet = new HashMap<>();
        Map<String, Set<String>> packageNameToActivities = new HashMap<>();

        processRuleSetsInternal(
                this.mRuleSets, context, packageNameToRuleSet, packageNameToActivities);

        this.mPackageNameRuleSet = Collections.unmodifiableMap(packageNameToRuleSet);

        this.mPackageNameActivityNameMap = Collections.unmodifiableMap(packageNameToActivities);
        this.mPackages = Collections.unmodifiableSet(this.mPackageNameRuleSet.keySet());

        if (DEBUG) {
            Log.d(
                    TAG,
                    "Initialized ConversationRulesWrapper with "
                            + this.mRuleSets.size()
                            + " RuleSet(s). "
                            + mPackages.size()
                            + " packages loaded.");
        }
    }

  /** Gets the unmodifiable list of view semantics {@link ConversationRule}s. */
    public List<ConversationRule> getRuleSets() {
        return mRuleSets;
    }

  /** Gets an unmodifiable set of view semantics supported packages. */
    public Set<String> getSupportedPackages() {
        return mPackages;
    }

  /** Gets matched {@link ConversationRule} for a specific activity. */
    @Nullable
    public ConversationRule getMatchedRuleSet(
            @Nullable String packageName, @Nullable String activityName) {
        if (TextUtils.isEmpty(packageName) || TextUtils.isEmpty(activityName)) {
            return null;
        }
        ConversationRule candidate = mPackageNameRuleSet.get(packageName);
        if (candidate != null) {
            Set<String> activities = mPackageNameActivityNameMap.get(packageName);
            if (activities != null && activities.contains(activityName)) {
                return candidate;
            }
        }
        return null;
    }

  /** This method processes the list of RuleSets to populate the lookup maps. */
    private void processRuleSetsInternal(
            List<ConversationRule> ruleSets,
            Context context,
            Map<String, ConversationRule> packageNameToRuleSet,
            Map<String, Set<String>> packageNameToActivities) {
        for (ConversationRule ruleSet : ruleSets) {
            String packageName = ruleSet.getAppScope().getPackageName();
            if (TextUtils.isEmpty(packageName)) {
                Log.w(TAG, "RuleSet found with empty or null package name");
                continue;
            }

            if (!checkSdkVersion(ruleSet)) {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "Skipping rule set for package "
                                    + packageName
                                    + " due to SDK version mismatch. minSdk: "
                                    + ruleSet.getAppScope().getMinSdkVersion()
                                    + ", maxSdk: "
                                    + ruleSet.getAppScope().getMaxSdkVersion());
                }
                continue;
            }

            if (!checkPackageVersion(context, ruleSet)) {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "Skipping rule set for package "
                                    + packageName
                                    + " due to package version mismatch. minVersion: "
                                    + ruleSet.getAppScope().getMinPackageVersionCode()
                                    + ", maxVersion: "
                                    + ruleSet.getAppScope().getMaxPackageVersionCode());
                }
                continue;
            }

            if (packageNameToRuleSet.containsKey(packageName)) {
                Log.w(
                        TAG,
                        "Duplicate RuleSet definition for package: "
                                + packageName
                                + ". Overwriting.");
            }
            packageNameToRuleSet.put(packageName, ruleSet);

            if (DEBUG) {
                Log.d(TAG, "Processing rules for [" + packageName + "]");
            }
            List<ActivityMappingStrategy> activityRules =
                    ruleSet.getScreenRule().getActivityMappingStrategies();
            if (activityRules != null) {
                Set<String> packageActivities = new HashSet<>();
                for (ActivityMappingStrategy activityRule : activityRules) {
                    List<String> activities = activityRule.getActivityClassNames();
                    if (activities != null && !activities.isEmpty()) {
                        packageActivities.addAll(activities);
                        if (DEBUG) {
                            Log.d(
                                    TAG,
                                    "Adding activities for ["
                                            + packageName
                                            + "]: "
                                            + activities);
                        }
                    } else if (DEBUG) {
                        Log.d(
                                TAG,
                                "ActivityMappingStrategy found with empty or null activities list "
                                        + "for package: "
                                        + packageName);
                    }
                }
                if (!packageActivities.isEmpty()) {
                    packageNameToActivities.put(
                            packageName, Collections.unmodifiableSet(packageActivities));
                }
            }
        }
    }

    private boolean checkSdkVersion(ConversationRule ruleSet) {
        AppScope appScope = ruleSet.getAppScope();
        int minSdk = appScope.getMinSdkVersion();
        int maxSdk = appScope.getMaxSdkVersion();
        return (minSdk == 0 || minSdk <= Build.VERSION.SDK_INT_FULL)
                && (maxSdk == 0 || Build.VERSION.SDK_INT_FULL <= maxSdk);
    }

    private boolean checkPackageVersion(Context context, ConversationRule ruleSet) {
        AppScope appScope = ruleSet.getAppScope();
        long minVersion = appScope.getMinPackageVersionCode();
        long maxVersion = appScope.getMaxPackageVersionCode();
        if (minVersion == AppScope.VERSION_CODE_UNSET
                && maxVersion == AppScope.VERSION_CODE_UNSET) {
            return true;
        }
        try {
            PackageInfo info =
                    context.getPackageManager().getPackageInfo(appScope.getPackageName(), 0);
            long installedVersion = info.getLongVersionCode();
            return (minVersion == AppScope.VERSION_CODE_UNSET
                            || installedVersion >= minVersion)
                    && (maxVersion == AppScope.VERSION_CODE_UNSET
                            || installedVersion <= maxVersion);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
