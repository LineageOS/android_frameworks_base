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

package com.android.systemui.notifications.stack.emptyshade.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.systemui.notifications.stack.emptyshade.ui.viewmodel.EmptyShadeViewModel

/**
 * Interface for the EmptyShadeContent composer. This UI is shown, when there are no Notifications
 * in the shade.
 */
public interface EmptyShadeContent {
    /** Renders the EmptyShade UI. */
    @Composable
    public fun Content(viewModelFactory: EmptyShadeViewModel.Factory, modifier: Modifier)
}
