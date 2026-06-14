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

/** Internal wrapper of {@link EntityId} with the annotation {@link Provenance}. */
/* package */ record AnnotatedEntityId(@NonNull EntityId id, @NonNull Provenance provenance) {

    /** The provenance of an {@link EntityId}. */
    /* package */ enum Provenance {
        /**
         * This means the ID directly comes from the source of truth, e.g. an email address or a
         * phone number of a contact.
         */
        NATIVE,

        /**
         * This means the ID is inferred from a native field of the source, e.g. email address or
         * phone number extracted from shortcut ID or shortcut label.
         */
        INFERRED,
    }

    /* package */ AnnotatedEntityId merge(@NonNull AnnotatedEntityId other) {
        if (other.provenance == Provenance.NATIVE && this.provenance == Provenance.INFERRED) {
            return other;
        }
        return this;
    }
}
