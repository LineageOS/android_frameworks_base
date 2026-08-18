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

package com.android.server.people.prediction.fetch;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShareTargetId;
import android.content.pm.ShortcutId;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserPackage;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Fetcher implementation that retrieves shortcuts using {@link LauncherApps}. */
public final class ShortcutFetcher implements Fetcher {
    private static final String TAG = ShortcutFetcher.class.getSimpleName();

    private ShortcutFetcher() {}

    private static final class FetcherHolder {
        static final ShortcutFetcher INSTANCE = new ShortcutFetcher();
    }

    @NonNull
    public static ShortcutFetcher getInstance() {
        return FetcherHolder.INSTANCE;
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.ACCESS_SHORTCUTS)
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        EntityStore.Builder builder = new EntityStore.Builder();

        // TODO: b/506047704 - Check if android.permission.ACCESS_BASIC_SHORTCUT_INFO is
        // applicable here once it is added.
        if (requestContext.systemContext.checkCallingOrSelfPermission(
                        Manifest.permission.ACCESS_SHORTCUTS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "ACCESS_SHORTCUTS permission not granted.");
            return builder;
        }

        LauncherApps launcherApps =
                requestContext.callingContext.getSystemService(LauncherApps.class);
        if (launcherApps == null) {
            return builder;
        }

        UserManager userManager = requestContext.callingContext.getSystemService(UserManager.class);
        if (userManager == null) {
            return builder;
        }

        ShortcutQuery query = createShortcutQuery();

        UserHandle callingUser = requestContext.callingContext.getUser();
        if (canQueryShortcuts(callingUser, userManager)) {
            try {
                List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, callingUser);
                if (shortcuts != null) {
                    processShortcuts(
                            shortcuts,
                            requestContext.requiredFeatures,
                            builder,
                            callingUser.getIdentifier());
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to get shortcuts for user: " + callingUser, e);
            }
        }

        return builder;
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.ACCESS_SHORTCUTS)
    public EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities) {
        EntityStore.Builder builder = new EntityStore.Builder();

        // TODO: b/506047704 - Check if android.permission.ACCESS_BASIC_SHORTCUT_INFO is
        // applicable here once it is added.
        if (requestContext.systemContext.checkCallingOrSelfPermission(
                        Manifest.permission.ACCESS_SHORTCUTS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "ACCESS_SHORTCUTS permission not granted.");
            return builder;
        }

        LauncherApps launcherApps =
                requestContext.callingContext.getSystemService(LauncherApps.class);
        if (launcherApps == null) {
            return builder;
        }

        UserManager userManager = requestContext.callingContext.getSystemService(UserManager.class);
        if (userManager == null) {
            return builder;
        }

        UserHandle callingUser = requestContext.callingContext.getUser();
        int callingUserId = callingUser.getIdentifier();

        if (!canQueryShortcuts(callingUser, userManager)) {
            return builder;
        }

        ArrayMap<String, ArraySet<String>> packageToShortcutIds = new ArrayMap<>();
        for (EntityId entityId : targetEntities) {
            UserPackage userPackage = null;
            String id = null;
            switch (entityId.getType()) {
                case EntityId.TYPE_SHORTCUT_ID -> {
                    ShortcutId shortcutId = entityId.getShortcutId();
                    if (shortcutId != null) {
                        userPackage = shortcutId.getUserPackage();
                        id = shortcutId.getId();
                    }
                }
                case EntityId.TYPE_SHARE_TARGET_ID -> {
                    ShareTargetId shareTargetId = entityId.getShareTargetId();
                    if (shareTargetId != null) {
                        userPackage = shareTargetId.getUserPackage();
                        id = shareTargetId.getId();
                    }
                }
            }
            if (userPackage != null && id != null && userPackage.userId == callingUserId) {
                String pkg = userPackage.packageName;
                packageToShortcutIds.computeIfAbsent(pkg, k -> new ArraySet<>()).add(id);
            }
        }

        for (int i = 0; i < packageToShortcutIds.size(); i++) {
            String pkg = packageToShortcutIds.keyAt(i);
            ArraySet<String> ids = packageToShortcutIds.valueAt(i);

            ShortcutQuery query = createShortcutQuery();
            query.setPackage(pkg);
            List<String> idList = new ArrayList<>(ids.size());
            for (int j = 0; j < ids.size(); j++) {
                idList.add(ids.valueAt(j));
            }
            query.setShortcutIds(idList);

            try {
                List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, callingUser);
                if (shortcuts != null) {
                    processShortcuts(
                            shortcuts, requestContext.requiredFeatures, builder, callingUserId);
                }
            } catch (Exception e) {
                Log.e(
                        TAG,
                        "Failed to get shortcuts for package: " + pkg + " and user: " + callingUser,
                        e);
            }
        }

        return builder;
    }

    @NonNull
    private static ShortcutQuery createShortcutQuery() {
        ShortcutQuery query = new ShortcutQuery();
        query.setQueryFlags(
                ShortcutQuery.FLAG_MATCH_DYNAMIC
                        | ShortcutQuery.FLAG_MATCH_CACHED
                        | ShortcutQuery.FLAG_MATCH_PINNED
                        | ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER);
        return query;
    }

    // False positive: user is always calling user
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private static boolean canQueryShortcuts(
            @NonNull UserHandle user, @NonNull UserManager userManager) {
        return userManager.isUserUnlocked(user)
                && userManager.isUserRunning(user)
                && !userManager.isQuietModeEnabled(user);
    }

    private static boolean isShareTarget(@NonNull ShortcutInfo shortcut) {
        return shortcut.getCategories() != null && !shortcut.getCategories().isEmpty();
    }

    private static void processShortcuts(
            @NonNull List<ShortcutInfo> shortcuts,
            @NonNull Set<Integer> requiredFeatures,
            @NonNull EntityStore.Builder storeBuilder,
            int userId) {
        boolean fetchLabel = requiredFeatures.contains(FeatureId.FEATURE_SHORTCUT_LABEL);
        boolean fetchRank = requiredFeatures.contains(FeatureId.FEATURE_SHORTCUT_RANK);
        boolean fetchIsPinned = requiredFeatures.contains(FeatureId.FEATURE_SHORTCUT_IS_PINNED);
        boolean fetchLastChangeTime =
                requiredFeatures.contains(FeatureId.FEATURE_SHORTCUT_LAST_CHANGE_TIME_MILLIS);
        boolean fetchIsShareTarget =
                requiredFeatures.contains(FeatureId.FEATURE_SHORTCUT_IS_SHARE_TARGET);

        for (ShortcutInfo shortcut : shortcuts) {
            UserPackage userPackage = UserPackage.of(userId, shortcut.getPackage());
            ShortcutId shortcutId = new ShortcutId(userPackage, shortcut.getId());
            EntityId id = EntityId.shortcutId(shortcutId);

            EntityInternal.Builder builder = new EntityInternal.Builder(id);

            if (fetchLabel) {
                CharSequence label = shortcut.getShortLabel();
                if (label == null || label.length() == 0) {
                    label = shortcut.getLongLabel();
                }
                if (label != null) {
                    builder.addOrMergeFeature(
                            FeatureId.FEATURE_SHORTCUT_LABEL,
                            Feature.stringFeature(label.toString()));
                }
            }
            if (fetchRank && shortcut.hasRank()) {
                builder.addOrMergeFeature(
                        FeatureId.FEATURE_SHORTCUT_RANK,
                        Feature.doubleFeature((double) shortcut.getRank()));
            }
            if (fetchIsPinned && shortcut.isPinned()) {
                builder.addOrMergeFeature(
                        FeatureId.FEATURE_SHORTCUT_IS_PINNED, Feature.booleanFeature(true));
            }
            if (fetchLastChangeTime) {
                builder.addOrMergeFeature(
                        FeatureId.FEATURE_SHORTCUT_LAST_CHANGE_TIME_MILLIS,
                        Feature.longFeature(shortcut.getLastChangedTimestamp()));
            }
            if (fetchIsShareTarget && isShareTarget(shortcut)) {
                builder.addOrMergeFeature(
                        FeatureId.FEATURE_SHORTCUT_IS_SHARE_TARGET, Feature.booleanFeature(true));
            }

            storeBuilder.addOrMergeEntity(builder.build());
        }
    }
}
