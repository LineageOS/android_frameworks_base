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

import java.util.concurrent.TimeUnit;

/**
 * Feature constants for the Personal Context service.
 */
public final class FeatureConstants {

    /**
     * Prevent instantiation due to being a class of only static methods.
     */
    private FeatureConstants() {
    }

    /**
     * Namespace for the personal context service in {@link android.provider.DeviceConfig}.
     */
    public static final String NAMESPACE_PERSONAL_CONTEXT = "personal_context";

    /**
     * Key for the agent understanders allowlist in {@link android.provider.DeviceConfig}.
     * Value is a comma-separated list of allowed package names.
     */
    public static final String KEY_AGENT_UNDERSTANDER_ALLOWLIST = "agent_understander_allowlist";

    /**
     * The number of inbound device context hints allowed per sliding time window.
     * A negative value indicates no constraint is placed.
     */
    public static final String KEY_MAX_ALLOWED_HINTS_IN_WINDOW = "max_allowed_hints_in_window";

    /**
     * The sliding time window for the rate limit expressed in milliseconds.
     */
    public static final String KEY_RATE_LIMIT_WINDOW_MS = "rate_limit_window_ms";

    /**
     * Default max allowed hints in sliding window
     */
    public static final int DEFAULT_MAX_ALLOWED_HINTS_IN_WINDOW = -1;

    /**
     * The default rate limit time window
     */
    public static final long DEFAULT_RATE_LIMIT_WINDOW_MS = TimeUnit.HOURS.toMillis(1);
}
