/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.personalcontext.component;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.PublishedContextInsight;

import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Set;

/**
 * Interface to abstract away in-process / service-based refiners.
 */
@Hide
public interface Renderer extends Component {

    @Hide
    @IntDef(flag = true, prefix = { "PROPERTY_" }, value = {
            PROPERTY_CAN_RECEIVE_NOTIFICATION_INSIGHTS,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface RendererProperty {}

    int PROPERTY_CAN_RECEIVE_NOTIFICATION_INSIGHTS = 1;

    /**
     * Returns whether the {@link Renderer} has the given properties.
     */
    default boolean hasProperties(int properties) {
        return (getProperties() & properties) == properties;
    }

    /**
     * Returns the properties for this {@link Renderer}.
     */
    default int getProperties() {
        return 0;
    }

    /** Gets the insights this renderer is interested in. */
    // TODO(b/517960687): Once CatchAllRenderer handles this, remove this method.
    default boolean isInterestedInInsight(ContextInsight insight) {
        return false;
    }

    /** Renders an insight with optional extras in the {@link InsightRenderParams}. */
    void render(@NonNull InsightRenderParams params, @NonNull ContextSurface contextSurface);

    /** Renders an insight. Legacy. */
    default void render(
            @NonNull PublishedContextInsight insight, @NonNull RenderToken renderToken) {
        throw new UnsupportedOperationException("Legacy render is not supported");
    }

    /** Mints a RenderToken for this renderer. */
    default RenderToken mintRenderToken() {
        return new RenderToken(getComponentId(), null);
    }

    /** Mints a RenderToken with given tag for this renderer. */
    default RenderToken mintRenderToken(@Nullable String tag) {
        return new RenderToken(getComponentId(), tag);
    }

    /** Called when hints are processed in a workflow. */
    default void onHints(@NonNull Set<ContextHint> hints) {}
}
