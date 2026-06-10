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

package android.window;

import android.window.WindowContainerTransaction;

/**
 * Callback interface for receiving the result of a windowing layer change request.
 * @hide
 */
oneway interface IWindowingLayerChangeCallback {
    /**
     * Invoked when the requested windowing layer changes have been calculated.
     *
     * @param wct The calculated WindowContainerTransaction, or null if not handled.
     */
    void onResult(in WindowContainerTransaction wct);
}
