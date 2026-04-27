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

package com.android.systemui.statusbar.notification.data.model

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.statusbar.notification.data.repository.AnimationState
import com.android.systemui.statusbar.notification.data.repository.SummarizationAnimationRepository
import com.android.systemui.statusbar.notification.domain.interactor.SummarizationInteractor
import com.android.systemui.util.concurrency.DelayableExecutor
import javax.inject.Inject

/** View model for notification summarization features. */
@SysUISingleton
class SummarizationIconViewModel
@Inject
constructor(
    val repository: SummarizationAnimationRepository,
    val interactor: SummarizationInteractor,
    @param:Main private val mainExecutor: DelayableExecutor,
) {
    val TAG = "SummIconViewModel"
    val DEBUG: Boolean = Log.isLoggable(TAG, Log.DEBUG)
    private val ICON_ANIMATION_DELAY = 1000L

    fun onTriggered(entryKeys: List<String>) {
        entryKeys.forEach { entryKey ->
            val drawable: Drawable? = getDrawableForEntry(entryKey)

            if (drawable is Animatable) {
                when (repository.animationHistory.get(entryKey)) {
                    AnimationState.HAS_ANIMATED -> {
                        if (DEBUG) Log.d(TAG, "Animation unexpectedly already done for $entryKey")
                    }
                    AnimationState.NEEDS_ANIMATION -> {
                        if (!drawable.isRunning) {
                            mainExecutor.executeDelayed(
                                { drawable.start() },
                                ICON_ANIMATION_DELAY,
                            )
                            interactor.onTriggered(entryKey)
                        } else {
                            if (DEBUG) Log.d(TAG, "Skip $entryKey: Animation already running")
                        }
                    }
                    null -> {
                        if (DEBUG) Log.d(TAG, "Missing animation state for $entryKey")
                    }
                }
            } else {
                interactor.onSkipped(entryKey)
                if (DEBUG) {Log.d(TAG, "Drawable missing or not Animatable for $entryKey")}
                interactor.onSkipped(entryKey)
                if (DEBUG) {
                    Log.d(TAG, "Drawable missing or not Animatable for $entryKey")
                }
            }

        }
    }

    private fun getDrawableForEntry(entryKey: String): Drawable? {
        return repository.drawables[entryKey]
    }

    val animationReadyEntryKeys = interactor.animationReadyEntryKeys
}
