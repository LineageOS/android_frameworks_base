/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.util.settings.repository

import android.content.ContentResolver
import android.database.ContentObserver
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import lineageos.providers.LineageSettings

/** Observes values of [LineageSettings.System] for the currently selected user. */
interface LineageSystemSettingsRepository {
    /** Returns a [Flow] tracking the value of the setting [name] as an [Int]. */
    fun intSetting(name: String, defaultValue: Int): Flow<Int>
}

@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class LineageSystemSettingsRepositoryImpl
@Inject
constructor(
    private val contentResolver: ContentResolver,
    private val userRepository: UserRepository,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : LineageSystemSettingsRepository {

    override fun intSetting(name: String, defaultValue: Int): Flow<Int> =
        userRepository.selectedUserInfo
            .flatMapLatest { userInfo ->
                settingChanges(name, userInfo.id)
                    .onStart { emit(Unit) }
                    .map {
                        LineageSettings.System.getIntForUser(
                            contentResolver,
                            name,
                            defaultValue,
                            userInfo.id,
                        )
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    private fun settingChanges(name: String, userId: Int): Flow<Unit> = conflatedCallbackFlow {
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    trySend(Unit)
                }
            }
        contentResolver.registerContentObserver(
            LineageSettings.System.getUriFor(name),
            /* notifyForDescendants= */ false,
            observer,
            userId,
        )
        awaitClose { contentResolver.unregisterContentObserver(observer) }
    }
}
