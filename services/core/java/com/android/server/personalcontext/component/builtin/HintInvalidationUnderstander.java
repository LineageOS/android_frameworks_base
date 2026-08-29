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
import android.app.personalcontext.destination.ContextDestination;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.HintInvalidationHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.HintInvalidationInsight;
import android.service.personalcontext.insight.ListInsight;
import android.service.personalcontext.insight.NoResultInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.UnderstanderOutputParams;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Built in understander for {@link HintInvalidationHint} -> {@link HintInvalidationInsight}.
 *
 * <p>This component is responsible for taking a {@link HintInvalidationHint} and turning it into a
 * corresponding {@link HintInvalidationInsight}. It does not confirm whether the invalidation hint
 * is valid (e.g. came from the correct package). It just handles the transformation and
 * re-transmittal.
 */
public class HintInvalidationUnderstander implements Understander {
    private static final HintFilter HINT_FILTER = new HintFilter.Builder()
            .addHintType(HintInvalidationHint.class, HintFilter.FILTER_TYPE_REQUIRED)
            .build();

    private final UUID mComponentId = UUID.randomUUID();

    public interface HintInvalidateInsightConsumer {
        /**
         * Invoked to publish a {@link HintInvalidationInsight}
         * @param insight the insight to publish
         * @param componentId the publisher's component id.
         */
        void consume(HintInvalidationInsight insight, UUID componentId);
    }
    private final HintInvalidateInsightConsumer mPublishInsightCallback;

    public HintInvalidationUnderstander(HintInvalidateInsightConsumer publishInsightCallback) {
        mPublishInsightCallback = publishInsightCallback;
    }

    @Nullable
    @Override
    public Set<ContextHint> getInterestedHintClusters(
            @NonNull Set<ContextHint> allContextHints) {
        return HINT_FILTER.getInterestedHintClusters(allContextHints);
    }

    @Override
    public void understand(
            @NonNull Set<ContextHint> hints,
            @NonNull Set<ContextDestination> destinations,
            @NonNull UnderstandCallback callback) {
        final List<HintInvalidationInsight> invalidationInsights = new ArrayList<>();
        for (ContextHint hint : hints) {
            if (hint instanceof HintInvalidationHint invalidationHint) {
                invalidationInsights.add(
                        new HintInvalidationInsight.Builder(invalidationHint).build());
            }
        }

        final ContextInsight resultInsight;
        if (invalidationInsights.isEmpty()) {
            // No insights? NoResultInsight.
            resultInsight = new NoResultInsight.Builder().build();

        } else if (invalidationInsights.size() == 1) {
            // One insight? Return it directly.
            resultInsight = invalidationInsights.get(0);

        } else {
            // Many insights? Wrap it in a ListInsight
            final ListInsight.Builder insightBuilder = new ListInsight.Builder();
            for (ContextInsight insight : invalidationInsights) {
                insightBuilder.addInsight(insight);
            }
            resultInsight = insightBuilder.build();
        }

        final Map<ContextDestination, ContextInsight> result = new HashMap<>();
        for (ContextDestination destination : destinations) {
            result.put(destination, resultInsight);
        }
        callback.accept(new UnderstanderOutputParams(mComponentId, result, null, null, null));
    }

    @Override
    public void handleEvent(@NonNull String packageName, @NonNull InsightEvent event) {
        // Do nothing.
    }

    @Override
    public UUID getComponentId() {
        return mComponentId;
    }

    @Override
    public String toString() {
        return "HintInvalidationUnderstander{" + mComponentId + '}';
    }
}
