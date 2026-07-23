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

import android.Manifest.permission.EXECUTE_APP_FUNCTIONS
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
import android.app.appfunctions.AppFunctionService
import android.content.pm.SignedPackage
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

class AppIdAppInteractionAccessPolicy : Policy() {
    private val persistence = AppIdAppInteractionAccessPersistence()

    private val upgrade = AppIdAppInteractionAccessUpgrade(this)

    @Volatile var listener: OnAppInteractionAccessFlagsChangedListener? = null

    fun GetStateScope.checkAccess(interactorAppId: Int, targetAppId: Int, userId: Int): Int {
        if (
            !anyInstalledPackageInUid(interactorAppId, userId) { it.isInstalledForUser(userId) } ||
                !anyInstalledPackageInUid(targetAppId, userId) { it.isInstalledForUser(userId) }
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
        return state.userStates[interactorUserId]
            ?.appIdAppInteractionAccessFlags[interactorAppId]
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
        if (interactorUserId !in newState.userStates || targetUserId !in newState.userStates) {
            // Despite that we check UserManagerInternal.exists() in PermissionService, we may still
            // sometimes get race conditions between that check and the actual mutateState() call.
            // This should rarely happen but at least we should not crash.
            Slog.e(LOG_TAG, "Unable to update permission flags for missing user $interactorUserId")
            return false
        }

        if (
            !anyInstalledPackageInUid(interactorAppId, interactorUserId) {
                isValidInteractor(it, interactorUserId)
            } ||
                !anyInstalledPackageInUid(targetAppId, targetUserId) {
                    isValidTarget(it, targetUserId)
                }
        ) {
            return false
        }

        val existingInteractorState =
            newState.userStates[interactorUserId]?.appIdAppInteractionAccessFlags[interactorAppId]
        val oldFlags = existingInteractorState?.get(targetUid) ?: 0
        val newFlags = (oldFlags andInv flagMask) or (flags and flagMask)
        if (oldFlags == newFlags) {
            return false
        }
        val appIdAppInteractionAccessFlags =
            newState.mutateUserState(interactorUserId)!!.mutateAppIdAppInteractionAccessFlags()
        val flags =
            appIdAppInteractionAccessFlags.mutateOrPut(interactorAppId) { MutableIntIntMap() }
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

    fun GetStateScope.getInteractorPackageNames(userId: Int): List<String> = buildList {
        state.externalState.packageStates.forEach { packageName, packageState ->
            if (isValidInteractor(packageState, userId)) {
                this += packageName
            }
        }
    }

    fun GetStateScope.getTargetPackageNames(userId: Int): List<String> = buildList {
        state.externalState.packageStates.forEach { packageName, packageState ->
            if (isValidTarget(packageState, userId)) {
                this += packageName
            }
        }
    }

    private fun GetStateScope.anyInstalledPackageInUid(
        appId: Int,
        userId: Int,
        predicate: (PackageState) -> Boolean,
    ): Boolean {
        val packageNames = state.externalState.appIdPackageNames[appId] ?: return false
        return packageNames.anyIndexed { _, packageName ->
            val packageStates =
                state.externalState.packageStates[packageName] ?: return@anyIndexed false
            if (!packageStates.isInstalledForUser(userId)) {
                return@anyIndexed false
            }
            return@anyIndexed predicate(packageStates)
        }
    }

    // TODO(b/527071556): check the AF and CC allowlists
    fun GetStateScope.isValidInteractor(packageState: PackageState, userId: Int): Boolean {
        if (!packageState.isInstalledForUser(userId)) {
            return false
        }
        if (
            packageState.androidPackage?.requestedPermissions?.contains(EXECUTE_APP_FUNCTIONS) !=
                true
        ) {
            return false
        }

        if (state.externalState.interactorAllowlist == null) {
            return true
        }

        return state.externalState.interactorAllowlist?.any {
            isAllowlistedInteractor(it, packageState)
        } == true
    }

    fun isAllowlistedInteractor(
        allowedInteractor: SignedPackage,
        possibleInteractor: PackageState,
    ): Boolean {
        if (
            !(allowedInteractor.isWildcardPackageName ||
                allowedInteractor.packageName == possibleInteractor.packageName)
        ) {
            return false
        }

        return !allowedInteractor.hasCertificateDigest() ||
            possibleInteractor.androidPackage
                ?.signingDetails
                ?.hasSha256Certificate(allowedInteractor.certificateDigest) == true
    }

    private fun isValidTarget(packageState: PackageState, userId: Int): Boolean {
        if (!packageState.isInstalledForUser(userId)) {
            return false
        }

        return packageState.androidPackage?.services?.anyIndexed { _, service ->
            service.intents.anyIndexed { _, intent ->
                intent.intentFilter.hasAction(AppFunctionService.SERVICE_INTERFACE) &&
                    intent.intentFilter.countDataSchemes() == 0 &&
                    intent.intentFilter.countDataTypes() == 0
            }
        } == true
    }

    private fun PackageState.isInstalledForUser(userId: Int) =
        getUserStateOrDefault(userId).isInstalled

    override fun GetStateScope.onStateMutated() {
        listener?.onStateMutated()
    }

    override fun MutateStateScope.onInteractorAllowlistChanged(
        interactorAllowlist: Set<SignedPackage>?
    ) {
        if (interactorAllowlist == null) {
            // if the allowlist is null, then it isn't enforced, don't clean up state
            return
        }

        if (interactorAllowlist.any { it.isWildcardPackageName }) {
            return
        }

        val allowlistedAppIds = MutableIntSet()
        interactorAllowlist.forEachIndexed { _, signedPackage ->
            allowlistedAppIds.add(
                newState.externalState.packageStates[signedPackage.packageName]?.appId
                    ?: return@forEachIndexed
            )
        }
        newState.userStates.forEachIndexed { userIndex, userId, _ ->
            val appIdAppInteractionAccessFlags =
                newState.mutateUserStateAt(userIndex).mutateAppIdAppInteractionAccessFlags()
            appIdAppInteractionAccessFlags.forEachReversedIndexed { appIdIndex, appId, _ ->
                if (appId !in allowlistedAppIds) {
                    appIdAppInteractionAccessFlags.removeAt(appIdIndex)
                }
            }
        }
    }

    override fun MutateStateScope.onUserRemoved(userId: Int) {
        newState.userStates.forEachReversedIndexed { userIndex, user, _ ->
            if (user == userId) {
                // This will be removed anyway
                return@forEachReversedIndexed
            }
            val userState = newState.mutateUserStateAt(userIndex, WriteMode.NONE)
            val appIdAppInteractionAccessFlags = userState.mutateAppIdAppInteractionAccessFlags()
            newState.externalState.packageStates.forEach { _, packageState ->
                val appInteractionAccessFlags =
                    appIdAppInteractionAccessFlags.mutate(packageState.appId) ?: return@forEach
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
        newState.userStates.forEachReversedIndexed { userIndex, user, _ ->
            val appIdAppInteractionAccessFlags =
                newState.mutateUserStateAt(userIndex).mutateAppIdAppInteractionAccessFlags()
            appIdAppInteractionAccessFlags.remove(appId)
            newState.externalState.packageStates.forEach { _, packageState ->
                val appInteractionAccessFlags =
                    appIdAppInteractionAccessFlags.mutate(packageState.appId) ?: return@forEach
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
        if (userId !in newState.userStates) {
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
        newState.userStates.forEachIndexed { userIndex, userId, userState ->
            if (userIdToTrim != UserHandle.USER_ALL && userIdToTrim != userId) {
                return@forEachIndexed
            }
            val isValidInteractor =
                anyInstalledPackageInUid(appId, userId) { isValidInteractor(it, userId) }
            if (!isValidInteractor && appId in userState.appIdAppInteractionAccessFlags) {
                newState.mutateUserStateAt(userIndex).mutateAppIdAppInteractionAccessFlags() -=
                    appId
            }

            val isValidTarget =
                anyInstalledPackageInUid(appId, userId) { isValidTarget(it, userId) }
            if (!isValidTarget) {
                val uid = UserHandle.getUid(userId, appId)
                newState.userStates.forEachIndexed { targetUserIndex, _, targetUserState ->
                    targetUserState.appIdAppInteractionAccessFlags.forEachIndexed {
                        appIdIndex,
                        appId,
                        accessFlags ->
                        if (uid in accessFlags) {
                            newState
                                .mutateUserStateAt(targetUserIndex)
                                .mutateAppIdAppInteractionAccessFlags()
                                .mutateAt(appIdIndex) -= uid
                        }
                    }
                }
            }
        }
    }

    override fun MutateStateScope.upgradePackageState(
        packageState: PackageState,
        userId: Int,
        version: Int,
    ) {
        // TODO(b/522802210): re-enable once upgrade strategy finalized
        // with(upgrade) { upgradePackageState(packageState, userId, version) }
    }

    override fun BinaryXmlPullParser.parseUserState(state: MutableAccessState, userId: Int) {
        with(persistence) { this@parseUserState.parseUserState(state, userId) }
    }

    override fun BinaryXmlSerializer.serializeUserState(state: AccessState, userId: Int) {
        with(persistence) { this@serializeUserState.serializeUserState(state, userId) }
    }

    interface OnAppInteractionAccessFlagsChangedListener {
        fun onAppInteractionAccessFlagsChanged(interactorUid: Int)

        fun onStateMutated()
    }

    companion object {
        private val LOG_TAG = AppIdAppInteractionAccessPolicy::class.java.simpleName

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
