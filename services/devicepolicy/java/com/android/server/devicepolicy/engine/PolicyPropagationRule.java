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

package com.android.server.devicepolicy.engine;

/**
 * Whether a policy set at some scope affects some resource is determined by propagation rules of
 * that policy. These rules act as labels for edges in the topology graph.
 */
public enum PolicyPropagationRule {
    /** Rule for policies that affect the user which they are set on. */
    SELF,

    /** Rule for policies which affect a device-wide resource when set at device scope. */
    DEVICE_TO_DEVICE,

    /** Rule for policies which affect per-user resources in all users when set at device scope. */
    DEVICE_TO_USER,

    /** Rule for policies which affect "inheritable profiles" when set at parent user's scope. */
    INHERITABLE_PROFILE,

    /**
     * Rule for policies that affect device-wide resources when set at the scope of a user which is
     * currently running.
     */
    SESSION_ACTIVE
}
