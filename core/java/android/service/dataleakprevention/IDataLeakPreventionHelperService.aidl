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

import android.net.Uri;
import android.service.dataleakprevention.IFileContextForLoggingCallback;

/**
 * System interface for communicating with the Data Leak Prevention (DLP) Helper Service.
 *
 * @hide
 */
oneway interface IDataLeakPreventionHelperService {
    /**
     * Asynchronously computes file context metadata (such as hash and MIME type) for a given
     * content URI.
     *
     * @param uri content URI to resolve
     * @param callback callback to receive resolution results or errors
     */
    void computeContentUriContextForLogging(in Uri uri, in IFileContextForLoggingCallback callback);
}
