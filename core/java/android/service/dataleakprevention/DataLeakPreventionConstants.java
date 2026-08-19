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

package android.service.dataleakprevention;

import android.annotation.Hide;

/**
 * Constants and contracts used for communicating between Data Leak Prevention Service and data
 * leak prevention system app.
 * @hide
 */
@Hide
public final class DataLeakPreventionConstants {
    /**
     * Bundle key for intent extra: The title to display in the Data Leak Prevention Block dialog.
     * <p>Type: {@code String}
     */
    public static final String EXTRA_BLOCK_DIALOG_TITLE =
            "android.service.dataleakprevention.extra.BLOCK_DIALOG_TITLE";

    /**
     * Bundle key for intent extra: The main content explanation to display in the Data Leak
     * Prevention Block dialog.
     * <p>Type: {@code String}
     */
    public static final String EXTRA_BLOCK_DIALOG_MAIN_CONTENT =
            "android.service.dataleakprevention.extra.BLOCK_DIALOG_MAIN_CONTENT";

    /**
     * Bundle key for intent extra: The optional administrator's custom message to display in the
     * Data Leak Prevention Block dialog.
     * <p>Type: {@code String}
     */
    public static final String EXTRA_BLOCK_DIALOG_ADMIN_MESSAGE =
            "android.service.dataleakprevention.extra.BLOCK_DIALOG_ADMIN_MESSAGE";

    private DataLeakPreventionConstants() {}
}
