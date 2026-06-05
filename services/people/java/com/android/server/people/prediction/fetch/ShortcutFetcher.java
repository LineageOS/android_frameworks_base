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
import android.app.people.Constants;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.content.Context;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShareTargetId;
import android.content.pm.ShortcutId;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserPackage;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseArrayMap;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Fetcher implementation that retrieves shortcuts using {@link LauncherApps}. */
public class ShortcutFetcher implements Fetcher {

    private static final String TAG = "ShortcutFetcher";

    private static ShortcutFetcher sInstance;

    private final Context mSystemContext;

    private ShortcutFetcher(Context systemContext) {
        mSystemContext = systemContext;
    }

    @NonNull
    public static synchronized ShortcutFetcher getInstance(Context systemContext) {
        if (sInstance == null) {
            sInstance = new ShortcutFetcher(systemContext);
        }
        return sInstance;
    }

    @VisibleForTesting
    static synchronized void resetInstance() {
        sInstance = null;
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.ACCESS_SHORTCUTS)
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        EntityStore.Builder builder = new EntityStore.Builder();

        // TODO: b/506047704 - Check if android.permission.ACCESS_BASIC_SHORTCUT_INFO is
        // applicable here once it is added.
        if (mSystemContext.checkCallingOrSelfPermission(Manifest.permission.ACCESS_SHORTCUTS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "ACCESS_SHORTCUTS permission not granted.");
            return builder;
        }

        LauncherApps launcherApps =
                requestContext.getCallingContext().getSystemService(LauncherApps.class);
        if (launcherApps == null) {
            return builder;
        }

        UserManager userManager =
                requestContext.getCallingContext().getSystemService(UserManager.class);
        if (userManager == null) {
            return builder;
        }

        ShortcutQuery query = createShortcutQuery();

        UserHandle callingUser = requestContext.getCallingContext().getUser();
        if (canQueryShortcuts(callingUser, userManager)) {
            try {
                List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, callingUser);
                if (shortcuts != null) {
                    processShortcuts(
                            shortcuts,
                            requestContext.getRequiredFeatures(),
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
        if (mSystemContext.checkCallingOrSelfPermission(Manifest.permission.ACCESS_SHORTCUTS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "ACCESS_SHORTCUTS permission not granted.");
            return builder;
        }

        LauncherApps launcherApps =
                requestContext.getCallingContext().getSystemService(LauncherApps.class);
        if (launcherApps == null) {
            return builder;
        }

        UserManager userManager =
                requestContext.getCallingContext().getSystemService(UserManager.class);
        if (userManager == null) {
            return builder;
        }

        SparseArrayMap<String, Set<String>> userPackageToShortcutIds = new SparseArrayMap<>();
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
            if (userPackage != null && id != null) {
                // TODO b/517177831: Filter out non-calling users here and simplify
                // userPackageToShortcutIds to ArrayMap<package, shortcutIds>.
                int userId = userPackage.userId;
                String pkg = userPackage.packageName;

                Set<String> ids = userPackageToShortcutIds.get(userId, pkg);
                if (ids == null) {
                    ids = new ArraySet<>();
                    userPackageToShortcutIds.add(userId, pkg, ids);
                }
                ids.add(id);
            }
        }

        for (int i = 0; i < userPackageToShortcutIds.numMaps(); i++) {
            int userId = userPackageToShortcutIds.keyAt(i);
            int numElements = userPackageToShortcutIds.numElementsForKeyAt(i);
            UserHandle user = UserHandle.of(userId);

            UserHandle callingUser = requestContext.getCallingContext().getUser();
            if (userId != callingUser.getIdentifier()) {
                Log.w(TAG, "ShortcutFetcher only supports same user.");
                continue;
            }

            if (!canQueryShortcuts(user, userManager)) {
                continue;
            }

            for (int j = 0; j < numElements; j++) {
                String pkg = userPackageToShortcutIds.keyAt(i, j);
                Set<String> ids = userPackageToShortcutIds.valueAt(i, j);

                ShortcutQuery query = createShortcutQuery();
                query.setPackage(pkg);
                query.setShortcutIds(new ArrayList<>(ids));

                try {
                    List<ShortcutInfo> shortcuts = launcherApps.getShortcuts(query, user);
                    if (shortcuts != null) {
                        processShortcuts(
                                shortcuts,
                                requestContext.getRequiredFeatures(),
                                builder,
                                user.getIdentifier());
                    }
                } catch (Exception e) {
                    Log.e(
                            TAG,
                            "Failed to get shortcuts for package: " + pkg + " and user: " + user,
                            e);
                }
            }
        }

        return builder;
    }

    @NonNull
    private ShortcutQuery createShortcutQuery() {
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
    private boolean canQueryShortcuts(@NonNull UserHandle user, @NonNull UserManager userManager) {
        return userManager.isUserUnlocked(user)
                && userManager.isUserRunning(user)
                && !userManager.isQuietModeEnabled(user);
    }

    private boolean isShareTarget(@NonNull ShortcutInfo shortcut) {
        return shortcut.getCategories() != null && !shortcut.getCategories().isEmpty();
    }

    private void processShortcuts(
            @NonNull List<ShortcutInfo> shortcuts,
            @NonNull Set<Integer> requiredFeatures,
            @NonNull EntityStore.Builder storeBuilder,
            int userId) {
        boolean fetchLabel = requiredFeatures.contains(Constants.SHORTCUT_LABEL);
        boolean fetchRank = requiredFeatures.contains(Constants.SHORTCUT_RANK);
        boolean fetchIsPinned = requiredFeatures.contains(Constants.SHORTCUT_IS_PINNED);
        boolean fetchLastChangeTime =
                requiredFeatures.contains(Constants.SHORTCUT_LAST_CHANGE_TIME_MILLIS);

        for (ShortcutInfo shortcut : shortcuts) {
            // Filter to share targets
            if (!isShareTarget(shortcut)) {
                continue;
            }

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
                            Constants.SHORTCUT_LABEL, Feature.stringFeature(label.toString()));
                }
            }
            if (fetchRank && shortcut.hasRank()) {
                builder.addOrMergeFeature(
                        Constants.SHORTCUT_RANK,
                        Feature.doubleFeature((double) shortcut.getRank()));
            }
            if (fetchIsPinned && shortcut.isPinned()) {
                builder.addOrMergeFeature(
                        Constants.SHORTCUT_IS_PINNED, Feature.booleanFeature(true));
            }
            if (fetchLastChangeTime) {
                builder.addOrMergeFeature(
                        Constants.SHORTCUT_LAST_CHANGE_TIME_MILLIS,
                        Feature.longFeature(shortcut.getLastChangedTimestamp()));
            }

            storeBuilder.addOrMergeEntity(builder.build());
        }
    }
}
