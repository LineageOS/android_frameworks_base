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
import android.app.personalcontext.insight.AugmentedAutofillInsight;
import android.app.personalcontext.insight.AugmentedAutofillOptionInsight;
import android.app.personalcontext.insight.ContextInsight;

/**
 * Destination spec for augmented autofill insights.
 *
 * <p>This destination expects a single {@link AugmentedAutofillInsight} containing {@link
 * AugmentedAutofillOptionInsight} children. Each option represents a single autofill suggestion
 * chip.
 */
@Hide
public final class AugmentedAutofillDestinationSpec extends DestinationSpec {
    public static final AugmentedAutofillDestinationSpec INSTANCE =
            new AugmentedAutofillDestinationSpec();

    private AugmentedAutofillDestinationSpec() {
        super(DESTINATION_SPEC_TYPE_AUGMENTED_AUTOFILL);
    }

    /**
     * Validates that the given insight is an {@link AugmentedAutofillInsight}.
     *
     * @return {@code true} if the insight complies with the augmented autofill specification
     */
    @Override
    public boolean validate(@NonNull ContextInsight insight) {
        // Top-level insight must be an AugmentedAutofillInsight.
        return insight instanceof AugmentedAutofillInsight;
    }
}
