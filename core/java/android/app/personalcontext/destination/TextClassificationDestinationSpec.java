/*
 * Copyright 2026 The Android Open Source Project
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

package android.app.personalcontext.destination;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.app.personalcontext.insight.ActionableInsight;
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.insight.InsightCollection;
import android.app.personalcontext.insight.TextClassificationInsight;

/**
 * Destination spec for the text classification CUJs.
 *
 * The renderer expects a single {@link TextClassificationInsight}.
 */
@Hide
public final class TextClassificationDestinationSpec extends DestinationSpec {
    public static final TextClassificationDestinationSpec
            INSTANCE = new TextClassificationDestinationSpec();

    private static final InsightRule VALIDATION_RULE = isAnyOf(
            isClass(ActionableInsight.class),
            isClass(InsightCollection.class),
            isClass(TextClassificationInsight.class));

    private TextClassificationDestinationSpec() {
        super(DESTINATION_SPEC_TYPE_UNIVERSAL);
    }

    /**
     * Validates a {@link ContextInsight}.
     * @return {@code true} if the insight is valid for this kind of destination.
     */
    @Override
    public boolean validate(@NonNull ContextInsight insight) {
        return VALIDATION_RULE.validate(insight);
    }
}
