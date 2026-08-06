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

package android.service.personalcontext.refiner;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.personalcontext.hint.ContextHint;
import android.service.personalcontext.Flags;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Result containing hints produced by refinement.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class RefineResult {
    private final List<ContextHint> mOutputHints;

    @Hide
    public RefineResult(@NonNull List<ContextHint> outputHints) {
        Objects.requireNonNull(outputHints, "outputHints cannot be null");
        mOutputHints = Collections.unmodifiableList(new ArrayList<>(outputHints));
    }

    /**
     * Returns the output hints produced by refinement.
     */
    @NonNull
    public List<ContextHint> getOutputHints() {
        return mOutputHints;
    }

    /**
     * Builder for {@link RefineResult}.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final class Builder {
        private final List<ContextHint> mOutputHints = new ArrayList<>();

        /**
         * Adds a hint to the output.
         */
        @NonNull
        public Builder addOutputHint(@NonNull ContextHint hint) {
            mOutputHints.add(Objects.requireNonNull(hint, "hint cannot be null"));
            return this;
        }

        /**
         * Builds the response.
         */
        @NonNull
        public RefineResult build() {
            return new RefineResult(mOutputHints);
        }
    }
}
