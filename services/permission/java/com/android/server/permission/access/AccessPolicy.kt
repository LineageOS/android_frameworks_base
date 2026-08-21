/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.permission.access

import android.permission.flags.Flags
import android.util.Slog
import com.android.modules.utils.BinaryXmlPullParser
import com.android.modules.utils.BinaryXmlSerializer
import com.android.server.SystemConfig
import com.android.server.permission.access.appinteraction.AppInteractionAccessPolicy
import com.android.server.permission.access.appop.AppIdAppOpPolicy
import com.android.server.permission.access.appop.PackageAppOpPolicy
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.immutable.IndexedMap
import com.android.server.permission.access.permission.DevicePermissionPolicy
import com.android.server.permission.access.permission.PermissionPolicy
import com.android.server.permission.access.util.attributeInt
import com.android.server.permission.access.util.attributeInterned
import com.android.server.permission.access.util.forEachTag
import com.android.server.permission.access.util.getAttributeIntOrThrow
import com.android.server.permission.access.util.getAttributeValueOrThrow
import com.android.server.permission.access.util.tag
import com.android.server.permission.access.util.tagName
import com.android.server.pm.permission.PermissionAllowlist
import com.android.server.pm.pkg.PackageState

class AccessPolicy
private constructor(private val policies: IndexedMap<Class<out Policy>, Policy>) {
    @Suppress("UNCHECKED_CAST")
    constructor() :
        this(
            MutableIndexedMap<Class<out Policy>, Policy>().apply {
                fun addPolicy(policy: Policy) {
                    put(policy.javaClass, policy)
                }
                addPolicy(PermissionPolicy())
                addPolicy(DevicePermissionPolicy())
                addPolicy(AppIdAppOpPolicy())
                addPolicy(PackageAppOpPolicy())
                addPolicy(AppInteractionAccessPolicy())
            } as IndexedMap<Class<out Policy>, Policy>
        )

    fun <T : Policy> getPolicy(policyClass: Class<T>): T =
        checkNotNull(policies[policyClass]) { "Policy ${policyClass.name} does not exist" } as T

    fun initialize(
        state: MutableAccessState,
        userIds: IntSet,
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        isLeanback: Boolean,
        configPermissions: Map<String, SystemConfig.PermissionEntry>,
        privilegedPermissionAllowlistPackages: IndexedListSet<String>,
        permissionAllowlist: PermissionAllowlist,
        implicitToSourcePermissions: IndexedMap<String, IndexedListSet<String>>,
    ) {
        state.mutateExternalState().apply {
            mutateUserIds() += userIds
            setPackageStates(packageStates)
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            packageStates.forEach { (_, packageState) ->
                if (packageState.isApex) {
                    return@forEach
                }
                mutateAppIdPackageNames()
                    .mutateOrPut(packageState.appId) { MutableIndexedListSet() }
                    .add(packageState.packageName)
            }
            setKnownPackages(knownPackages)
            setLeanback(isLeanback)
            setConfigPermissions(configPermissions)
            setPrivilegedPermissionAllowlistPackages(privilegedPermissionAllowlistPackages)
            setPermissionAllowlist(permissionAllowlist)
            setImplicitToSourcePermissions(implicitToSourcePermissions)
        }
        state.mutatePermissionUserStatesNoWrite().apply {
            userIds.forEachIndexed { _, userId -> this[userId] = MutablePermissionUserState() }
        }
        state.mutateAppInteractionUserStatesNoWrite().apply {
            userIds.forEachIndexed { _, userId -> this[userId] = MutableAppInteractionUserState() }
        }
    }

    fun GetStateScope.onStateMutated() {
        forEachPolicy { with(it) { onStateMutated() } }
    }

    fun MutateStateScope.onUserAdded(userId: Int) {
        newState.mutateExternalState().mutateUserIds() += userId
        newState.mutatePermissionUserStatesNoWrite()[userId] = MutablePermissionUserState()
        newState.mutateAppInteractionUserStatesNoWrite()[userId] = MutableAppInteractionUserState()
        forEachPolicy { with(it) { onUserAdded(userId) } }
        newState.externalState.packageStates.forEach { (_, packageState) ->
            if (packageState.isApex) {
                return@forEach
            }
            upgradePermissionPackageVersion(packageState, userId)
            upgradeAppInteractionPackageVersion(packageState, userId)
        }
    }

    fun MutateStateScope.onUserRemoved(userId: Int) {
        newState.mutateExternalState().mutateUserIds() -= userId
        newState.mutatePermissionUserStatesNoWrite() -= userId
        newState.mutateAppInteractionUserStatesNoWrite() -= userId
        forEachPolicy { with(it) { onUserRemoved(userId) } }
    }

    fun MutateStateScope.onStorageVolumeMounted(
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        volumeUuid: String?,
        packageNames: List<String>,
        isSystemUpdated: Boolean,
    ) {
        val addedAppIds = MutableIntSet()
        newState.mutateExternalState().apply {
            setPackageStates(packageStates)
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            packageStates.forEach { (packageName, packageState) ->
                if (packageState.isApex) {
                    return@forEach
                }
                if (packageState.volumeUuid == volumeUuid) {
                    // The APK for a package on a mounted storage volume may still be unavailable
                    // due to APK being deleted, e.g. after an OTA.
                    check(
                        packageState.androidPackage == null || packageNames.contains(packageName)
                    ) {
                        "Package $packageName on storage volume $volumeUuid didn't receive" +
                            " onPackageAdded() before onStorageVolumeMounted()"
                    }
                    val appId = packageState.appId
                    mutateAppIdPackageNames().mutateOrPut(appId) {
                        addedAppIds += appId
                        MutableIndexedListSet()
                    } += packageName
                }
            }
            validateAppIdPackageNames()
            setKnownPackages(knownPackages)
        }
        addedAppIds.forEachIndexed { _, appId ->
            forEachPolicy { with(it) { onAppIdAdded(appId) } }
        }
        forEachPolicy {
            with(it) { onStorageVolumeMounted(volumeUuid, packageNames, isSystemUpdated) }
        }
        packageStates.forEach { (_, packageState) ->
            if (packageState.isApex) {
                return@forEach
            }
            if (packageState.volumeUuid == volumeUuid) {
                newState.permissionUserStates.forEachIndexed { _, userId, _ ->
                    upgradePermissionPackageVersion(packageState, userId)
                }
                newState.appInteractionUserStates.forEachIndexed { _, userId, _ ->
                    upgradeAppInteractionPackageVersion(packageState, userId)
                }
            }
        }
    }

    fun MutateStateScope.onPackageAdded(
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        packageName: String,
    ) {
        val packageState = packageStates[packageName]
        checkNotNull(packageState) {
            "Added package $packageName isn't found in packageStates in onPackageAdded()"
        }
        val appId = packageState.appId
        var isAppIdAdded = false
        newState.mutateExternalState().apply {
            setPackageStates(packageStates)
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            mutateAppIdPackageNames().mutateOrPut(appId) {
                isAppIdAdded = true
                MutableIndexedListSet()
            } += packageName
            validateAppIdPackageNames()
            setKnownPackages(knownPackages)
        }
        if (isAppIdAdded) {
            forEachPolicy { with(it) { onAppIdAdded(appId) } }
        }
        forEachPolicy { with(it) { onPackageAdded(packageState) } }
        newState.permissionUserStates.forEachIndexed { _, userId, _ ->
            upgradePermissionPackageVersion(packageState, userId)
        }
        newState.appInteractionUserStates.forEachIndexed { _, userId, _ ->
            upgradeAppInteractionPackageVersion(packageState, userId)
        }
    }

    fun MutateStateScope.onPackageRemoved(
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        packageName: String,
        appId: Int,
    ) {
        check(packageName !in packageStates) {
            "Removed package $packageName is still in packageStates in onPackageRemoved()"
        }
        var isAppIdRemoved = false
        newState.mutateExternalState().apply {
            setPackageStates(packageStates)
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            mutateAppIdPackageNames().mutate(appId)?.apply {
                this -= packageName
                if (isEmpty()) {
                    mutateAppIdPackageNames() -= appId
                    isAppIdRemoved = true
                }
            }
            validateAppIdPackageNames()
            setKnownPackages(knownPackages)
        }
        forEachPolicy { with(it) { onPackageRemoved(packageName, appId) } }
        if (isAppIdRemoved) {
            forEachPolicy { with(it) { onAppIdRemoved(appId) } }
        }
        newState.permissionUserStates.forEachIndexed { userStateIndex, _, userState ->
            if (packageName in userState.packageVersions) {
                newState.mutatePermissionUserStateAt(userStateIndex).mutatePackageVersions() -=
                    packageName
            }
        }
        newState.appInteractionUserStates.forEachIndexed { userStateIndex, _, userState ->
            if (packageName in userState.packageVersions) {
                newState.mutateAppInteractionUserStateAt(userStateIndex).mutatePackageVersions() -=
                    packageName
            }
        }
    }

    fun MutateStateScope.onPackageInstalled(
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        packageName: String,
        userId: Int,
    ) {
        newState.mutateExternalState().apply {
            setPackageStates(packageStates)
            validateAppIdPackageNames()
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            setKnownPackages(knownPackages)
        }
        val packageState = packageStates[packageName]
        checkNotNull(packageState) {
            "Installed package $packageName isn't found in packageStates in onPackageInstalled()"
        }
        forEachPolicy { with(it) { onPackageInstalled(packageState, userId) } }
    }

    fun MutateStateScope.onPackageUninstalled(
        packageStates: Map<String, PackageState>,
        disabledSystemPackageStates: Map<String, PackageState>,
        knownPackages: IntMap<Array<String>>,
        packageName: String,
        appId: Int,
        userId: Int,
    ) {
        newState.mutateExternalState().apply {
            setPackageStates(packageStates)
            validateAppIdPackageNames()
            setDisabledSystemPackageStates(disabledSystemPackageStates)
            setKnownPackages(knownPackages)
        }
        forEachPolicy { with(it) { onPackageUninstalled(packageName, appId, userId) } }
    }

    // Work around package state disappearing without being reported by package manager
    // (b/365075551)
    private fun MutableExternalState.validateAppIdPackageNames() {
        val appIdPackageNames = mutateAppIdPackageNames()
        val packageStates = packageStates
        appIdPackageNames.forEachReversedIndexed { appIdIndex, appId, packageNames ->
            var mutablePackageNames: MutableIndexedListSet<String>? = null
            packageNames.forEachReversedIndexed { packageNameIndex, packageName ->
                if (packageName !in packageStates) {
                    Slog.wtf(LOG_TAG, "Package $packageName disappeared from packageStates")
                    if (mutablePackageNames == null) {
                        mutablePackageNames = appIdPackageNames.mutateAt(appIdIndex)
                    }
                    mutablePackageNames.removeAt(packageNameIndex)
                }
            }
            if (mutablePackageNames?.isEmpty() == true) {
                appIdPackageNames.removeAt(appIdIndex)
            }
        }
    }

    fun MutateStateScope.onSystemReady() {
        newState.mutateExternalState().setSystemReady(true)
        forEachPolicy { with(it) { onSystemReady() } }
    }

    fun migratePermissionSystemState(state: MutableAccessState) {
        forEachPolicy { with(it) { migratePermissionSystemState(state) } }
    }

    fun migratePermissionUserState(state: MutableAccessState, userId: Int) {
        forEachPolicy { with(it) { migratePermissionUserState(state, userId) } }
    }

    fun migrateAppInteractionSystemState(state: MutableAccessState) {
        forEachPolicy { with(it) { migrateAppInteractionSystemState(state) } }
    }

    fun migrateAppInteractionUserState(state: MutableAccessState, userId: Int) {
        forEachPolicy { with(it) { migrateAppInteractionUserState(state, userId) } }
    }

    private fun MutateStateScope.upgradePermissionPackageVersion(
        packageState: PackageState,
        userId: Int,
    ) {
        if (packageState.androidPackage == null) {
            return
        }

        val packageName = packageState.packageName
        // The version would be latest when the package is new to the system, e.g. newly
        // installed, first boot, or system apps added via OTA.
        val version = newState.permissionUserStates[userId]!!.packageVersions[packageName]
        when {
            version == null ->
                newState.mutatePermissionUserState(userId)!!.mutatePackageVersions()[packageName] =
                    PERMISSION_VERSION_LATEST
            version < PERMISSION_VERSION_LATEST -> {
                forEachPolicy {
                    with(it) { upgradePermissionPackageState(packageState, userId, version) }
                }
                newState.mutatePermissionUserState(userId)!!.mutatePackageVersions()[packageName] =
                    PERMISSION_VERSION_LATEST
            }
            version == PERMISSION_VERSION_LATEST -> {}
            else ->
                Slog.w(
                    LOG_TAG,
                    "Unexpected permission version $version for package $packageName," +
                        "latest version is $PERMISSION_VERSION_LATEST",
                )
        }
    }

    private fun MutateStateScope.upgradeAppInteractionPackageVersion(
        packageState: PackageState,
        userId: Int,
    ) {
        if (packageState.androidPackage == null) {
            return
        }

        val packageName = packageState.packageName
        val version = newState.appInteractionUserStates[userId]!!.packageVersions[packageName]
        when {
            version == null ->
                newState
                    .mutateAppInteractionUserState(userId)!!
                    .mutatePackageVersions()[packageName] = APP_INTERACTION_VERSION_LATEST
            version < APP_INTERACTION_VERSION_LATEST -> {
                forEachPolicy {
                    with(it) { upgradeAppInteractionPackageState(packageState, userId, version) }
                }
                newState
                    .mutateAppInteractionUserState(userId)!!
                    .mutatePackageVersions()[packageName] = APP_INTERACTION_VERSION_LATEST
            }
            version == APP_INTERACTION_VERSION_LATEST -> {}
            else ->
                Slog.w(
                    LOG_TAG,
                    "Unexpected app interaction version $version for package $packageName," +
                        "latest version is $APP_INTERACTION_VERSION_LATEST",
                )
        }
    }

    fun BinaryXmlPullParser.parsePermissionSystemState(state: MutableAccessState) {
        forEachTag {
            when (tagName) {
                TAG_ACCESS -> {
                    forEachTag { forEachPolicy { with(it) { parsePermissionSystemState(state) } } }
                }
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing permission system state",
                    )
            }
        }
    }

    fun BinaryXmlSerializer.serializePermissionSystemState(state: AccessState) {
        tag(TAG_ACCESS) { forEachPolicy { with(it) { serializePermissionSystemState(state) } } }
    }

    fun BinaryXmlPullParser.parsePermissionUserState(state: MutableAccessState, userId: Int) {
        forEachTag {
            when (tagName) {
                TAG_ACCESS -> {
                    forEachTag {
                        when (tagName) {
                            TAG_PACKAGE_VERSIONS -> parsePermissionPackageVersions(state, userId)
                            TAG_DEFAULT_PERMISSION_GRANT -> parsePermissionPregrant(state, userId)
                            else -> {
                                forEachPolicy {
                                    with(it) { parsePermissionUserState(state, userId) }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing permission user state for user $userId",
                    )
                }
            }
        }
    }

    private fun BinaryXmlPullParser.parsePermissionPackageVersions(
        state: MutableAccessState,
        userId: Int,
    ) {
        val userState = state.mutatePermissionUserState(userId, WriteMode.NONE)!!
        parsePackageVersions(state, userState, userState.mutatePackageVersions())
    }

    private fun BinaryXmlPullParser.parsePermissionPregrant(
        state: MutableAccessState,
        userId: Int,
    ) {
        val userState = state.mutatePermissionUserState(userId, WriteMode.NONE)!!
        val fingerprint = getAttributeValueOrThrow(ATTR_FINGERPRINT).intern()
        userState.setPregrantFingerprint(fingerprint)
    }

    fun BinaryXmlSerializer.serializePermissionUserState(state: AccessState, userId: Int) {
        tag(TAG_ACCESS) {
            serializePackageVersions(state.permissionUserStates[userId]!!.packageVersions)
            serializePermissionPregrantFingerprint(
                state.permissionUserStates[userId]!!.pregrantFingerprint
            )
            forEachPolicy { with(it) { serializePermissionUserState(state, userId) } }
        }
    }

    private fun BinaryXmlSerializer.serializePermissionPregrantFingerprint(fingerprint: String?) {
        if (fingerprint != null) {
            tag(TAG_DEFAULT_PERMISSION_GRANT) { attributeInterned(ATTR_FINGERPRINT, fingerprint) }
        }
    }

    fun BinaryXmlPullParser.parseAppInteractionSystemState(state: MutableAccessState) {
        forEachTag {
            when (tagName) {
                TAG_APP_INTERACTION -> {
                    forEachTag {
                        forEachPolicy { with(it) { parseAppInteractionSystemState(state) } }
                    }
                }
                else ->
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing app interaction system state",
                    )
            }
        }
    }

    fun BinaryXmlSerializer.serializeAppInteractionSystemState(state: AccessState) {
        tag(TAG_APP_INTERACTION) {
            forEachPolicy { with(it) { serializeAppInteractionSystemState(state) } }
        }
    }

    fun BinaryXmlPullParser.parseAppInteractionUserState(state: MutableAccessState, userId: Int) {
        forEachTag {
            when (tagName) {
                TAG_APP_INTERACTION -> {
                    forEachTag {
                        when (tagName) {
                            TAG_PACKAGE_VERSIONS ->
                                parseAppInteractionPackageVersions(state, userId)
                            TAG_PREGRANT -> parseAppInteractionPregrant(state, userId)
                            else -> {
                                forEachPolicy {
                                    with(it) { parseAppInteractionUserState(state, userId) }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Slog.w(
                        LOG_TAG,
                        "Ignoring unknown tag $tagName when parsing app interaction user state for user $userId",
                    )
                }
            }
        }
    }

    private fun BinaryXmlPullParser.parseAppInteractionPackageVersions(
        state: MutableAccessState,
        userId: Int,
    ) {
        val userState = state.mutateAppInteractionUserState(userId, WriteMode.NONE)!!
        parsePackageVersions(state, userState, userState.mutatePackageVersions())
    }

    private fun BinaryXmlPullParser.parsePackageVersions(
        state: MutableAccessState,
        userState: MutableWritableState,
        packageVersions: MutableIndexedMap<String, Int>,
    ) {
        forEachTag {
            when (tagName) {
                TAG_PACKAGE -> parsePackageVersion(packageVersions)
                else ->
                    Slog.w(LOG_TAG, "Ignoring unknown tag $tagName when parsing package versions")
            }
        }
        packageVersions.forEachReversedIndexed { packageVersionIndex, packageName, _ ->
            if (packageName !in state.externalState.packageStates) {
                Slog.w(LOG_TAG, "Dropping unknown $packageName when parsing package versions")
                packageVersions.removeAt(packageVersionIndex)
                userState.requestWriteMode(WriteMode.ASYNCHRONOUS)
            }
        }
    }

    private fun BinaryXmlPullParser.parsePackageVersion(
        packageVersions: MutableIndexedMap<String, Int>
    ) {
        val packageName = getAttributeValueOrThrow(ATTR_NAME).intern()
        val version = getAttributeIntOrThrow(ATTR_VERSION)
        packageVersions[packageName] = version
    }

    private fun BinaryXmlPullParser.parseAppInteractionPregrant(
        state: MutableAccessState,
        userId: Int,
    ) {
        val userState = state.mutateAppInteractionUserState(userId, WriteMode.NONE)!!
        val fingerprint = getAttributeValueOrThrow(ATTR_FINGERPRINT).intern()
        userState.setPregrantFingerprint(fingerprint)
    }

    fun BinaryXmlSerializer.serializeAppInteractionUserState(state: AccessState, userId: Int) {
        tag(TAG_APP_INTERACTION) {
            serializePackageVersions(state.appInteractionUserStates[userId]!!.packageVersions)
            serializePregrantFingerprint(
                state.appInteractionUserStates[userId]!!.pregrantFingerprint
            )
            forEachPolicy { with(it) { serializeAppInteractionUserState(state, userId) } }
        }
    }

    private fun BinaryXmlSerializer.serializePregrantFingerprint(fingerprint: String?) {
        if (fingerprint != null) {
            tag(TAG_PREGRANT) { attributeInterned(ATTR_FINGERPRINT, fingerprint) }
        }
    }

    private fun BinaryXmlSerializer.serializePackageVersions(
        packageVersions: IndexedMap<String, Int>
    ) {
        tag(TAG_PACKAGE_VERSIONS) {
            packageVersions.forEachIndexed { _, packageName, version ->
                tag(TAG_PACKAGE) {
                    attributeInterned(ATTR_NAME, packageName)
                    attributeInt(ATTR_VERSION, version)
                }
            }
        }
    }

    private inline fun forEachPolicy(action: (Policy) -> Unit) {
        policies.forEachIndexed { _, _, policy -> action(policy) }
    }

    companion object {
        private val LOG_TAG = AccessPolicy::class.java.simpleName

        internal val PERMISSION_VERSION_LATEST =
            if (Flags.skipRuntimePermissionAppOpSync()) {
                21
            } else if (
                Flags.locationButtonEnabled() && Flags.accessLocalNetworkPermissionEnabled()
            ) {
                // accessLocalNetworkPermissionEnabled flag is already in nextfood.
                20
            } else if (Flags.accessLocalNetworkPermissionEnabled()) {
                // Version 18 is skipped because it was taken by a rolled back launch for app
                // function.
                19
            } else {
                17
            }

        internal const val APP_INTERACTION_VERSION_LATEST = 1

        private const val TAG_ACCESS = "access"
        private const val TAG_APP_INTERACTION = "app-interaction"
        private const val TAG_DEFAULT_PERMISSION_GRANT = "default-permission-grant"
        private const val TAG_PREGRANT = "pregrant"
        private const val TAG_PACKAGE_VERSIONS = "package-versions"
        private const val TAG_PACKAGE = "package"

        private const val ATTR_FINGERPRINT = "fingerprint"
        private const val ATTR_NAME = "name"
        private const val ATTR_VERSION = "version"
    }
}

abstract class Policy {
    open fun GetStateScope.onStateMutated() {}

    open fun MutateStateScope.onUserAdded(userId: Int) {}

    open fun MutateStateScope.onUserRemoved(userId: Int) {}

    open fun MutateStateScope.onAppIdAdded(appId: Int) {}

    open fun MutateStateScope.onAppIdRemoved(appId: Int) {}

    open fun MutateStateScope.onStorageVolumeMounted(
        volumeUuid: String?,
        packageNames: List<String>,
        isSystemUpdated: Boolean,
    ) {}

    open fun MutateStateScope.onPackageAdded(packageState: PackageState) {}

    open fun MutateStateScope.onPackageRemoved(packageName: String, appId: Int) {}

    open fun MutateStateScope.onPackageInstalled(packageState: PackageState, userId: Int) {}

    open fun MutateStateScope.onPackageUninstalled(packageName: String, appId: Int, userId: Int) {}

    open fun MutateStateScope.onSystemReady() {}

    open fun migratePermissionSystemState(state: MutableAccessState) {}

    open fun migratePermissionUserState(state: MutableAccessState, userId: Int) {}

    open fun migrateAppInteractionSystemState(state: MutableAccessState) {}

    open fun migrateAppInteractionUserState(state: MutableAccessState, userId: Int) {}

    open fun MutateStateScope.upgradePermissionPackageState(
        packageState: PackageState,
        userId: Int,
        version: Int,
    ) {}

    open fun MutateStateScope.upgradeAppInteractionPackageState(
        packageState: PackageState,
        userId: Int,
        version: Int,
    ) {}

    open fun BinaryXmlPullParser.parsePermissionSystemState(state: MutableAccessState) {}

    open fun BinaryXmlSerializer.serializePermissionSystemState(state: AccessState) {}

    open fun BinaryXmlPullParser.parsePermissionUserState(state: MutableAccessState, userId: Int) {}

    open fun BinaryXmlSerializer.serializePermissionUserState(state: AccessState, userId: Int) {}

    open fun BinaryXmlPullParser.parseAppInteractionSystemState(state: MutableAccessState) {}

    open fun BinaryXmlSerializer.serializeAppInteractionSystemState(state: AccessState) {}

    open fun BinaryXmlPullParser.parseAppInteractionUserState(
        state: MutableAccessState,
        userId: Int,
    ) {}

    open fun BinaryXmlSerializer.serializeAppInteractionUserState(
        state: AccessState,
        userId: Int,
    ) {}
}
