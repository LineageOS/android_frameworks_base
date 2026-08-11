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
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.insight.ScreenWhisperAutofillInsight;

/**
 * Destination spec for insights that will be rendered in the remote autofill (floating
 * suggestions).
 *
 * <p>This destination expects a single {@link ScreenWhisperAutofillInsight}.
 */
@Hide
public final class RemoteAutofillDestinationSpec extends DestinationSpec {
    public static final RemoteAutofillDestinationSpec INSTANCE =
            new RemoteAutofillDestinationSpec();

    private RemoteAutofillDestinationSpec() {
        super(DESTINATION_SPEC_TYPE_REMOTE_AUTOFILL);
    }

    /**
     * Validates that the given insight is a {@link ScreenWhisperAutofillInsight}.
     *
     * @return {@code true} if the insight complies with the remote autofill specification
     */
    @Override
    public boolean validate(@NonNull ContextInsight insight) {
        return insight instanceof ScreenWhisperAutofillInsight;
    }
}
