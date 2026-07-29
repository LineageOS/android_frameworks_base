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

package com.android.server.personalcontext.component.builtin;
import android.annotation.Hide;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.destination.CatchAllDestinationSpec;
import android.service.personalcontext.destination.LegacyCatchAllDestinationSpec;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.util.Log;

import androidx.annotation.NonNull;

import com.android.server.personalcontext.ContextComponentManager;
import com.android.server.personalcontext.ContextLogger;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.RendererWorkflow;
import com.android.server.personalcontext.component.Renderer;

import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

/** Catch-all renderer, for when you don't have a better renderer. */
@Hide
public class CatchAllRenderer implements Renderer {
    private static final String TAG = "CatchAllRenderer";

    private final ContextComponentManager mComponentManager;
    private final ContextLogger mLogger;
    private final ScheduledExecutorService mExecutor;
    private final UUID mComponentId = UUID.randomUUID();

    public CatchAllRenderer(
            ContextComponentManager componentManager,
            ContextLogger logger,
            ScheduledExecutorService executor) {
        super();
        mComponentManager = componentManager;
        mLogger = logger;
        mExecutor = executor;
    }

    /** Use this when old and new understanders should treat this as a catch-all case. */
    public ContextSurface getSurface() {
        return new ContextSurface(mComponentId, CatchAllDestinationSpec.INSTANCE);
    }

    /**
     * Use this when *only* old understanders should treat this as a catch-all case. You probably
     * want to use this alongside some other surfaces for the new style understanders.
     */
    public ContextSurface getLegacySurface() {
        return new ContextSurface(mComponentId, LegacyCatchAllDestinationSpec.INSTANCE);
    }

    @Override
    public UUID getComponentId() {
        return mComponentId;
    }

    @Override
    public void render(@NonNull ContextInsight insight, @NonNull ContextSurface contextSurface) {
        if (!CatchAllDestinationSpec.INSTANCE.validate(insight)) {
            Log.w(TAG, "Insight does not match expected structure: " + insight);
        }

        // TODO(b/517960687): Move handling from RendererWorkflow to here.
        RendererWorkflow.start(
                mComponentManager,
                new InsightRenderParams(insight, null),
                null,
                mLogger,
                mExecutor);
    }

    @Override
    public void render(
            @NonNull PublishedContextInsight insight,
            @NonNull RenderToken renderToken) {
        throw new UnsupportedOperationException(
                "Legacy render is not supported by CatchAllRenderer");
    }
}
