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

package com.android.server.personalcontext;

import android.annotation.NonNull;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;

import java.util.Objects;
import java.util.UUID;

/**
 * ContextSurface for Screen Whisper.
 */
public class ScreenWhisperSurface extends ContextSurface {
    private final @NonNull ActivityTaskInfo mActivityTaskInfo;

    public ScreenWhisperSurface(UUID componentId, @NonNull ActivityTaskInfo activityTaskInfo) {
        super(componentId, ScreenWhisperDestinationSpec.INSTANCE);
        mActivityTaskInfo = Objects.requireNonNull(activityTaskInfo);
    }

    /** Gets the {@link ActivityTaskInfo} associated with this surface. */
    @NonNull
    public ActivityTaskInfo getActivityTaskInfo() {
        return mActivityTaskInfo;
    }
}
