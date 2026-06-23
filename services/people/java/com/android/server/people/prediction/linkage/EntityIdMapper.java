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
import android.content.pm.ShortcutId;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.SparseArray;

import com.android.server.people.prediction.linkage.AnnotatedEntityId.Provenance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Holds a mapping of {@link EntityId}s across different ID spaces and exposes methods to look up
 * linked targets by ID type.
 */
public final class EntityIdMapper {
    /* package */ static final EntityIdMapper EMPTY = new EntityIdMapper(Collections.emptyList());

    @NonNull private final Map<EntityId, Set<EntityCluster>> mEntityClusters;

    /* package */ EntityIdMapper(@NonNull Collection<EntityCluster> clusters) {
        Objects.requireNonNull(clusters);
        mEntityClusters = new ArrayMap<>();
        for (EntityCluster cluster : clusters) {
            mEntityClusters.computeIfAbsent(cluster.source, k -> new ArraySet<>()).add(cluster);
            for (int i = 0; i < cluster.membersByType.size(); i++) {
                for (AnnotatedEntityId member : cluster.membersByType.valueAt(i)) {
                    mEntityClusters
                            .computeIfAbsent(member.id(), k -> new ArraySet<>())
                            .add(cluster);
                }
            }
        }
    }

    /* package */ boolean isEmpty() {
        return mEntityClusters.isEmpty();
    }

    /** Returns all IDs of the given {@code targetType} that are linked to {@code key}. */
    @NonNull
    public Set<EntityId> getTargetIds(@NonNull EntityId key, @EntityId.Type int targetType) {
        if (targetType == key.getType()) {
            return Set.of(key);
        }
        // App package translation is derived directly from the shortcut ID's package name.
        if (targetType == EntityId.TYPE_USER_PACKAGE) {
            ShortcutId sId = key.getShortcutId();
            if (sId == null) {
                return Collections.emptySet();
            }
            return Set.of(EntityId.userPackage(sId.getUserPackage()));
        }
        if (!linkable(key.getType(), targetType)) {
            return Collections.emptySet();
        }
        Set<EntityCluster> firstHopClusters = mEntityClusters.get(key);
        if (firstHopClusters == null || firstHopClusters.isEmpty()) {
            return Collections.emptySet();
        }
        return new TargetIdCollector(key, targetType, firstHopClusters).collect();
    }

    /**
     * Prevents invalid cross-type linkability: email addresses and phone numbers cannot directly
     * translate to one another, and user packages can only be translated from/to shortcut IDs.
     */
    private static boolean linkable(@EntityId.Type int type1, @EntityId.Type int type2) {
        if (type1 == type2) {
            return true;
        }
        if (type1 == EntityId.TYPE_USER_PACKAGE) {
            return type2 == EntityId.TYPE_SHORTCUT_ID;
        }
        if (type2 == EntityId.TYPE_USER_PACKAGE) {
            return type1 == EntityId.TYPE_SHORTCUT_ID;
        }
        return !EntityCluster.isContactMethod(type1) || !EntityCluster.isContactMethod(type2);
    }

    /** Helper class that executes a 2-hop breadth-first traversal across linkage clusters. */
    private final class TargetIdCollector {
        private final EntityId mKey;
        private final @EntityId.Type int mTargetType;
        private final Set<EntityCluster> mFirstHopClusters;
        // Tracks 2nd-hop hoppers evaluated per cluster source type to prevent infinite reference
        // loops.
        private final SparseArray<Set<EntityId>> mVisitedHoppers = new SparseArray<>();
        private final Set<EntityCluster> mVisitedSecondHops = new ArraySet<>();

        TargetIdCollector(
                EntityId key, @EntityId.Type int targetType, Set<EntityCluster> firstHopClusters) {
            mKey = key;
            mTargetType = targetType;
            mFirstHopClusters = firstHopClusters;
        }

        Set<EntityId> collect() {
            Map<EntityId, AnnotatedEntityId> resultIdMap = new ArrayMap<>();
            Set<Integer> hitClusterTypes = new ArraySet<>();

            // Step 1: Process 1st-hop clusters.
            // Record source types that yield native results to prune redundant 2nd-hop expansion
            // along those same axes.
            for (EntityCluster cluster : mFirstHopClusters) {
                List<AnnotatedEntityId> firstHopResults = getTargetIdsFromCluster(cluster);
                if (firstHopResults.isEmpty()) {
                    continue;
                }
                boolean hasNativeResult = false;
                for (AnnotatedEntityId res : firstHopResults) {
                    resultIdMap.compute(
                            res.id(),
                            (__, existing) -> existing == null ? res : existing.merge(res));
                    if (res.provenance() == Provenance.NATIVE) {
                        hasNativeResult = true;
                    }
                }
                // Only mark clusters that have produced native results.
                if (hasNativeResult) {
                    hitClusterTypes.add(cluster.source.getType());
                }
            }

            // Step 2: Expand to 2nd-hop clusters along axes that did not produce native hits.
            for (EntityCluster cluster : mFirstHopClusters) {
                // No need to expand from the clusters with the same source id types as the ones
                // that have produced results, because their resulting 2nd-hop clusters would have
                // been included in the first hop if they had any valid results.
                if (hitClusterTypes.contains(cluster.source.getType())) {
                    continue;
                }
                for (AnnotatedEntityId res : collectFromSecondHop(cluster)) {
                    resultIdMap.compute(
                            res.id(),
                            (__, existing) -> existing == null ? res : existing.merge(res));
                }
            }
            return resultIdMap.keySet();
        }

        @NonNull
        private List<AnnotatedEntityId> getTargetIdsFromCluster(@NonNull EntityCluster cluster) {
            if (cluster.source.getType() == mTargetType) {
                return List.of(new AnnotatedEntityId(cluster.source, Provenance.NATIVE));
            }
            List<AnnotatedEntityId> members = cluster.membersByType.get(mTargetType);
            if (members == null || members.isEmpty()) {
                return Collections.emptyList();
            }
            List<AnnotatedEntityId> filtered = new ArrayList<>();
            for (AnnotatedEntityId member : members) {
                // Only native members or names are allowed as results.
                if (member.provenance() == Provenance.NATIVE
                        || member.id().getType() == EntityId.TYPE_NAME) {
                    filtered.add(member);
                }
            }
            return filtered;
        }

        private Set<AnnotatedEntityId> collectFromSecondHop(@NonNull EntityCluster cluster) {
            int clusterType = cluster.source.getType();
            Set<EntityId> primaryHoppers = new ArraySet<>();
            Set<EntityId> secondaryHoppers = new ArraySet<>();
            Set<EntityCluster> clusterBlocklist = new ArraySet<>();
            Set<EntityCluster> secondaryBlocklist = new ArraySet<>();

            for (int i = 0; i < cluster.membersByType.size(); i++) {
                int memberType = cluster.membersByType.keyAt(i);
                for (AnnotatedEntityId member : cluster.membersByType.valueAt(i)) {
                    Set<EntityId> visited = mVisitedHoppers.get(clusterType);
                    if (visited == null) {
                        visited = new ArraySet<>();
                        mVisitedHoppers.put(clusterType, visited);
                    }
                    if (!visited.add(member.id())) {
                        continue;
                    }

                    // If a member has the exact same type as the query key, prevent secondary
                    // hoppers from looping back through its linked clusters.
                    if (memberType == mKey.getType()) {
                        if (!member.id().equals(mKey)) {
                            Set<EntityCluster> linked = mEntityClusters.get(member.id());
                            if (linked != null) {
                                secondaryBlocklist.addAll(linked);
                            }
                            continue;
                        }
                        if (member.provenance() == Provenance.NATIVE) {
                            continue;
                        }
                    }
                    if (!linkable(memberType, mKey.getType())
                            || !linkable(memberType, mTargetType)) {
                        Set<EntityCluster> linked = mEntityClusters.get(member.id());
                        if (linked != null) {
                            clusterBlocklist.addAll(linked);
                        }
                        continue;
                    }
                    if (cluster.isPrimaryMember(member.id())) {
                        primaryHoppers.add(member.id());
                    } else {
                        secondaryHoppers.add(member.id());
                    }
                }
            }

            Set<AnnotatedEntityId> res = new ArraySet<>();
            res.addAll(
                    getSecondHopTargetIds(
                            clusterType,
                            primaryHoppers,
                            clusterBlocklist,
                            /* secondaryBlocklist= */ Collections.emptySet()));
            res.addAll(
                    getSecondHopTargetIds(
                            clusterType, secondaryHoppers, clusterBlocklist, secondaryBlocklist));
            return res;
        }

        private Set<AnnotatedEntityId> getSecondHopTargetIds(
                int firstHopClusterType,
                Set<EntityId> hoppers,
                Set<EntityCluster> clusterBlocklist,
                Set<EntityCluster> secondaryBlocklist) {
            Set<AnnotatedEntityId> result = new ArraySet<>();
            for (EntityId hopper : hoppers) {
                Set<EntityCluster> secondHopClusters = mEntityClusters.get(hopper);
                if (secondHopClusters == null || secondHopClusters.isEmpty()) {
                    continue;
                }

                if (isLinkageAmbiguous(hopper, secondHopClusters)) {
                    continue; // Suppress ambiguous matches between overlapping contacts
                }

                for (EntityCluster secondHopCluster : secondHopClusters) {
                    if (clusterBlocklist.contains(secondHopCluster)) {
                        continue;
                    }
                    if (secondaryBlocklist.contains(secondHopCluster)) {
                        continue;
                    }
                    if (firstHopClusterType == secondHopCluster.source.getType()) {
                        continue;
                    }
                    if (mFirstHopClusters.contains(secondHopCluster)) {
                        continue;
                    }
                    if (!mVisitedSecondHops.add(secondHopCluster)) {
                        continue;
                    }

                    List<AnnotatedEntityId> secondHopResults =
                            getTargetIdsFromCluster(secondHopCluster);
                    if (hopper.getType() == mTargetType) {
                        for (AnnotatedEntityId res : secondHopResults) {
                            if (res.id().equals(hopper)) {
                                result.add(res);
                                break;
                            }
                        }
                    } else {
                        result.addAll(secondHopResults);
                    }
                }
            }
            return result;
        }

        /**
         * Verifies whether contact name matches overlap ambiguously. If an entity and a contact
         * sourced clusters match the same name, they must share at least one common phone number or
         * email address to confirm they represent the exact same person.
         */
        private boolean isLinkageAmbiguous(EntityId member, Set<EntityCluster> clusters) {
            if (member.getType() != EntityId.TYPE_NAME) {
                return false;
            }
            if (mTargetType == EntityId.TYPE_NAME) {
                return false;
            }

            int contactClusterCount = 0;
            Set<EntityId> commonContactMethods = null;

            for (EntityCluster cluster : clusters) {
                if (cluster.source.getType() != EntityId.TYPE_CONTACT_ID) {
                    continue;
                }
                contactClusterCount++;
                if (commonContactMethods != null && commonContactMethods.isEmpty()) {
                    continue;
                }
                Set<EntityId> methods = cluster.contactMethods;
                if (commonContactMethods == null) {
                    commonContactMethods = new ArraySet<>(methods);
                } else {
                    commonContactMethods.retainAll(methods);
                }
            }
            if (contactClusterCount == clusters.size()) {
                return false;
            }
            if (contactClusterCount <= 1) {
                return false;
            }

            // If overlapping contacts share no contact methods, consider the match ambiguous.
            return commonContactMethods == null || commonContactMethods.isEmpty();
        }
    }
}
