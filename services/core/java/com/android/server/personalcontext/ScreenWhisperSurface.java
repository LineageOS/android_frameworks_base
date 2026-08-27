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

import android.app.ActivityTaskManager;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;

import java.util.UUID;

/**
 * ContextSurface for Screen Whisper.
 */
public class ScreenWhisperSurface extends ContextSurface {
    private final int mTaskId;

    public ScreenWhisperSurface(UUID componentId) {
        this(componentId, ActivityTaskManager.INVALID_TASK_ID);
    }

    public ScreenWhisperSurface(UUID componentId, int taskId) {
        super(componentId, ScreenWhisperDestinationSpec.INSTANCE);
        mTaskId = taskId;
    }

    /** Gets the task ID, or {@link ActivityTaskManager#INVALID_TASK_ID} if not available. */
    public int getTaskId() {
        return mTaskId;
    }
}
