/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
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
import android.util.ArraySet;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Helper class for grouping together all {@link EntityId}s of the same person. */
/* package */ final class EntityCluster {
    @NonNull /* package */ final EntityId source;

    @NonNull
    /* package */ final SparseArray<List<AnnotatedEntityId>> membersByType = new SparseArray<>();

    @NonNull /* package */ final Set<EntityId> contactMethods = new ArraySet<>();

    /* package */ EntityCluster(@NonNull EntityId source, @NonNull Set<AnnotatedEntityId> members) {
        this.source = source;
        for (AnnotatedEntityId member : members) {
            int type = member.id().getType();
            if (isContactMethod(type)) {
                contactMethods.add(member.id());
            }
            List<AnnotatedEntityId> membersOfType = membersByType.get(type);
            if (membersOfType == null) {
                membersOfType = new ArrayList<>();
                membersByType.put(type, membersOfType);
            }
            membersOfType.add(member);
        }
    }

    /* package */ boolean isPrimaryMember(@NonNull EntityId member) {
        int type = member.getType();
        // If the cluster doesn't have any members of the given type, it can't be primary.
        if (!membersByType.contains(type)) {
            return false;
        }
        // If the cluster only has a NAME member (no phone/email), it is considered primary.
        if (contactMethods.isEmpty()) {
            return true;
        }
        // Otherwise, the cluster is primary if the member is a contact method.
        return isContactMethod(type);
    }

    /* package */ static boolean isContactMethod(int type) {
        return type == EntityId.TYPE_EMAIL_ADDRESS || type == EntityId.TYPE_PHONE_NUMBER;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof EntityCluster other) {
            return source.equals(other.source);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return source.hashCode();
    }
}
