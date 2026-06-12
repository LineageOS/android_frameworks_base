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

package com.android.server.dataleakprevention;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.DataLeakPrevention;

/**
 * Local system service interface for {@link DataLeakPreventionService}.
 *
 */
@Hide
public abstract class DataLeakPreventionManagerInternal {
    /**
     * Called when the Data Leak Prevention policy changes for a user.
     *
     * @param userId the ID of the user whose policy changed
     * @param policy the new Data Leak Prevention policy
     */
    public abstract void onDataLeakPreventionPolicyChanged(
            @UserIdInt int userId, @NonNull DataLeakPrevention policy);
}
