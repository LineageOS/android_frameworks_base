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

package com.android.systemui.accessibility.accessibilitymenu.settings.data

import com.android.settingslib.datastore.HandlerExecutor
import com.android.settingslib.datastore.KeyedObserver
import com.android.settingslib.datastore.SharedPreferencesStorage
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/** Observes a boolean key in [SharedPreferencesStorage] as a Kotlin Flow. */
internal fun SharedPreferencesStorage.observeBooleanKey(
    key: String,
    defaultValue: Boolean = false,
): Flow<Boolean> =
    callbackFlow {
            val observer =
                KeyedObserver<String> { _, _ ->
                    trySend(sharedPreferences.getBoolean(key, defaultValue))
                }

            // Use main thread executor to ensure callbacks run on main thread
            addObserver(key, observer, HandlerExecutor.main)

            // Emit initial value
            trySend(sharedPreferences.getBoolean(key, defaultValue))

            awaitClose { removeObserver(key, observer) }
        }
        .conflate()
        .distinctUntilChanged()
