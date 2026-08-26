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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.SystemApi;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/** Represents the verdict of a Data Leak Prevention (DLP) check. */
@SystemApi
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public interface DataLeakPreventionVerdict {
    /** Returns true if the verdict is {@link DataLeakPreventionVerdictAllow}. */
    default boolean isAllow() {
        return this instanceof DataLeakPreventionVerdictAllow;
    }

    /** Returns true if the verdict is {@link DataLeakPreventionVerdictBlock}. */
    default boolean isBlock() {
        return this instanceof DataLeakPreventionVerdictBlock;
    }

    /** Returns true if the verdict is {@link DataLeakPreventionVerdictRedact}. */
    @Hide
    default boolean isRedact() {
        return this instanceof DataLeakPreventionVerdictRedact;
    }
}
