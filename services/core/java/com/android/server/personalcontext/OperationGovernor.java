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

package com.android.server.personalcontext;

/**
 * Interface for governing operations within the Personal Context service (e.g. rate limiting).
 */
public interface OperationGovernor {

    /**
     * Starts the governor to set up any necessary listeners or initialize state.
     */
    void start();

    /**
     * Checks if processing the given count of hints is within the configured limit and records
     * them.
     *
     * @param hintCount the number of incoming hints to record
     * @return {@code true} if allowed and recorded, or {@code false} if the limit was exceeded
     */
    boolean checkHintLimitAndRecord(int hintCount);
}
