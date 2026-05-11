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

package com.android.systemui.qs.tiles.impl.cell.data.repository

import android.content.Context
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserFileManager
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

class MobileDataTileRepositoryImpl
@Inject
constructor(
    private val userFileManager: UserFileManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : MobileDataTileRepository {

    override suspend fun isDontAskAgainEnabled(userId: Int): Boolean =
        withContext(backgroundDispatcher) {
            getSharedPreferences(userId).getBoolean(DONT_ASK_AGAIN, false)
        }

    override fun setDontAskAgainEnabled(userId: Int, enabled: Boolean) {
        getSharedPreferences(userId).edit().putBoolean(DONT_ASK_AGAIN, enabled).apply()
    }

    private fun getSharedPreferences(userId: Int) =
        userFileManager.getSharedPreferences(PREFS, Context.MODE_PRIVATE, userId)

    companion object {
        private const val PREFS = "mobile_data_tile"
        private const val DONT_ASK_AGAIN = "mobile_data_dont_ask_again"
    }
}
