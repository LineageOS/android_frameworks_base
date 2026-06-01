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

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.android.server.permission.access.appinteraction

import android.os.UserHandle
import android.util.Slog
import com.android.modules.utils.BinaryXmlPullParser
import com.android.modules.utils.BinaryXmlSerializer
import com.android.server.permission.access.AccessState
import com.android.server.permission.access.AppIdAppInteractionAccessFlags
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutableAppIdAppInteractionAccessFlags
import com.android.server.permission.access.WriteMode
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.attributeInt
import com.android.server.permission.access.util.forEachTag
import com.android.server.permission.access.util.getAttributeIntOrThrow
import com.android.server.permission.access.util.tag
import com.android.server.permission.access.util.tagName

class AppIdAppInteractionAccessPersistence {
    fun BinaryXmlPullParser.parseUserState(state: MutableAccessState, userId: Int) {
        when (tagName) {
            TAG_APP_ID_APP_INTERACTION_ACCESSES -> parseAppIdAppInteractionAccesses(state, userId)
            else -> {}
        }
    }

    private fun BinaryXmlPullParser.parseAppIdAppInteractionAccesses(
        state: MutableAccessState,
        userId: Int,
    ) {
        val userState = state.mutateUserState(userId, WriteMode.NONE)!!
        val appIdAppInteractionAccessFlags = userState.mutateAppIdAppInteractionAccessFlags()
        forEachTag {
            when (tagName) {
                TAG_APP_ID -> parseAppId(appIdAppInteractionAccessFlags)
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing app interaction accesses",
                    )
            }
        }
        appIdAppInteractionAccessFlags.forEachReversedIndexed { appIdIndex, appId, _ ->
            if (appId !in state.externalState.appIdPackageNames) {
                Slog.w(
                    LOG_TAG,
                    "Dropping unknown app ID $appId when parsing app interaction access state",
                )
                appIdAppInteractionAccessFlags.removeAt(appIdIndex)
                userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
                return@forEachReversedIndexed
            }
            // check for invalid UIDs in the app's flags
            val appInteractionAccessFlags = appIdAppInteractionAccessFlags.mutateAt(appIdIndex)
            appInteractionAccessFlags.forEachReversedIndexed { targetUidIndex, targetUid, _ ->
                if (
                    UserHandle.getUserId(targetUid) !in state.externalState.userIds ||
                        UserHandle.getAppId(targetUid) !in state.externalState.appIdPackageNames
                ) {
                    Slog.w(
                        LOG_TAG,
                        "Dropping unknown target UID $targetUid with when parsing app interaction" +
                            "access state",
                    )
                    appInteractionAccessFlags.removeAt(targetUidIndex)
                    userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
                }
            }
            if (appInteractionAccessFlags.isEmpty()) {
                appIdAppInteractionAccessFlags.removeAt(appIdIndex)
                userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
            }
        }
    }

    private fun BinaryXmlPullParser.parseAppId(
        appIdAppInteractionAccessFlags: MutableAppIdAppInteractionAccessFlags
    ) {
        val appId = getAttributeIntOrThrow(ATTR_ID)
        val appInteractionAccessFlags = MutableIntIntMap()
        appIdAppInteractionAccessFlags.put(appId, appInteractionAccessFlags)
        forEachTag {
            when (tagName) {
                TAG_APP_INTERACTION_ACCESS -> parseAppInteractionAccess(appInteractionAccessFlags)
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $name when parsing app interaction access state",
                    )
            }
        }
    }

    private fun BinaryXmlPullParser.parseAppInteractionAccess(
        appInteractionAccessFlags: MutableIntIntMap
    ) {
        val targetUid = getAttributeIntOrThrow(ATTR_TARGET_UID)
        val flags = getAttributeIntOrThrow(ATTR_FLAGS)
        appInteractionAccessFlags[targetUid] = flags
    }

    fun BinaryXmlSerializer.serializeUserState(state: AccessState, userId: Int) {
        serializeAppIdAppInteractionAccesses(
            state.userStates[userId]!!.appIdAppInteractionAccessFlags
        )
    }

    private fun BinaryXmlSerializer.serializeAppIdAppInteractionAccesses(
        appIdAppInteractionAccessFlags: AppIdAppInteractionAccessFlags
    ) {
        tag(TAG_APP_ID_APP_INTERACTION_ACCESSES) {
            appIdAppInteractionAccessFlags.forEachIndexed { _, appId, appInteractionAccessFlags ->
                serializeAppId(appId, appInteractionAccessFlags)
            }
        }
    }

    private fun BinaryXmlSerializer.serializeAppId(appId: Int, accessFlags: IntIntMap) {
        tag(TAG_APP_ID) {
            attributeInt(ATTR_ID, appId)
            accessFlags.forEachIndexed { _, targetUid, flags ->
                serializeAppIdAppInteractionAccess(targetUid, flags)
            }
        }
    }

    private fun BinaryXmlSerializer.serializeAppIdAppInteractionAccess(targetUid: Int, flags: Int) {
        tag(TAG_APP_INTERACTION_ACCESS) {
            attributeInt(ATTR_TARGET_UID, targetUid)
            attributeInt(ATTR_FLAGS, flags)
        }
    }

    companion object {
        private val LOG_TAG = AppIdAppInteractionAccessPersistence::class.java.simpleName

        private const val TAG_APP_ID = "app-id"
        private const val TAG_APP_ID_APP_INTERACTION_ACCESSES = "app-id-app-interaction-accesses"
        private const val TAG_APP_INTERACTION_ACCESS = "app-interaction-access"

        private const val ATTR_ID = "id"
        private const val ATTR_FLAGS = "flags"
        private const val ATTR_TARGET_UID = "targetUid"
    }
}
