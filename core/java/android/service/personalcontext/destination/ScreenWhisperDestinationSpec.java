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

package android.service.personalcontext.destination;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.service.personalcontext.insight.ContextInsight;

/**
 * Destination spec for insights that will be rendered in the whisper.
 */
@Hide
public final class ScreenWhisperDestinationSpec extends DestinationSpec {
    public static final ScreenWhisperDestinationSpec INSTANCE = new ScreenWhisperDestinationSpec();

    private ScreenWhisperDestinationSpec() {
        super(DESTINATION_SPEC_TYPE_SCREEN_WHISPER);
    }

    /**
     * Validates a {@link ContextInsight}.
     * @return {@code true} if the insight is valid for this kind of destination.
     */
    @Override
    public boolean validate(@NonNull ContextInsight insight) {
        // TODO(b/510874345): Implement validation for Screen Whisper insights.
        // For now, accept any insight.
        return true;
    }
}
