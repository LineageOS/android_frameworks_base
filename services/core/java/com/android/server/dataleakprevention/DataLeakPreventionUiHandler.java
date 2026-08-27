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
 * See the License for the "LICENSE":
 *
 */

package com.android.server.dataleakprevention;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;

/** Interface for displaying user-facing notifications and dialogs for DLP enforcement. */
interface DataLeakPreventionUiHandler {
    /** Shows a clipboard block dialog to the specified target user. */
    void showClipboardBlockDialog(
            @NonNull String sourcePackage,
            @UserIdInt int sourceUserId,
            @NonNull String targetPackage,
            @UserIdInt int targetUserId,
            @NonNull DataLeakPreventionRule rule);
}
