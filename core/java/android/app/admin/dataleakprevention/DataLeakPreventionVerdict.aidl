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

import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictBlock;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictRedact;

/**
 * Verdict of the Data Leak Prevention evaluation.
 *
 * @hide
 */
union DataLeakPreventionVerdict {
    /** The action is allowed. */
    DataLeakPreventionVerdictAllow allow;
    /** The action is blocked. */
    DataLeakPreventionVerdictBlock block;
    /**
     * The action is allowed but the content must be redacted.
     *
     * <p>Note: This verdict is only supported for screen leak prevention.
     */
    DataLeakPreventionVerdictRedact redact;
}
