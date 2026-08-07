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

package com.android.dataleakprevention

import android.net.Uri
import android.service.dataleakprevention.DataLeakPreventionHelperService as BaseDataLeakPreventionHelperService
import android.service.dataleakprevention.FileContextForLoggingCallback

/**
 * A service hosting logic for Data Leak Prevention (DLP) helper functionality.
 */
class DataLeakPreventionHelperService : BaseDataLeakPreventionHelperService() {

    override fun onComputeContentUriContextForLogging(
        uri: Uri,
        callback: FileContextForLoggingCallback
    ) {
        // TODO: Implement this method.
    }

    companion object {
        private const val TAG = "DLP_HelperService"
    }
}
