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
import com.android.server.permission.access.AppInteractionAppIdAccessFlags
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutableAppInteractionAppIdAccessFlags
import com.android.server.permission.access.WriteMode
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.attributeInt
import com.android.server.permission.access.util.forEachTag
import com.android.server.permission.access.util.getAttributeIntOrThrow
import com.android.server.permission.access.util.tag
import com.android.server.permission.access.util.tagName

class AppInteractionAccessPersistence {
    fun BinaryXmlPullParser.parseUserState(state: MutableAccessState, userId: Int) {
        when (tagName) {
            TAG_APP_ID_ACCESSES -> parseAppIdAccesses(state, userId)
            else -> {}
        }
    }

    private fun BinaryXmlPullParser.parseAppIdAccesses(state: MutableAccessState, userId: Int) {
        val userState = state.mutateAppInteractionUserState(userId, WriteMode.NONE)!!
        val appIdAccessFlags = userState.mutateAppIdAccessFlags()
        forEachTag {
            when (tagName) {
                TAG_APP_ID -> parseAppId(appIdAccessFlags)
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing app interaction accesses",
                    )
            }
        }
        appIdAccessFlags.forEachReversedIndexed { appIdIndex, appId, _ ->
            if (appId !in state.externalState.appIdPackageNames) {
                Slog.w(
                    LOG_TAG,
                    "Dropping unknown app ID $appId when parsing app interaction access state",
                )
                appIdAccessFlags.removeAt(appIdIndex)
                userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
                return@forEachReversedIndexed
            }
            // check for invalid UIDs in the app's flags
            val appInteractionAccessFlags = appIdAccessFlags.mutateAt(appIdIndex)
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
                appIdAccessFlags.removeAt(appIdIndex)
                userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
            }
        }
    }

    private fun BinaryXmlPullParser.parseAppId(
        appIdAccessFlags: MutableAppInteractionAppIdAccessFlags
    ) {
        val appId = getAttributeIntOrThrow(ATTR_ID)
        val appInteractionAccessFlags = MutableIntIntMap()
        appIdAccessFlags.put(appId, appInteractionAccessFlags)
        forEachTag {
            when (tagName) {
                TAG_ACCESS -> parseAccess(appInteractionAccessFlags)
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing app interaction access state",
                    )
            }
        }
    }

    private fun BinaryXmlPullParser.parseAccess(appInteractionAccessFlags: MutableIntIntMap) {
        val targetUid = getAttributeIntOrThrow(ATTR_TARGET_UID)
        val flags = getAttributeIntOrThrow(ATTR_FLAGS)
        appInteractionAccessFlags[targetUid] = flags
    }

    fun BinaryXmlSerializer.serializeUserState(state: AccessState, userId: Int) {
        serializeAppIdAccesses(state.appInteractionUserStates[userId]!!.appIdAccessFlags)
    }

    private fun BinaryXmlSerializer.serializeAppIdAccesses(
        appIdAccessFlags: AppInteractionAppIdAccessFlags
    ) {
        tag(TAG_APP_ID_ACCESSES) {
            appIdAccessFlags.forEachIndexed { _, appId, appInteractionAccessFlags ->
                serializeAppId(appId, appInteractionAccessFlags)
            }
        }
    }

    private fun BinaryXmlSerializer.serializeAppId(appId: Int, accessFlags: IntIntMap) {
        tag(TAG_APP_ID) {
            attributeInt(ATTR_ID, appId)
            accessFlags.forEachIndexed { _, targetUid, flags -> serializeAccess(targetUid, flags) }
        }
    }

    private fun BinaryXmlSerializer.serializeAccess(targetUid: Int, flags: Int) {
        tag(TAG_ACCESS) {
            attributeInt(ATTR_TARGET_UID, targetUid)
            attributeInt(ATTR_FLAGS, flags)
        }
    }

    companion object {
        private val LOG_TAG = AppInteractionAccessPersistence::class.java.simpleName

        private const val TAG_ACCESS = "access"
        private const val TAG_APP_ID_ACCESSES = "app-id-accesses"
        private const val TAG_APP_ID = "app-id"

        private const val ATTR_ID = "id"
        private const val ATTR_FLAGS = "flags"
        private const val ATTR_TARGET_UID = "targetUid"
    }
}
