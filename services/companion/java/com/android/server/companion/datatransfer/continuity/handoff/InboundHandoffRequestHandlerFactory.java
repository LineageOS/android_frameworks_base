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

package com.android.server.companion.datatransfer.continuity.handoff;

import android.annotation.NonNull;

import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;

import java.util.Objects;
import java.util.function.Consumer;

/** Factory for creating {@link InboundHandoffRequestHandler} instances. */
public class InboundHandoffRequestHandlerFactory {

    private final SystemDataTransportMessenger mSystemDataTransportMessenger;

    InboundHandoffRequestHandlerFactory(
            @NonNull SystemDataTransportMessenger systemDataTransportMessenger) {
        mSystemDataTransportMessenger = Objects.requireNonNull(systemDataTransportMessenger);
    }

    /**
     * Starts a new {@link InboundHandoffRequestHandler}.
     *
     * @param associationId the association ID for the request.
     * @param taskId the task ID for the request.
     * @param onFinished callback to be invoked when the handler is finished.
     * @return a new handler instance.
     */
    @NonNull
    public InboundHandoffRequestHandler startRequest(
            int associationId,
            int taskId,
            @NonNull Consumer<InboundHandoffRequestHandler> onFinished) {
        InboundHandoffRequestHandler handler =
                new InboundHandoffRequestHandler(
                        associationId, taskId, mSystemDataTransportMessenger, onFinished);
        handler.start();
        return handler;
    }
}
