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

package com.android.systemui.biometrics.ui.viewmodel

import android.content.applicationContext
import com.android.keyguard.domain.interactor.keyguardKeyboardInteractor
import com.android.systemui.biometrics.domain.interactor.promptCredentialInteractor
import com.android.systemui.biometrics.domain.interactor.promptSelectorInteractor
import com.android.systemui.biometrics.ui.biometricPromptLogoProvider
import com.android.systemui.common.ui.data.repository.configurationRepository
import com.android.systemui.display.domain.interactor.displayStateInteractor
import com.android.systemui.haptics.msdl.msdlPlayer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.shade.domain.interactor.shadeInteractor

val Kosmos.credentialViewModelFactory by Fixture {
    object : CredentialViewModel.Factory {
        override fun create(): CredentialViewModel =
            CredentialViewModel(
                applicationContext,
                promptCredentialInteractor,
                shadeInteractor,
                promptSelectorInteractor,
                msdlPlayer,
                displayStateInteractor,
                biometricPromptLogoProvider,
                configurationRepository,
                keyguardKeyboardInteractor,
            )
    }
}
