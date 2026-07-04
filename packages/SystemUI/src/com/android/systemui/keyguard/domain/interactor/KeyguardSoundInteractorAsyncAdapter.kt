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

package com.android.systemui.keyguard.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Adapter for Java callers who can't call suspend methods of [KeyguardSoundInteractor]. Kotlin
 * callers should always use [KeyguardSoundInteractor] directly.
 */
@SysUISingleton
class KeyguardSoundInteractorAsyncAdapter
@Inject
constructor(
    private val keyguardSoundInteractor: KeyguardSoundInteractor,
    @Background private val bgScope: CoroutineScope,
) {
    fun playTrustedSound() {
        bgScope.launch { keyguardSoundInteractor.playTrustedSound() }
    }
}
