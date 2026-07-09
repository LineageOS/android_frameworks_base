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

package com.android.server.privatecompute;

/**
 * Shared bundle keys for Private Compute audit logging.
 */
final class AuditLogBundleKeys {
    private AuditLogBundleKeys() {}

    // Agent Understander
    static final String CALLING_UID = "callingUid";
    static final String EGRESS_REQUEST = "egressRequest";
    static final String EGRESS_RESPONSE = "egressResponse";
    static final String FEATURE_NAME = "featureName";
    static final String HINTS = "hints";
    static final String PACKAGE_NAME = "packageName";
    static final String SESSION_ID = "sessionId";
    static final String TARGET_UID = "targetUid";
    static final String USER_ID = "userId";
}
