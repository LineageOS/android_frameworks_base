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

package com.android.systemui.statusbar.notification.stack.domain.interactor

import android.util.Log
import androidx.core.content.edit
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.notifications.stack.shared.BUCKET_HIGHLIGHTS
import com.android.systemui.statusbar.notification.stack.shared.HighlightsSectionUi
import com.android.systemui.util.kotlin.BooleanFlowOperators.allOf
import com.android.systemui.util.kotlin.SharedPreferencesExt.observeBoolean
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class HighlightOnboardingInteractor
@Inject
constructor(
    notifListRepo: ActiveNotificationListRepository,
    private val sharedPreferencesInteractor: NotificationsSharedPreferencesInteractor,
    @Background bgDispatcher: CoroutineDispatcher,
) {
    private val highlightsPresent: Flow<Boolean> =
        notifListRepo.activeNotifications
            .map { store -> store.individuals.values.any { it.bucket == BUCKET_HIGHLIGHTS } }
            .distinctUntilChanged()

    private val onboardingUnseen: Flow<Boolean> =
        sharedPreferencesInteractor.sharedPreferences
            .flatMapLatestConflated { prefs ->
                prefs?.observeBoolean(KEY_SHOW_HIGHLIGHT_ONBOARDING, true) ?: flowOf(false)
            }
            .distinctUntilChanged()

    val onboardingNeeded: Flow<Boolean> =
        if (HighlightsSectionUi.isEnabled) {
            allOf(onboardingUnseen, highlightsPresent).distinctUntilChanged().flowOn(bgDispatcher)
        } else {
            flowOf(false)
        }

    fun markOnboardingDismissed() {
        Log.i(TAG, "dismissing onboarding")
        sharedPreferencesInteractor.sharedPreferences.value?.edit {
            putBoolean(KEY_SHOW_HIGHLIGHT_ONBOARDING, false)
        } ?: Log.e(TAG, "Could not write to shared preferences")
    }

    fun resurrectOnboarding() {
        Log.i(TAG, "reviving onboarding")
        sharedPreferencesInteractor.sharedPreferences.value?.edit {
            putBoolean(KEY_SHOW_HIGHLIGHT_ONBOARDING, true)
        } ?: Log.e(TAG, "Could not write to shared preferences")
    }
}

private const val TAG = "NotifHighlights"
const val KEY_SHOW_HIGHLIGHT_ONBOARDING = "show_highlight_onboarding"
