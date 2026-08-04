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

package com.android.server.personalcontext.embedded;

import android.service.personalcontext.destination.EmbeddedDestinationSpec;
import android.service.personalcontext.hint.ContextHint;

import androidx.annotation.NonNull;

import com.android.server.personalcontext.ContextSurface;

import java.util.Set;
import java.util.UUID;

/**
 * A {@link ContextSurface} for embedded insight visualizer targets that also conveys initial hints
 * to the renderer during session establishment.
 */
public class EmbeddedContextSurface extends ContextSurface {
    private final UUID mClientId;
    private final Set<ContextHint> mHints;

    /**
     * Creates an instance of this surface.
     *
     * @param componentId component ID of the embedded renderer handling this surface
     * @param clientId client ID of the client app
     * @param hints initial hints used to generate a visualization
     */
    public EmbeddedContextSurface(
            @NonNull UUID componentId, @NonNull UUID clientId, @NonNull Set<ContextHint> hints) {
        super(componentId, EmbeddedDestinationSpec.INSTANCE);
        mClientId = clientId;
        mHints = hints;
    }

    /** Returns the ID of the client app. */
    @NonNull
    public UUID getClientId() {
        return mClientId;
    }

    /**
     * Returns the initial hints used to generate a visualization.
     */
    @NonNull
    public Set<ContextHint> getHints() {
        return mHints;
    }
}
