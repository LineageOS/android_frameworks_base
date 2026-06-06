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

package com.android.server.personalcontext;

import android.annotation.Hide;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.insight.destination.ContextDestination;
import android.service.personalcontext.insight.destination.DestinationSpec;
import android.service.personalcontext.insight.destination.LegacyRenderTokenDestinationSpec;

import java.util.UUID;

/**
 * Provides information necessary for a renderer to render insights.
 *
 * This can be subclassed to provide additional information, or used directly if no additional
 * information is needed. A {@link RenderToken} can be wrapped into a {@link ContextSurface} using
 * {@link RenderTokenContextSurface}.
 */
@Hide
public class ContextSurface  {
    private final UUID mComponentId;
    private final ContextDestination mDestination;

    public ContextSurface(
            UUID componentId,
            Class<? extends DestinationSpec> destinationSpecClass) {
        mComponentId = componentId;
        mDestination = new ContextDestination(destinationSpecClass);
    }

    /** Gets the ID of the component that handles this {@link ContextSurface}. */
    public UUID getComponentId() {
        return mComponentId;
    }

    /**
     * Gets a {@link ContextDestination} that can be used to refer to this {@link ContextSurface}.
     S*/
    public ContextDestination getDestination() {
        return mDestination;
    }

    public static final class RenderTokenContextSurface extends ContextSurface {
        private final RenderToken mRenderToken;

        public RenderTokenContextSurface(RenderToken renderToken) {
            // TODO(b/519711854): Make sure this is checked in CTS tests.
            super(renderToken.getRendererComponentId(), LegacyRenderTokenDestinationSpec.class);
            mRenderToken = renderToken;
        }

        public RenderToken getRenderToken() {
            return mRenderToken;
        }
    }
}
