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

package com.android.systemui.notetask

import android.os.Bundle
import androidx.activity.ComponentActivity
import com.android.systemui.dagger.qualifiers.Application
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Trampoline activity that sets the lockscreen notes consent and finishes. */
class NoteTaskSetConsentActivity
@Inject
constructor(
    private val lockscreenNoteTakingAvailability: LockscreenNoteTakingAvailability,
    private val eventLogger: NoteTaskEventLogger,
    @Application private val applicationScope: CoroutineScope,
) : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val consentResultRaw = intent.getStringExtra(EXTRA_CONSENT_RESULT)
        val consentResult = ConsentResult.entries.find { it.name == consentResultRaw }

        if (consentResult != null) {
            applicationScope.launch {
                when (consentResult) {
                    ConsentResult.ACCEPTED -> {
                        lockscreenNoteTakingAvailability.setLockscreenNoteTakingAccepted(true)
                        eventLogger.logConsentAccepted()
                    }

                    ConsentResult.CANCELED -> {
                        eventLogger.logConsentCanceled()
                    }
                }
            }
        }

        finish()
    }

    enum class ConsentResult {
        ACCEPTED,
        CANCELED,
    }

    companion object {
        const val EXTRA_CONSENT_RESULT = "extra_consent_result"
    }
}
