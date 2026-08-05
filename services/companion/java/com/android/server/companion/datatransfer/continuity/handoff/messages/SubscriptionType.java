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

package com.android.server.companion.datatransfer.continuity.handoff.messages;

/** Type of subscription to associated device tasks. */
// LINT.IfChange(SubscriptionType)
public enum SubscriptionType {
    NONE(0),
    HANDOFF_ELIGIBLE_ONLY(1),
    ALL_TASK_CHANGES(2);

    private final int mValue;

    SubscriptionType(int value) {
        mValue = value;
    }

    public int getValue() {
        return mValue;
    }

    public static SubscriptionType fromValue(int value) {
        return switch (value) {
            case 1 -> HANDOFF_ELIGIBLE_ONLY;
            case 2 -> ALL_TASK_CHANGES;
            default -> NONE;
        };
    }
}
// LINT.ThenChange(/core/proto/android/companion/task_continuity_message.proto:SubscriptionType)
