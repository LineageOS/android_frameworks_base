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

package com.android.server.permission.access.appinteraction

import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.companion.virtual.computercontrol.ComputerControlConsentManager
import android.os.UserHandle
import android.util.Slog
import com.android.server.companion.virtual.computercontrol.ComputerControlDataStore
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.collection.forEachIndexed
import com.android.server.permission.access.immutable.MutableIntIntMap
import com.android.server.permission.access.immutable.getWithDefault
import com.android.server.permission.access.immutable.mutateOrPut
import com.android.server.permission.access.immutable.putWithDefault
import com.android.server.permission.access.util.hasBits

class AppInteractionAccessMigration {
    fun migrateUserState(state: MutableAccessState, userId: Int) {
        val userState = state.mutateAppInteractionUserState(userId)
        if (userState == null) {
            return
        }

        val computerControlConsents =
            ComputerControlDataStore.getInstance().readAutomatableAppList()
        val appIdAccessFlags = userState.mutateAppIdAccessFlags()

        computerControlConsents.forEachIndexed { _, interactorUid, interactorTargetConsents ->
            if (UserHandle.getUserId(interactorUid) != userId) {
                return@forEachIndexed
            }

            val interactorAppId = UserHandle.getAppId(interactorUid)
            if (interactorAppId !in state.externalState.appIdPackageNames) {
                Slog.w(LOG_TAG, "Dropping unknown interactor app ID $interactorAppId")
                return@forEachIndexed
            }

            val accessFlags = appIdAccessFlags.mutateOrPut(interactorAppId) { MutableIntIntMap() }

            interactorTargetConsents.forEach { (_, targetConsents) ->
                targetConsents.forEach { (targetPackageName, consent) ->
                    val packageState = state.externalState.packageStates[targetPackageName]
                    if (packageState == null) {
                        Slog.w(LOG_TAG, "Dropping unknown target package $targetPackageName")
                        return@forEach
                    }
                    // We assume legacy target app resides in the same user as interactor
                    val targetUid = UserHandle.getUid(userId, packageState.appId)

                    val oldFlags = accessFlags.getWithDefault(targetUid, 0)
                    val newFlag =
                        when (consent) {
                            ComputerControlConsentManager.NOT_ALLOWED ->
                                ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE
                            ComputerControlConsentManager.DEFAULT -> {
                                if (oldFlags.hasBits(ACCESS_FLAG_USER_REVOKED)) {
                                    return@forEach
                                }
                                ACCESS_FLAG_ONE_TIME
                            }
                            ComputerControlConsentManager.ALLOWED -> {
                                if (
                                    oldFlags.hasBits(ACCESS_FLAG_USER_REVOKED) ||
                                        oldFlags.hasBits(ACCESS_FLAG_ONE_TIME)
                                ) {
                                    return@forEach
                                }
                                ACCESS_FLAG_USER_GRANTED
                            }
                            else -> {
                                Slog.w(
                                    LOG_TAG,
                                    "Unknown legacy consent $consent for target $targetPackageName",
                                )
                                return@forEach
                            }
                        }
                    accessFlags.putWithDefault(targetUid, newFlag, 0)
                }
            }
        }
    }

    companion object {
        private val LOG_TAG = AppInteractionAccessMigration::class.java.simpleName
    }
}
