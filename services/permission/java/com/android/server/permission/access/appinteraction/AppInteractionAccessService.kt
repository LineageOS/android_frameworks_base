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

import android.Manifest
import android.app.AppInteractionAccessInfo
import android.app.AppInteractionAccessServiceInterface
import android.app.AppInteractionManager.ACCESS_REQUEST_STATE_UNREQUESTABLE
import android.app.IOnAppInteractionAccessChangeListener
import android.content.pm.SignedPackage
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.os.UserHandle
import android.permission.flags.Flags.appInteractionAccessControlEnabled
import android.util.Slog
import android.util.SparseArray
import com.android.server.FgThread
import com.android.server.LocalManagerRegistry
import com.android.server.LocalServices
import com.android.server.permission.access.AccessCheckingService
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.PermissionEnforcer
import com.android.server.pm.PackageManagerLocal
import com.android.server.pm.UserManagerInternal
import com.android.server.pm.pkg.PackageState

class AppInteractionAccessService(private val service: AccessCheckingService) :
    AppInteractionAccessServiceInterface {
    private val policy = service.getPolicy(AppIdAppInteractionAccessPolicy::class.java)
    // TODO(b/522801985): re-enabled once pregrant policy is finalized
    // private val pregrants = AppInteractionAccessPregrant(this)

    private val context = service.context
    private lateinit var packageManagerLocal: PackageManagerLocal
    private lateinit var userManagerInternal: UserManagerInternal
    private lateinit var permissionEnforcer: PermissionEnforcer
    private lateinit var listeners: OnAccessChangeListeners

    fun initialize() {
        packageManagerLocal =
            LocalManagerRegistry.getManagerOrThrow(PackageManagerLocal::class.java)
        userManagerInternal = LocalServices.getService(UserManagerInternal::class.java)
        permissionEnforcer = PermissionEnforcer(context)
        listeners = OnAccessChangeListeners(FgThread.get().looper)
        policy.listener = listeners
    }

    override fun getAccessRequestState(
        agentPackageName: String,
        agentUserId: Int,
        targetPackageName: String,
        targetUserId: Int,
    ): Int {
        if (!appInteractionAccessControlEnabled()) {
            return ACCESS_REQUEST_STATE_UNREQUESTABLE
        }

        val methodName = "getAppInteractionAccessRequestState"
        enforceCallingOrSelfCrossUserPermission(methodName, agentUserId, targetUserId)
        if (!allUsersExist(methodName, agentUserId, targetUserId)) {
            return ACCESS_REQUEST_STATE_UNREQUESTABLE
        }

        val agentPackageState =
            getFilteredPackageState(agentPackageName, agentUserId, methodName)
                ?: return ACCESS_REQUEST_STATE_UNREQUESTABLE

        if (agentPackageState.appId != UserHandle.getAppId(Binder.getCallingUid())) {
            permissionEnforcer.enforceCallingOrSelfAnyPermission(
                methodName,
                Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
            )
        }
        val targetPackageState =
            getFilteredPackageState(targetPackageName, targetUserId, methodName)
                ?: return ACCESS_REQUEST_STATE_UNREQUESTABLE

        return service.getState {
            with(policy) {
                getAccessRequestState(
                    agentPackageState.appId,
                    agentUserId,
                    targetPackageState.appId,
                    targetUserId,
                )
            }
        }
    }

    override fun getAccessFlags(
        agentPackageName: String,
        agentUserId: Int,
        targetPackageName: String,
        targetUserId: Int,
    ): Int {
        if (!appInteractionAccessControlEnabled()) {
            return 0
        }

        val methodName = "getAppInteractionAccessFlags"
        enforceCallingOrSelfCrossUserPermission(methodName, agentUserId, targetUserId)
        if (!allUsersExist(methodName, agentUserId, targetUserId)) {
            return 0
        }

        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val agentPackageState =
            getFilteredPackageState(agentPackageName, agentUserId, methodName) ?: return 0
        val targetPackageState =
            getFilteredPackageState(targetPackageName, targetUserId, methodName) ?: return 0

        return service.getState {
            with(policy) {
                getAccessFlags(
                    agentPackageState.appId,
                    agentUserId,
                    targetPackageState.appId,
                    targetUserId,
                )
            }
        }
    }

    override fun setAgentAllowlist(agentAllowlist: Set<SignedPackage>?) {
        service.onAgentAllowlistChanged(agentAllowlist)
    }

    override fun updateAccessFlags(
        agentPackageName: String,
        agentUserId: Int,
        targetPackageName: String,
        targetUserId: Int,
        flagMask: Int,
        flags: Int,
    ): Boolean {
        if (!appInteractionAccessControlEnabled()) {
            return false
        }

        val methodName = "updateAppInteractionAccessFlags"
        enforceCallingOrSelfCrossUserPermission(methodName, agentUserId, targetUserId)
        if (!allUsersExist(methodName, agentUserId, targetUserId)) {
            return false
        }

        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val agentPackageState =
            getFilteredPackageState(agentPackageName, agentUserId, methodName) ?: return false
        val targetPackageState =
            getFilteredPackageState(targetPackageName, targetUserId, methodName) ?: return false
        var changed = true
        service.mutateState {
            with(policy) {
                changed =
                    updateAccessFlags(
                        agentPackageState.appId,
                        agentUserId,
                        targetPackageState.appId,
                        targetUserId,
                        flagMask,
                        flags,
                    )
            }
        }
        return changed
    }

    override fun getAgentPackageNames(userId: Int): List<String> {
        if (!appInteractionAccessControlEnabled()) {
            return emptyList()
        }

        val methodName = "getAgentPackageNames"
        if (!userExists(methodName, userId)) {
            return emptyList()
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        return service.getState {
            with(policy) { filterPackageNames(getAgentPackageNames(userId), userId) }
        }
    }

    override fun getAgentAccessFlags(packageName: String, userId: Int): Map<String, Int>? {
        if (!appInteractionAccessControlEnabled()) {
            return null
        }

        val methodName = "getAgentAccessFlags"
        if (!userExists(methodName, userId)) {
            return null
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val agentPackageState =
            getFilteredPackageState(packageName, userId, methodName) ?: return null

        // TODO(b/527071556): check the AF and CC allowlists

        return service.getState {
            with(policy) {
                packageManagerLocal.withFilteredSnapshot().use { snapshot ->
                    val targetPackageNames = getTargetPackageNames(userId)
                    buildMap {
                        targetPackageNames.forEachIndexed { _, targetPackageName ->
                            val targetPackageState =
                                filterPackageState(snapshot, targetPackageName, userId)
                            if (targetPackageState != null) {
                                this[targetPackageName] =
                                    getAccessFlags(
                                        agentPackageState.appId,
                                        userId,
                                        targetPackageState.appId,
                                        userId,
                                    )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun getTargetAccessFlags(packageName: String, userId: Int): Map<String, Int>? {
        if (!appInteractionAccessControlEnabled()) {
            return null
        }

        val methodName = "getTargetAccessFlags"
        if (!userExists(methodName, userId)) {
            return null
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val targetPackageState =
            getFilteredPackageState(packageName, userId, methodName) ?: return null

        // TODO(b/527071556): check the AF and CC allowlists

        return service.getState {
            with(policy) {
                packageManagerLocal.withFilteredSnapshot().use { snapshot ->
                    val agentPackageNames = getAgentPackageNames(userId)
                    buildMap {
                        agentPackageNames.forEachIndexed { _, agentPackageName ->
                            val agentPackageState =
                                filterPackageState(snapshot, agentPackageName, userId)
                            if (agentPackageState != null) {
                                this[agentPackageName] =
                                    getAccessFlags(
                                        agentPackageState.appId,
                                        userId,
                                        targetPackageState.appId,
                                        userId,
                                    )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun getAccessInfo(
        interactorPackageName: String,
        targetPackageName: String,
        userId: Int,
    ): AppInteractionAccessInfo? {
        if (!appInteractionAccessControlEnabled()) {
            return null
        }

        val methodName = "getAccessInfo"
        if (!userExists(methodName, userId)) {
            return null
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        // TODO(b/527071556): check the AF and CC allowlists

        val interactorPackageState =
            getFilteredPackageState(interactorPackageName, userId, methodName) ?: return null
        val targetPackageState =
            getFilteredPackageState(targetPackageName, userId, methodName) ?: return null

        return service.getState {
            with(policy) {
                AppInteractionAccessInfo(
                    interactorPackageName,
                    targetPackageName,
                    true, // isAppFunctionSupported
                    true, // isComputerControlSupported
                    getAccessFlags(
                        interactorPackageState.appId,
                        userId,
                        targetPackageState.appId,
                        userId,
                    ),
                )
            }
        }
    }

    override fun onUserStarting(userId: Int) {
        if (!appInteractionAccessControlEnabled()) {
            return
        }
        // TODO(b/522801985): re-enabled once pregrant policy is finalized
        // service.mutateState { with(pregrants) { applyIfNeeded(userId) } }
    }

    override fun addOnAccessChangedListener(
        listener: IOnAppInteractionAccessChangeListener,
        userId: Int,
    ) {
        if (!appInteractionAccessControlEnabled()) {
            return
        }
        val methodName = "addOnAccessChangedListener"
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )
        listeners.addListener(listener, userId)
    }

    override fun removeOnAccessChangedListener(
        listener: IOnAppInteractionAccessChangeListener,
        userId: Int,
    ) {
        if (!appInteractionAccessControlEnabled()) {
            return
        }
        val methodName = "removeOnAccessChangedListener"
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )
        listeners.removeListener(listener, userId)
    }

    private fun enforceCallingOrSelfCrossUserPermission(
        message: String?,
        agentUserId: Int,
        targetUserId: Int,
    ) {
        enforceCallingOrSelfCrossUserPermission(message, agentUserId)
        enforceCallingOrSelfCrossUserPermission(message, targetUserId)
    }

    private fun enforceCallingOrSelfCrossUserPermission(message: String?, userId: Int) {
        permissionEnforcer.enforceCallingOrSelfCrossUserPermission(
            userId,
            enforceFullPermission = true,
            enforceShellRestriction = true,
            message,
        )
    }

    private fun allUsersExist(methodName: String, userId1: Int, userId2: Int): Boolean =
        userExists(methodName, userId1) && userExists(methodName, userId2)

    private fun userExists(methodName: String, userId: Int): Boolean {
        val exists = userManagerInternal.exists(userId)
        if (!exists) {
            Slog.w(LOG_TAG, "$methodName: Unknown user $userId")
        }
        return exists
    }

    private fun getFilteredPackageState(
        packageName: String,
        userId: Int,
        methodName: String,
    ): PackageState? =
        packageManagerLocal.withFilteredSnapshot().use { snapshot ->
            filterPackageState(snapshot, packageName, userId, methodName)
        }

    private fun filterPackageNames(packageNames: List<String>, userId: Int): List<String> =
        packageManagerLocal.withFilteredSnapshot().use { snapshot ->
            buildList {
                packageNames.forEachIndexed { _, packageName ->
                    this +=
                        filterPackageState(snapshot, packageName, userId)?.packageName
                            ?: return@forEachIndexed
                }
            }
        }

    private fun filterPackageState(
        snapshot: PackageManagerLocal.FilteredSnapshot,
        packageName: String,
        userId: Int,
        methodName: String? = null,
    ): PackageState? {
        val state = snapshot.getPackageState(packageName)
        if (state == null || !state.getUserStateOrDefault(userId).isInstalled) {
            if (methodName != null) {
                Slog.w(LOG_TAG, "$methodName: Unknown package $packageName")
            }
            return null
        }
        return state
    }

    private class OnAccessChangeListeners(looper: Looper) :
        Handler(looper),
        AppIdAppInteractionAccessPolicy.OnAppInteractionAccessFlagsChangedListener {
        private val listeners =
            SparseArray<RemoteCallbackList<IOnAppInteractionAccessChangeListener>>()

        private val changedAgentUids = MutableIntSet()

        override fun handleMessage(msg: Message) {
            val agentUid = msg.what
            listeners[UserHandle.getUserId(agentUid)]?.broadcast { listener ->
                try {
                    listener.onAppInteractionAccessChanged(agentUid)
                } catch (e: RemoteException) {
                    Slog.e(LOG_TAG, "Error when calling OnAppInteractionAccessChangedListener", e)
                }
            }
        }

        fun addListener(listener: IOnAppInteractionAccessChangeListener, userId: Int) {
            listeners.getOrPut(userId) { RemoteCallbackList() }.register(listener)
        }

        fun removeListener(listener: IOnAppInteractionAccessChangeListener, userId: Int) {
            listeners[userId]?.unregister(listener)
        }

        override fun onAppInteractionAccessFlagsChanged(agentUid: Int) {
            changedAgentUids += agentUid
        }

        override fun onStateMutated() {
            changedAgentUids.forEachIndexed { _, agentUid ->
                obtainMessage(agentUid).sendToTarget()
            }
            changedAgentUids.clear()
        }
    }

    companion object {
        private val LOG_TAG = AppInteractionAccessService::class.java.simpleName
    }
}
