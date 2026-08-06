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
 * Request containing input hints for refinement.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class RefineRequest {
    private final List<ContextHint> mInputHints;

    @Hide
    public RefineRequest(@NonNull List<ContextHint> inputHints) {
        Objects.requireNonNull(inputHints, "inputHints cannot be null");
        mInputHints = Collections.unmodifiableList(new ArrayList<>(inputHints));
    }

    /**
     * Returns the input hints for refinement.
     */
    @NonNull
    public List<ContextHint> getInputHints() {
        return mInputHints;
    }
}
