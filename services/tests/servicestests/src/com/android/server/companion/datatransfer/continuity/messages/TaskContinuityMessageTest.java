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

package com.android.server.companion.datatransfer.continuity.messages;

import org.junit.Test;

import java.util.function.Supplier;

public class TaskContinuityMessageTest extends ProtoTest<TaskContinuityMessage> {
    @Override
    protected TaskContinuityMessage.Builder newBuilder() {
        return new TaskContinuityMessage.Builder();
    }

    @Test
    public void testRoundTrip_allDataBuilders_work() throws Exception {
        for (Supplier<? extends Proto.Builder<? extends TaskContinuityMessage.Data>>
                builderSupplier : TaskContinuityMessage.DATA_BUILDERS.values()) {
            verifyRoundTrip(
                    new TaskContinuityMessage.Builder()
                            .setData(builderSupplier.get().build())
                            .build());
        }
    }
}
