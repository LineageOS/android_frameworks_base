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

import android.service.dataleakprevention.FileContextForLoggingError;
import android.service.dataleakprevention.FileContextForLoggingResult;

/**
 * Callback interface for receiving results of file context resolution for DLP logging.
 *
 * @hide
 */
oneway interface IFileContextForLoggingCallback {
    /** Called when the target file has been opened successfully by the app. */
    void onFileOpened();

    /**
     * Called when file context metadata resolution completes successfully.
     *
     * @param result file context metadata including content hash and MIME type
     */
    void onResult(in FileContextForLoggingResult result);

    /**
     * Called when file context resolution fails.
     *
     * @param error error details describing the failure reason
     */
    void onError(in FileContextForLoggingError error);
}
