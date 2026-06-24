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

package com.android.server.people.prediction.linkage;

import android.annotation.NonNull;
import android.app.people.EntityId;
import android.content.Context;
import android.content.pm.ShortcutId;
import android.database.sqlite.SQLiteDatabase;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LongSparseArray;
import android.util.SparseArray;

import com.android.server.people.prediction.linkage.EntityEdgeContract.CoupledEdge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Maintains and maps linkages between {@link EntityId}s by querying the SQLite database cache. */
/* package */ final class EntityLinkageManager {

    private static final Set<Integer> SHORTCUT_AND_APP_IDS =
            Set.of(EntityId.TYPE_SHORTCUT_ID, EntityId.TYPE_USER_PACKAGE);

    private static final SparseArray<EntityLinkageManager> sInstances = new SparseArray<>();

    /* package */ static synchronized EntityLinkageManager getInstance(@NonNull Context context) {
        int userId = context.getUserId();
        EntityLinkageManager instance = sInstances.get(userId);
        if (instance == null) {
            instance = new EntityLinkageManager(context, new EntityEdgeDbHelper(context));
            sInstances.put(userId, instance);
        }
        return instance;
    }

    private final Context mContext;
    private final EntityEdgeDbHelper mDbHelper;

    /* package */ EntityLinkageManager(
            @NonNull Context context, @NonNull EntityEdgeDbHelper dbHelper) {
        mContext = context;
        mDbHelper = dbHelper;
    }

    /**
     * Returns an {@link EntityIdMapper} with the mappings associated with the specified {@link
     * EntityId}s.
     *
     * @param keys Lookup keys. They are expected to be normalized.
     * @param otherEntityTypes Other types of {@link EntityId} that need to be translated from or
     *     to. If empty, always look up the edges from the database. If specified, check if all
     *     relevant linkages can be resolved directly within {@code keys} and only query the
     *     database otherwise.
     */
    @NonNull
    /* package */ EntityIdMapper getEntityLinkages(
            @NonNull Set<EntityId> keys, @NonNull Set<Integer> otherEntityTypes) {
        if (keys.isEmpty()) {
            return EntityIdMapper.EMPTY;
        }

        EntityIdCache cache = new EntityIdCache(mContext.getUserId());

        if (!otherEntityTypes.isEmpty()) {
            Set<Integer> sourceEntityTypes = new ArraySet<>();
            for (EntityId id : keys) {
                sourceEntityTypes.add(id.getType());
            }

            // If only one entity type is involved and it's the same as the target, no-op.
            if (sourceEntityTypes.size() == 1 && sourceEntityTypes.equals(otherEntityTypes)) {
                return EntityIdMapper.EMPTY;
            }

            Set<Integer> allEntityTypes = new ArraySet<>(sourceEntityTypes);
            allEntityTypes.addAll(otherEntityTypes);
            if (allEntityTypes.equals(SHORTCUT_AND_APP_IDS)
                    && !(sourceEntityTypes.contains(EntityId.TYPE_USER_PACKAGE)
                            && otherEntityTypes.contains(EntityId.TYPE_SHORTCUT_ID))) {

                // Shortcut-to-App mappings can be resolved in-memory using the package name
                // embedded inside the ShortcutId. This allows us to bypass database querying.
                List<EntityCluster> clusters = new ArrayList<>();
                for (EntityId id : keys) {
                    ShortcutId shortcutId = id.getShortcutId();
                    if (id.getType() != EntityId.TYPE_SHORTCUT_ID || shortcutId == null) {
                        continue;
                    }
                    EntityId appEid =
                            cache.getAppPackageId(shortcutId.getUserPackage().packageName);
                    clusters.add(
                            new EntityCluster(
                                    id,
                                    Set.of(
                                            new AnnotatedEntityId(
                                                    appEid, AnnotatedEntityId.Provenance.NATIVE))));
                }
                return new EntityIdMapper(clusters);
            }
        }

        // Perform 2-hop database expansion in a read-only transaction
        Set<CoupledEdge> edges =
                mDbHelper.readOnlyTransaction(db -> getEdgesFromDb(db, keys, cache));

        return edges == null || edges.isEmpty()
                ? EntityIdMapper.EMPTY
                : new EntityIdMapper(buildEntityClusters(edges, cache));
    }

    private Set<CoupledEdge> getEdgesFromDb(
            @NonNull SQLiteDatabase db, @NonNull Set<EntityId> keys, @NonNull EntityIdCache cache) {
        Set<CoupledEdge> firstHop = queryEdges(db, keys);
        if (firstHop.isEmpty()) {
            return Collections.emptySet();
        }

        // Extract L2 hop keys (only contact IDs and shortcut IDs are valid expansion roots)
        Set<Long> contactIdsL2 = new ArraySet<>();
        Map<String, Set<String>> shortcutIdsL2 = new ArrayMap<>();

        for (CoupledEdge edge : firstHop) {
            if (edge.contactId() != null && !keys.contains(cache.getContactId(edge.contactId()))) {
                contactIdsL2.add(edge.contactId());
            }
            if (edge.shortcutId() != null && edge.appPackageName() != null) {
                EntityId shortcutEid =
                        cache.getShortcutId(edge.appPackageName(), edge.shortcutId());
                if (!keys.contains(shortcutEid)) {
                    shortcutIdsL2
                            .computeIfAbsent(edge.appPackageName(), k -> new ArraySet<>())
                            .add(edge.shortcutId());
                }
            }
        }

        if (contactIdsL2.isEmpty() && shortcutIdsL2.isEmpty()) {
            return firstHop;
        }

        queryEdges(
                db,
                contactIdsL2,
                shortcutIdsL2,
                Collections.emptySet(),
                Collections.emptySet(),
                firstHop);
        return firstHop;
    }

    private Set<CoupledEdge> queryEdges(@NonNull SQLiteDatabase db, @NonNull Set<EntityId> ids) {
        Set<Long> contactIds = new ArraySet<>();
        Map<String, Set<String>> shortcutIds = new ArrayMap<>();
        Set<String> appPackages = new ArraySet<>();
        Set<String> fieldIds = new ArraySet<>();

        for (EntityId id : ids) {
            switch (id.getType()) {
                case EntityId.TYPE_CONTACT_ID -> contactIds.add(id.getContactId());
                case EntityId.TYPE_SHORTCUT_ID -> {
                    if (id.getShortcutId() != null) {
                        shortcutIds
                                .computeIfAbsent(
                                        id.getShortcutId().getUserPackage().packageName,
                                        k -> new ArraySet<>())
                                .add(id.getShortcutId().getId());
                    }
                }
                case EntityId.TYPE_USER_PACKAGE -> {
                    if (id.getUserPackage() != null) {
                        appPackages.add(id.getUserPackage().packageName);
                    }
                }
                case EntityId.TYPE_EMAIL_ADDRESS -> fieldIds.add(id.getEmailAddress());
                case EntityId.TYPE_PHONE_NUMBER -> fieldIds.add(id.getPhoneNumber());
                case EntityId.TYPE_NAME -> fieldIds.add(id.getName());
            }
        }
        Set<CoupledEdge> edges = new ArraySet<>();
        queryEdges(db, contactIds, shortcutIds, appPackages, fieldIds, edges);
        return edges;
    }

    private void queryEdges(
            @NonNull SQLiteDatabase db,
            @NonNull Set<Long> contactIds,
            @NonNull Map<String, Set<String>> shortcutIds,
            @NonNull Set<String> appPackages,
            @NonNull Set<String> fieldIds,
            @NonNull Set<CoupledEdge> outEdges) {
        if (!contactIds.isEmpty() || !fieldIds.isEmpty()) {
            outEdges.addAll(EntityEdgeDbHelper.getContactCentricEdges(db, contactIds, fieldIds));
        }
        if (!shortcutIds.isEmpty() || !fieldIds.isEmpty()) {
            outEdges.addAll(EntityEdgeDbHelper.getShortcutCentricEdges(db, shortcutIds, fieldIds));
        }
        if (!appPackages.isEmpty()) {
            outEdges.addAll(EntityEdgeDbHelper.getShortcutAppEdges(db, appPackages));
        }
    }

    private List<EntityCluster> buildEntityClusters(
            @NonNull Set<CoupledEdge> edges, @NonNull EntityIdCache cache) {
        LongSparseArray<Set<AnnotatedEntityId>> contactMembers = new LongSparseArray<>();
        Map<String, Map<String, Set<AnnotatedEntityId>>> shortcutMembers = new ArrayMap<>();

        for (CoupledEdge edge : edges) {
            EntityId fieldEid = null;
            if (edge.fieldType() != null && edge.fieldId() != null) {
                fieldEid = cache.getFieldId(edge.fieldType(), edge.fieldId());
            } else if (edge.fieldId() != null && !edge.fieldId().isEmpty()) {
                fieldEid = cache.getFieldId(EntityId.TYPE_NAME, edge.fieldId());
            }

            // 1. Populate Contact clusters
            if (edge.contactId() != null && fieldEid != null) {
                long cId = edge.contactId();
                Set<AnnotatedEntityId> members = contactMembers.get(cId);
                if (members == null) {
                    members = new ArraySet<>();
                    contactMembers.put(cId, members);
                }
                members.add(new AnnotatedEntityId(fieldEid, AnnotatedEntityId.Provenance.NATIVE));
            }

            // 2. Populate Shortcut clusters
            if (edge.shortcutId() != null && edge.appPackageName() != null) {
                String pkg = edge.appPackageName();
                String shortcutId = edge.shortcutId();
                Map<String, Set<AnnotatedEntityId>> pkgShortcuts =
                        shortcutMembers.computeIfAbsent(pkg, k -> new ArrayMap<>());
                Set<AnnotatedEntityId> members =
                        pkgShortcuts.computeIfAbsent(shortcutId, k -> new ArraySet<>());
                members.add(
                        new AnnotatedEntityId(
                                cache.getAppPackageId(pkg), AnnotatedEntityId.Provenance.NATIVE));
                if (fieldEid != null) {
                    members.add(
                            new AnnotatedEntityId(fieldEid, AnnotatedEntityId.Provenance.INFERRED));
                }
            }
        }

        List<EntityCluster> clusters = new ArrayList<>();

        for (int i = 0; i < contactMembers.size(); i++) {
            long cId = contactMembers.keyAt(i);
            clusters.add(new EntityCluster(cache.getContactId(cId), contactMembers.valueAt(i)));
        }
        for (Map.Entry<String, Map<String, Set<AnnotatedEntityId>>> pkgEntry :
                shortcutMembers.entrySet()) {
            String pkg = pkgEntry.getKey();
            for (Map.Entry<String, Set<AnnotatedEntityId>> sEntry :
                    pkgEntry.getValue().entrySet()) {
                String sId = sEntry.getKey();
                EntityId shortcutEid = cache.getShortcutId(pkg, sId);
                clusters.add(new EntityCluster(shortcutEid, sEntry.getValue()));
            }
        }

        return clusters;
    }
}
