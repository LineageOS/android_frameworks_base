/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.systemui.statusbar.systemstatusicons.profile.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.profile.domain.interactor.ManagedProfileInteractor
import com.android.systemui.statusbar.policy.profile.shared.model.ProfileInfo
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.IconSpecs
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel
import javax.inject.Inject

/**
 * View model for the managed profile system status icon. Emits a managed profile icon when a
 * managed profile is active, null otherwise.
 */
@SysUISingleton
class ManagedProfileIconViewModel
@Inject
constructor(@Application private val context: Context, interactor: ManagedProfileInteractor) :
    SystemStatusIconViewModel.Default, HydratedActivatable() {

    init {
        SystemStatusIconsInCompose.expectInNewMode()
    }

    override val slotName: String =
        context.getString(com.android.internal.R.string.status_bar_managed_profile)

    override val iconSpecs: IconSpecs =
        IconSpecs(heightRes = R.dimen.status_bar_composable_icon_height_with_embedded_padding)

    private val profileInfo by
        interactor.currentProfileInfo.hydratedStateOf(traceName = null, initialValue = null)

    override val visible: Boolean
        get() = profileInfo != null

    override val icon: Icon?
        get() = profileInfo?.toIcon()

    private fun ProfileInfo.toIcon(): Icon? {
        val rawDrawable = iconDrawable ?: return null
        val contentDescriptionString =
            contentDescription.takeUnless { it.isNullOrBlank() }
                ?: context.resources.getString(R.string.accessibility_managed_profile)

        return Icon.Loaded(
            drawable = rawDrawable,
            contentDescription = ContentDescription.Loaded(contentDescriptionString),
        )
    }
}
