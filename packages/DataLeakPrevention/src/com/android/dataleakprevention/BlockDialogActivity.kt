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

import android.app.Activity
import android.os.Bundle
import android.util.Log

/**
 * An activity that displays a dialog informing the user when an operation or data transfer has been
 * blocked by Data Leak Prevention (DLP) policy.
 */
class BlockDialogActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i(TAG, "BlockDialogActivity started")
        // TODO: UI implementation (floating dialog construction/inflation)
    }

    companion object {
        private const val TAG = "DLP_BlockDialog"
    }
}
