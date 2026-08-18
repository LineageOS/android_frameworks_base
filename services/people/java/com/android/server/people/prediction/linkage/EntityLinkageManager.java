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
import android.annotation.Nullable;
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
import java.util.Set;

/** Maintains and maps linkages between {@link EntityId}s by querying the SQLite database cache. */
public final class EntityLinkageManager {

    private static final Set<Integer> SHORTCUT_AND_APP_IDS =
            Set.of(EntityId.TYPE_SHORTCUT_ID, EntityId.TYPE_USER_PACKAGE);

    private static final SparseArray<EntityLinkageManager> sInstances = new SparseArray<>();

    public static synchronized EntityLinkageManager getInstance(@NonNull Context context) {
        return sInstances.compute(
                context.getUserId(),
                (__, existing) ->
                        existing != null
                                ? existing
                                : new EntityLinkageManager(
                                        context, new EntityEdgeDbHelper(context)));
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
    public EntityIdMapper getEntityLinkages(
            @NonNull Set<EntityId> keys, @NonNull Set<Integer> otherEntityTypes) {
        if (keys.isEmpty()) {
            return EntityIdMapper.EMPTY;
        }

        EntityIdCache cache = new EntityIdCache(mContext.getUserId());

        if (!otherEntityTypes.isEmpty()) {
            ArraySet<Integer> sourceEntityTypes = new ArraySet<>();
            for (EntityId id : keys) {
                sourceEntityTypes.add(id.getType());
            }

            // If only one entity type is involved and it's the same as the target, no-op.
            if (sourceEntityTypes.size() == 1 && sourceEntityTypes.equals(otherEntityTypes)) {
                return EntityIdMapper.EMPTY;
            }

            ArraySet<Integer> allEntityTypes = new ArraySet<>(sourceEntityTypes);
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
                    ArraySet<AnnotatedEntityId> members = new ArraySet<>(/* capacity= */ 1);
                    members.add(new AnnotatedEntityId(appEid, AnnotatedEntityId.Provenance.NATIVE));
                    clusters.add(new EntityCluster(id, members));
                }
                return new EntityIdMapper(clusters);
            }
        }

        // Perform 2-hop database expansion in a read-only transaction
        ArraySet<CoupledEdge> edges =
                mDbHelper.readOnlyTransaction(db -> getEdgesFromDb(db, keys, cache));

        return edges == null || edges.isEmpty()
                ? EntityIdMapper.EMPTY
                : new EntityIdMapper(buildEntityClusters(edges, cache));
    }

    private ArraySet<CoupledEdge> getEdgesFromDb(
            @NonNull SQLiteDatabase db, @NonNull Set<EntityId> keys, @NonNull EntityIdCache cache) {
        ArraySet<CoupledEdge> firstHop = queryEdges(db, keys);
        if (firstHop.isEmpty()) {
            return new ArraySet<>();
        }

        // Extract L2 hop keys (only contact IDs and shortcut IDs are valid expansion roots)
        ArraySet<Long> contactIdsL2 = new ArraySet<>();
        ArrayMap<String, ArraySet<String>> shortcutIdsL2 = new ArrayMap<>();

        for (int i = 0; i < firstHop.size(); i++) {
            CoupledEdge edge = firstHop.valueAt(i);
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
                /* appPackages= */ new ArraySet<>(),
                /* fieldIds= */ new ArraySet<>(),
                firstHop);
        return firstHop;
    }

    private ArraySet<CoupledEdge> queryEdges(
            @NonNull SQLiteDatabase db, @NonNull Set<EntityId> ids) {
        ArraySet<Long> contactIds = new ArraySet<>();
        ArrayMap<String, ArraySet<String>> shortcutIds = new ArrayMap<>();
        ArraySet<String> appPackages = new ArraySet<>();
        ArraySet<String> fieldIds = new ArraySet<>();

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
        ArraySet<CoupledEdge> edges = new ArraySet<>();
        queryEdges(db, contactIds, shortcutIds, appPackages, fieldIds, edges);
        return edges;
    }

    private void queryEdges(
            @NonNull SQLiteDatabase db,
            @NonNull ArraySet<Long> contactIds,
            @NonNull ArrayMap<String, ArraySet<String>> shortcutIds,
            @NonNull ArraySet<String> appPackages,
            @NonNull ArraySet<String> fieldIds,
            @NonNull ArraySet<CoupledEdge> outEdges) {
        if (!contactIds.isEmpty() || !fieldIds.isEmpty()) {
            ArraySet<CoupledEdge> edges =
                    EntityEdgeDbHelper.getContactCentricEdges(db, contactIds, fieldIds);
            for (int i = 0; i < edges.size(); i++) {
                outEdges.add(edges.valueAt(i));
            }
        }
        if (!shortcutIds.isEmpty() || !fieldIds.isEmpty()) {
            ArraySet<CoupledEdge> edges =
                    EntityEdgeDbHelper.getShortcutCentricEdges(db, shortcutIds, fieldIds);
            for (int i = 0; i < edges.size(); i++) {
                outEdges.add(edges.valueAt(i));
            }
        }
        if (!appPackages.isEmpty()) {
            ArraySet<CoupledEdge> edges = EntityEdgeDbHelper.getShortcutAppEdges(db, appPackages);
            for (int i = 0; i < edges.size(); i++) {
                outEdges.add(edges.valueAt(i));
            }
        }
    }

    private List<EntityCluster> buildEntityClusters(
            @NonNull ArraySet<CoupledEdge> edges, @NonNull EntityIdCache cache) {
        LongSparseArray<ArraySet<AnnotatedEntityId>> contactMembers = new LongSparseArray<>();
        ArrayMap<String, ArrayMap<String, ArraySet<AnnotatedEntityId>>> shortcutMembers =
                new ArrayMap<>();

        for (int i = 0; i < edges.size(); i++) {
            CoupledEdge edge = edges.valueAt(i);
            EntityId fieldEid = null;
            if (edge.fieldType() != null && edge.fieldId() != null) {
                fieldEid = cache.getFieldId(edge.fieldType(), edge.fieldId());
            } else if (edge.fieldId() != null && !edge.fieldId().isEmpty()) {
                fieldEid = cache.getFieldId(EntityId.TYPE_NAME, edge.fieldId());
            }

            // 1. Populate Contact clusters
            if (edge.contactId() != null && fieldEid != null) {
                ArraySet<AnnotatedEntityId> members =
                        contactMembers.compute(
                                edge.contactId(),
                                (__, existing) -> existing != null ? existing : new ArraySet<>());
                members.add(new AnnotatedEntityId(fieldEid, AnnotatedEntityId.Provenance.NATIVE));
            }

            // 2. Populate Shortcut clusters
            if (edge.shortcutId() != null && edge.appPackageName() != null) {
                String pkg = edge.appPackageName();
                String shortcutId = edge.shortcutId();
                ArrayMap<String, ArraySet<AnnotatedEntityId>> pkgShortcuts =
                        shortcutMembers.computeIfAbsent(pkg, k -> new ArrayMap<>());
                ArraySet<AnnotatedEntityId> members =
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
        for (int i = 0; i < shortcutMembers.size(); i++) {
            String pkg = shortcutMembers.keyAt(i);
            ArrayMap<String, ArraySet<AnnotatedEntityId>> pkgShortcuts = shortcutMembers.valueAt(i);
            for (int j = 0; j < pkgShortcuts.size(); j++) {
                EntityId shortcutEid = cache.getShortcutId(pkg, pkgShortcuts.keyAt(j));
                clusters.add(new EntityCluster(shortcutEid, pkgShortcuts.valueAt(j)));
            }
        }

        return clusters;
    }

    @Nullable
    private static String getFieldKey(@NonNull EntityId id) {
        return switch (id.getType()) {
            case EntityId.TYPE_EMAIL_ADDRESS -> id.getEmailAddress();
            case EntityId.TYPE_PHONE_NUMBER -> id.getPhoneNumber();
            case EntityId.TYPE_NAME -> id.getName();
            default -> null;
        };
    }

    private static ArraySet<EntityField> filterValidContactFields(
            @NonNull ArraySet<EntityId> fields) {
        ArraySet<EntityField> valid = new ArraySet<>();
        for (int i = 0; i < fields.size(); i++) {
            EntityId id = fields.valueAt(i);
            int type = id.getType();
            String key = getFieldKey(id);
            if (key != null) {
                valid.add(new EntityField(type, key));
            }
        }
        return valid;
    }

    private static ArraySet<String> filterValidShortcutFields(@NonNull ArraySet<EntityId> fields) {
        ArraySet<String> valid = new ArraySet<>();
        for (int i = 0; i < fields.size(); i++) {
            EntityId id = fields.valueAt(i);
            String key = getFieldKey(id);
            if (key != null) {
                valid.add(key);
            }
        }
        return valid;
    }

    private static LongSparseArray<ArraySet<EntityField>> filterValidContacts(
            @NonNull LongSparseArray<ArraySet<EntityId>> contacts) {
        LongSparseArray<ArraySet<EntityField>> filtered = new LongSparseArray<>(contacts.size());
        for (int i = 0; i < contacts.size(); i++) {
            long contactId = contacts.keyAt(i);
            ArraySet<EntityId> fields = contacts.valueAt(i);
            if (fields != null) {
                ArraySet<EntityField> validFields = filterValidContactFields(fields);
                if (!validFields.isEmpty()) {
                    filtered.append(contactId, validFields);
                }
            }
        }
        return filtered;
    }

    private static ArrayMap<String, ArrayMap<String, ArraySet<String>>> filterValidShortcuts(
            @NonNull ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts) {
        ArrayMap<String, ArrayMap<String, ArraySet<String>>> filtered = new ArrayMap<>();
        for (int i = 0; i < shortcuts.size(); i++) {
            String pkg = shortcuts.keyAt(i);
            if (pkg.isEmpty()) continue;
            ArrayMap<String, ArraySet<EntityId>> pkgShortcuts = shortcuts.valueAt(i);
            if (pkgShortcuts == null) continue;
            for (int j = 0; j < pkgShortcuts.size(); j++) {
                String shortcutId = pkgShortcuts.keyAt(j);
                if (shortcutId.isEmpty()) continue;
                ArraySet<EntityId> fields = pkgShortcuts.valueAt(j);
                if (fields != null) {
                    ArraySet<String> validFields = filterValidShortcutFields(fields);
                    if (!validFields.isEmpty()) {
                        filtered.computeIfAbsent(pkg, k -> new ArrayMap<>())
                                .put(shortcutId, validFields);
                    }
                }
            }
        }
        return filtered;
    }

    /**
     * Clears and populates the contact linkage database with the new contact data.
     *
     * @param contacts The new contacts to populate.
     */
    /* package */ void populateContacts(@NonNull LongSparseArray<ArraySet<EntityId>> contacts) {
        LongSparseArray<ArraySet<EntityField>> contactsToInsert = filterValidContacts(contacts);
        mDbHelper.writableTransaction(
                db -> {
                    db.delete(
                            EntityEdgeContract.ContactEdge.TABLE_NAME,
                            /* whereClause= */ null,
                            /* whereArgs= */ null);
                    EntityEdgeDbHelper.insertContacts(db, contactsToInsert);
                    return null;
                });
    }

    /**
     * Clears and populates the shortcut linkage database with the new shortcut data.
     *
     * @param shortcuts The new shortcuts to populate. The outer map is keyed by the app package
     *     name, and the inner map is keyed by the shortcut ID.
     */
    /* package */ void populateShortcuts(
            @NonNull ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts) {
        ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcutsToInsert =
                filterValidShortcuts(shortcuts);

        mDbHelper.writableTransaction(
                db -> {
                    db.delete(
                            EntityEdgeContract.ShortcutEdge.TABLE_NAME,
                            /* whereClause= */ null,
                            /* whereArgs= */ null);
                    db.delete(
                            EntityEdgeContract.AppPackage.TABLE_NAME,
                            /* whereClause= */ null,
                            /* whereArgs= */ null);
                    EntityEdgeDbHelper.insertShortcuts(db, shortcutsToInsert);
                    return null;
                });
    }

    /**
     * Updates the contact linkage database with the provided changes.
     *
     * <p>This is a state-based update. For each contact in the input: - If the value is null or
     * empty, the contact and all its edges are deleted. - Otherwise, all existing edges for the
     * contact are cleared, and the new set of fields is inserted.
     *
     * @param contacts Maps contact ID to its new complete set of fields. A null or empty set
     *     triggers deletion.
     */
    /* package */ void updateContacts(@NonNull LongSparseArray<ArraySet<EntityId>> contacts) {
        ArraySet<Long> contactsToClear = new ArraySet<>();

        for (int i = 0; i < contacts.size(); i++) {
            contactsToClear.add(contacts.keyAt(i));
        }

        if (contactsToClear.isEmpty()) {
            return;
        }
        LongSparseArray<ArraySet<EntityField>> contactsToInsert = filterValidContacts(contacts);

        mDbHelper.writableTransaction(
                db -> {
                    EntityEdgeDbHelper.deleteByContactIds(db, contactsToClear);

                    if (contactsToInsert.size() > 0) {
                        EntityEdgeDbHelper.insertContacts(db, contactsToInsert);
                    }
                    return null;
                });
    }

    /**
     * Updates the shortcut linkage database with the provided changes.
     *
     * <p>This is a package-level snapshot update. For each package in the input map, all existing
     * shortcut edges for that package are cleared, and the new complete set of active shortcuts is
     * inserted.
     *
     * @param shortcuts Maps package name to a map of shortcut ID to its complete set of fields.
     */
    /* package */ void updateShortcuts(
            @NonNull ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts) {
        if (shortcuts.isEmpty()) {
            return;
        }

        ArraySet<String> packagesToClear = new ArraySet<>(shortcuts.size());
        for (int i = 0; i < shortcuts.size(); i++) {
            packagesToClear.append(shortcuts.keyAt(i));
        }

        ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcutsToInsert =
                filterValidShortcuts(shortcuts);

        mDbHelper.writableTransaction(
                db -> {
                    EntityEdgeDbHelper.deleteByAppPackages(db, packagesToClear);

                    if (!shortcutsToInsert.isEmpty()) {
                        EntityEdgeDbHelper.insertShortcuts(db, shortcutsToInsert);
                    }
                    return null;
                });
    }
}
