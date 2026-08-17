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

import android.app.AppInteractionManager.ACCESS_FLAG_MASK_ALL
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_OTHER
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_USER
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_PREGRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE
import android.app.AppInteractionManager.ACCESS_FLAG_UPGRADE_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManagerInternal.ACCESS_ALLOWED
import android.app.AppInteractionManagerInternal.ACCESS_DENIED
import android.app.AppInteractionManagerInternal.ACCESS_REQUESTABLE
import android.os.UserHandle
import android.util.Slog
import com.android.modules.utils.BinaryXmlPullParser
import com.android.modules.utils.BinaryXmlSerializer
import com.android.server.permission.access.AccessState
import com.android.server.permission.access.GetStateScope
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutateStateScope
import com.android.server.permission.access.Policy
import com.android.server.permission.access.WriteMode
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.andInv
import com.android.server.permission.access.util.hasAnyBit
import com.android.server.permission.access.util.hasBits
import com.android.server.pm.pkg.PackageState

class AppInteractionAccessPolicy : Policy() {
    private val persistence = AppInteractionAccessPersistence()

    @Volatile var listener: OnAppInteractionAccessFlagsChangedListener? = null

    fun GetStateScope.checkAccess(interactorAppId: Int, targetAppId: Int, userId: Int): Int {
        if (
            !hasInstalledPackage(interactorAppId, userId) ||
                !hasInstalledPackage(targetAppId, userId)
        ) {
            return ACCESS_DENIED
        }

        val flags = getAccessFlags(interactorAppId, userId, targetAppId, userId)
        return if (isAccessGranted(flags)) {
            ACCESS_ALLOWED
        } else if (flags.hasBits(ACCESS_FLAG_UNREQUESTABLE)) {
            ACCESS_DENIED
        } else {
            ACCESS_REQUESTABLE
        }
    }

    fun GetStateScope.getAccessFlags(
        interactorAppId: Int,
        interactorUserId: Int,
        targetAppId: Int,
        targetUserId: Int,
    ): Int {
        val targetUid = UserHandle.getUid(targetUserId, targetAppId)
        return state.appInteractionUserStates[interactorUserId]
            ?.appIdAccessFlags[interactorAppId]
            ?.get(targetUid) ?: 0
    }

    fun MutateStateScope.updateAccessFlags(
        interactorAppId: Int,
        interactorUserId: Int,
        targetAppId: Int,
        targetUserId: Int,
        flagMask: Int,
        flags: Int,
    ): Boolean {
        validateFlags(flags, flagMask)
        val targetUid = UserHandle.getUid(targetUserId, targetAppId)
        if (
            interactorUserId !in newState.appInteractionUserStates ||
                targetUserId !in newState.appInteractionUserStates
        ) {
            // Despite that we check UserManagerInternal.exists() in PermissionService, we may still
            // sometimes get race conditions between that check and the actual mutateState() call.
            // This should rarely happen but at least we should not crash.
            Slog.e(LOG_TAG, "Unable to update permission flags for missing user $interactorUserId")
            return false
        }

        if (
            !hasInstalledPackage(interactorAppId, interactorUserId) ||
                !hasInstalledPackage(targetAppId, targetUserId)
        ) {
            return false
        }

        val existingInteractorState =
            newState.appInteractionUserStates[interactorUserId]?.appIdAccessFlags[interactorAppId]
        val oldFlags = existingInteractorState?.get(targetUid) ?: 0
        val newFlags = (oldFlags andInv flagMask) or (flags and flagMask)
        if (oldFlags == newFlags) {
            return false
        }
        val appIdAccessFlags =
            newState.mutateAppInteractionUserState(interactorUserId)!!.mutateAppIdAccessFlags()
        val flags = appIdAccessFlags.mutateOrPut(interactorAppId) { MutableIntIntMap() }
        flags.putWithDefault(targetUid, newFlags, 0)
        listener?.onAppInteractionAccessFlagsChanged(
            UserHandle.getUid(interactorUserId, interactorAppId)
        )
        return true
    }

    private fun validateFlags(flags: Int, flagMask: Int) {
        require(!flags.hasAnyBit(ACCESS_FLAG_MASK_ALL.inv())) {
            "Invalid flag(s) ${flags andInv ACCESS_FLAG_MASK_ALL} specified in call to " +
                "updateAppInteractionAccessFlags"
        }
        require((flags and flagMask) == flags) {
            "Flags ${flags and flagMask} specified in flags $flags for " +
                "updateAppInteractionAccessFlags, but is not included in the mask $flagMask"
        }
        validateOpposingFlagPair(flags, flagMask, ACCESS_FLAG_MASK_USER, "ACCESS_FLAGS_USER")
        validateOpposingFlagPair(flags, flagMask, ACCESS_FLAG_MASK_OTHER, "ACCESS_FLAGS_OTHER")
    }

    // If setting a granted/denied flag, then the flags must contain only one of the pair, not both,
    // and the mask must contain both
    private fun validateOpposingFlagPair(
        flags: Int,
        flagMask: Int,
        opposingFlagPairMask: Int,
        flagPrefix: String,
    ) {
        require(!flags.hasBits(opposingFlagPairMask)) {
            "Cannot set both ${flagPrefix}_GRANTED and ${flagPrefix}_DENIED together"
        }

        require(flagMask.hasBits(opposingFlagPairMask) || !flags.hasAnyBit(opposingFlagPairMask)) {
            "When setting ${flagPrefix}_GRANTED/DENIED, the opposing flag must also be in the mask"
        }
    }

    private fun GetStateScope.hasInstalledPackage(appId: Int, userId: Int): Boolean {
        val packageNames = state.externalState.appIdPackageNames[appId] ?: return false
        return packageNames.anyIndexed { _, packageName ->
            val packageStates =
                state.externalState.packageStates[packageName] ?: return@anyIndexed false
            return@anyIndexed packageStates.isInstalledForUser(userId)
        }
    }

    private fun PackageState.isInstalledForUser(userId: Int) =
        getUserStateOrDefault(userId).isInstalled

    override fun GetStateScope.onStateMutated() {
        listener?.onStateMutated()
    }

    override fun MutateStateScope.onUserRemoved(userId: Int) {
        newState.appInteractionUserStates.forEachReversedIndexed { userIndex, user, _ ->
            if (user == userId) {
                // This will be removed anyway
                return@forEachReversedIndexed
            }
            val userState = newState.mutateAppInteractionUserStateAt(userIndex, WriteMode.NONE)
            val appIdAccessFlags = userState.mutateAppIdAccessFlags()
            newState.externalState.packageStates.forEach { _, packageState ->
                val appInteractionAccessFlags =
                    appIdAccessFlags.mutate(packageState.appId) ?: return@forEach
                appInteractionAccessFlags.forEachReversedIndexed { targetUidIndex, targetUid, _ ->
                    if (UserHandle.getUserId(targetUid) == userId) {
                        appInteractionAccessFlags.removeAt(targetUidIndex)
                        userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
                    }
                }
            }
        }
    }

    override fun MutateStateScope.onAppIdRemoved(appId: Int) {
        newState.appInteractionUserStates.forEachReversedIndexed { userIndex, user, _ ->
            val appIdAccessFlags =
                newState.mutateAppInteractionUserStateAt(userIndex).mutateAppIdAccessFlags()
            appIdAccessFlags.remove(appId)
            newState.externalState.packageStates.forEach { _, packageState ->
                val appInteractionAccessFlags =
                    appIdAccessFlags.mutate(packageState.appId) ?: return@forEach
                appInteractionAccessFlags.forEachReversedIndexed { targetUidIndex, targetUid, _ ->
                    if (UserHandle.getAppId(targetUid) == appId) {
                        appInteractionAccessFlags.removeAt(targetUidIndex)
                    }
                }
            }
        }
    }

    override fun MutateStateScope.onStorageVolumeMounted(
        volumeUuid: String?,
        packageNames: List<String>,
        isSystemUpdated: Boolean,
    ) {
        packageNames.forEachIndexed { _, packageName ->
            val packageState =
                newState.externalState.packageStates[packageName] ?: return@forEachIndexed
            // The package may still be unavailable if the storage volume is removed before fully
            // scanned, in which case we should skip it and wait for the next time.
            packageState.androidPackage ?: return@forEachIndexed
            trimAccessFlags(packageState.appId)
        }
    }

    override fun MutateStateScope.onPackageAdded(packageState: PackageState) {
        trimAccessFlags(packageState.appId)
    }

    override fun MutateStateScope.onPackageRemoved(packageName: String, appId: Int) {
        if (appId in newState.externalState.appIdPackageNames) {
            trimAccessFlags(appId)
        }
        // Else, we will get an onAppIdRemoved call, which will handle state removal
    }

    override fun MutateStateScope.onPackageUninstalled(
        packageName: String,
        appId: Int,
        userId: Int,
    ) {
        if (userId !in newState.appInteractionUserStates) {
            return
        }
        val packageState = newState.externalState.packageStates[packageName] ?: return
        trimAccessFlags(packageState.appId, userId)
    }

    // Checks if the given app ID is a valid interactor or target, and removes any invalid entries.
    private fun MutateStateScope.trimAccessFlags(
        appId: Int,
        userIdToTrim: Int = UserHandle.USER_ALL,
    ) {
        newState.appInteractionUserStates.forEachIndexed { userIndex, userId, userState ->
            if (userIdToTrim != UserHandle.USER_ALL && userIdToTrim != userId) {
                return@forEachIndexed
            }
            val isPackageInstalled = hasInstalledPackage(appId, userId)

            // Clean up the app as an interactor. Since data is keyed by interactor, we simply
            // drop all of its target associations.
            if (!isPackageInstalled && appId in userState.appIdAccessFlags) {
                newState.mutateAppInteractionUserStateAt(userIndex).mutateAppIdAccessFlags() -=
                    appId
            }

            if (!isPackageInstalled) {
                val uid = UserHandle.getUid(userId, appId)
                // Clean up the app as a target. Requires loop to remove the target from any
                // interactors it might be present in.
                newState.appInteractionUserStates.forEachIndexed {
                    targetUserIndex,
                    _,
                    targetUserState ->
                    targetUserState.appIdAccessFlags.forEachIndexed { appIdIndex, _, accessFlags ->
                        if (uid in accessFlags) {
                            newState
                                .mutateAppInteractionUserStateAt(targetUserIndex)
                                .mutateAppIdAccessFlags()
                                .mutateAt(appIdIndex) -= uid
                        }
                    }
                }
            }
        }
    }

    override fun MutateStateScope.upgradeAppInteractionPackageState(
        packageState: PackageState,
        userId: Int,
        version: Int,
    ) {}

    override fun BinaryXmlPullParser.parseAppInteractionUserState(
        state: MutableAccessState,
        userId: Int,
    ) {
        with(persistence) { this@parseAppInteractionUserState.parseUserState(state, userId) }
    }

    override fun BinaryXmlSerializer.serializeAppInteractionUserState(
        state: AccessState,
        userId: Int,
    ) {
        with(persistence) {
            this@serializeAppInteractionUserState.serializeUserState(state, userId)
        }
    }

    interface OnAppInteractionAccessFlagsChangedListener {
        fun onAppInteractionAccessFlagsChanged(interactorUid: Int)

        fun onStateMutated()
    }

    companion object {
        private val LOG_TAG = AppInteractionAccessPolicy::class.java.simpleName

        // Grant logic ordering goes as follows: OTHER flags override USER flags.
        // If no other DENIED flags are applied, PREGRANTED or UPGRADE flag means granted.
        fun isAccessGranted(flags: Int): Boolean {
            if (flags.hasAnyBit(ACCESS_FLAG_MASK_OTHER)) {
                return flags.hasBits(ACCESS_FLAG_OTHER_GRANTED)
            }
            if (flags.hasAnyBit(ACCESS_FLAG_MASK_USER)) {
                return flags.hasBits(ACCESS_FLAG_USER_GRANTED)
            }
            return flags.hasAnyBit(ACCESS_FLAG_PREGRANTED or ACCESS_FLAG_UPGRADE_GRANTED)
        }
    }
}
