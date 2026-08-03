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

package com.android.test.powerdrain;

/**
 * String constants used by the WorkloadResponder app and logic that controls it.
 *
 * <p>We split these out to prevent typos with our broadcast protocol.
 *
 * <p>See app and host-side implementations for details.
 */
public final class WorkloadResponderConstants {
    private static final String PKG_NAME = "com.android.test.powerdrain";

    public static final String COMMAND_PING = PKG_NAME + ".PING";
    public static final String COMMAND_INIT_WORKLOAD = PKG_NAME + ".INIT_WORKLOAD";
    public static final String COMMAND_IS_WORKLOAD_READY = PKG_NAME + ".IS_WORKLOAD_READY";
    public static final String COMMAND_START_WORKLOAD = PKG_NAME + ".START_WORKLOAD";
    public static final String COMMAND_STOP_WORKLOAD = PKG_NAME + ".STOP_WORKLOAD";
    public static final String COMMAND_GET_WORKLOAD_METRICS = PKG_NAME + ".GET_WORKLOAD_METRICS";

    public static final String RESULT_TEST_FAILURE_PREFIX = "PDWR_TEST_FAILURE:";
    public static final String RESULT_NOT_READY = "PDWR_NOT_READY";
    public static final String RESULT_ACK = "PDWR_ACK";

    private WorkloadResponderConstants() {}
}
