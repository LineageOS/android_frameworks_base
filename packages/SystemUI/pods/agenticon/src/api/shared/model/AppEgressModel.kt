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

package com.android.systemui.agenticon.shared.model

import android.annotation.UserIdInt

/**
 * Model for showing egress indicator.
 *
 * Egress happens when a process running in PCC (Private Compute Core) needs to send information
 * outside of this sandboxed process. In this case, Egress Manager notifies SystemUI about it.
 */
sealed interface AppEgressModel {

    /** No egress to show */
    data object None : AppEgressModel

    /**
     * Show egress indication for [packageName].
     *
     * If [packageName] is `null`, it should match any package. This should only be used internally,
     * for example for demo commands.
     */
    data class Egress(val packageName: String?, @UserIdInt val userId: Int) : AppEgressModel
}
