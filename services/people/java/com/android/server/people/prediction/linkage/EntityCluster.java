/**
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
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Internal helper class for grouping together all {@link EntityId}s of the same person. */
/* package */ final class EntityCluster {
    @NonNull /* package */ final EntityId source;

    @NonNull
    /* package */ final SparseArray<List<AnnotatedEntityId>> membersByType = new SparseArray<>();

    /* package */ EntityCluster(@NonNull EntityId source, @NonNull Set<AnnotatedEntityId> members) {
        this.source = source;
        for (AnnotatedEntityId member : members) {
            int type = member.id.getType();
            List<AnnotatedEntityId> membersOfType = membersByType.get(type);
            if (membersOfType == null) {
                membersOfType = new ArrayList<>();
                membersByType.put(type, membersOfType);
            }
            membersOfType.add(member);
        }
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
