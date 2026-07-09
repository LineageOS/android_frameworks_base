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

package com.android.systemui.statusbar.quickactions.calendar.ui.viewmodel

import android.content.Context
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.shared.Flags.enableSurfaceShadow
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionPopupViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** A [QuickActionPopupViewModel] for the calendar popup. */
class CalendarPopupViewModel
@AssistedInject
constructor(@Application private val context: Context) : QuickActionPopupViewModel {

    val addShadow: Boolean =
        enableSurfaceShadow() &&
            context.resources.getBoolean(com.android.internal.R.bool.config_enableSurfaceShadow)

    /** A factory for creating a [CalendarPopupViewModel]. */
    @AssistedFactory
    interface Factory : QuickActionPopupViewModel.Factory.Calendar {
        override fun create(): CalendarPopupViewModel
    }
}
