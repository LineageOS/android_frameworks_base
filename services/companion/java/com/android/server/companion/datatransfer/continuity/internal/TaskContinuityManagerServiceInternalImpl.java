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

package com.android.server.companion.datatransfer.continuity.internal;

import android.annotation.NonNull;

import com.android.server.companion.datatransfer.continuity.MultiUserResourceCache;
import com.android.server.companion.datatransfer.continuity.handoff.HandoffController;

import java.util.Objects;

public class TaskContinuityManagerServiceInternalImpl
        implements TaskContinuityManagerServiceInternal {

    private final MultiUserResourceCache<HandoffController> mHandoffControllerCache;

    public TaskContinuityManagerServiceInternalImpl(
            @NonNull MultiUserResourceCache<HandoffController> handoffControllerCache) {
        mHandoffControllerCache = Objects.requireNonNull(handoffControllerCache);
    }

    @Override
    public void pushTaskToAssociation(int userId, int associationId, int taskId) {
        mHandoffControllerCache
                .getOrCreateResource(userId)
                .pushTaskToAssociation(associationId, taskId);
    }
}
