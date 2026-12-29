/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.domain.interactor

import android.content.res.mainResources
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.util.settings.data.repository.userAwareSystemSettingsRepository

val Kosmos.amberBacklightInteractor by
    Kosmos.Fixture {
        AmberBacklightInteractor(mainResources, userAwareSystemSettingsRepository)
    }
