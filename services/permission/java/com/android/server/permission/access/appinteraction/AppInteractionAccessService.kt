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
import android.app.ActivityOptions
import android.app.AppInteractionAccessInfo
import android.app.AppInteractionAccessServiceInterface
import android.app.AppInteractionContract
import android.app.AppInteractionManager
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_USER
import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.app.AppInteractionManager.ACTION_REQUEST_APP_INTERACTION_ACCESS
import android.app.AppInteractionManager.EXTRA_INTERACTOR_PACKAGE_NAME
import android.app.AppInteractionManager.EXTRA_REQUEST_APP_INTERACTION_ACCESS_RESULT
import android.app.AppInteractionManager.EXTRA_TARGET_PACKAGE_NAMES
import android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ALLOWED
import android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED
import android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ONE_TIME
import android.app.AppInteractionManagerInternal.ACCESS_ALLOWED
import android.app.AppInteractionManagerInternal.ACCESS_DENIED
import android.app.AppInteractionManagerInternal.ACCESS_REQUESTABLE
import android.app.IOnAppInteractionAccessChangeListener
import android.app.PendingIntent
import android.app.appfunctions.AppFunctionManager.PROPERTY_SUPPORT_APP_FUNCTION_USER_CONTROL
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.RemoteCallback
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.os.UserHandle
import android.permission.flags.Flags.appInteractionAccessControlEnabled
import android.util.ArraySet
import android.util.IndentingPrintWriter
import android.util.Slog
import android.util.SparseArray
import android.view.Display
import com.android.internal.util.DumpUtils
import com.android.server.FgThread
import com.android.server.LocalManagerRegistry
import com.android.server.LocalServices
import com.android.server.appfunctions.AppFunctionManagerInternal
import com.android.server.companion.virtual.VirtualDeviceManagerInternal
import com.android.server.permission.access.AccessCheckingService
import com.android.server.permission.access.AccessState
import com.android.server.permission.access.GetStateScope
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.PermissionEnforcer
import com.android.server.permission.access.util.flagsToString
import com.android.server.permission.access.util.hasBits
import com.android.server.permission.access.util.withIndent
import com.android.server.pm.PackageManagerLocal
import com.android.server.pm.UserManagerInternal
import com.android.server.pm.pkg.PackageState
import java.io.FileDescriptor
import java.io.PrintWriter
import java.util.concurrent.Executor
import java.util.function.Consumer

class AppInteractionAccessService(private val service: AccessCheckingService) :
    AppInteractionAccessServiceInterface {
    private val policy = service.getPolicy(AppInteractionAccessPolicy::class.java)
    // TODO(b/522801985): re-enabled once pregrant policy is finalized
    // private val pregrants = AppInteractionAccessPregrant(this)

    private val context = service.context
    private lateinit var packageManagerLocal: PackageManagerLocal
    private lateinit var userManagerInternal: UserManagerInternal
    private lateinit var permissionEnforcer: PermissionEnforcer
    private lateinit var listeners: OnAccessChangeListeners

    // Using getters because these local services aren't available until onSystemReady
    private val appFunctionManagerInternal: AppFunctionManagerInternal?
        get() = LocalServices.getService(AppFunctionManagerInternal::class.java)

    private val computerControlPackageManager
        get() =
            if (android.companion.virtualdevice.flags.Flags.computerControlAccess()) {
                LocalServices.getService(VirtualDeviceManagerInternal::class.java)
                    ?.computerControlPackageManager
            } else {
                null
            }

    fun initialize() {
        packageManagerLocal =
            LocalManagerRegistry.getManagerOrThrow(PackageManagerLocal::class.java)
        userManagerInternal = LocalServices.getService(UserManagerInternal::class.java)
        permissionEnforcer = PermissionEnforcer(context)
        listeners = OnAccessChangeListeners(FgThread.get().looper)
        policy.listener = listeners
    }

    override fun checkAccess(
        interactorPackageName: String,
        targetPackageName: String,
        userId: Int,
        allowCompatGranted: Boolean,
    ): Int {
        if (!appInteractionAccessControlEnabled()) {
            return ACCESS_DENIED
        }

        val methodName = "checkAccess"
        if (!userExists(methodName, userId)) {
            return ACCESS_DENIED
        }

        val interactorPackageState =
            getFilteredPackageState(interactorPackageName, userId, methodName)
                ?: return ACCESS_DENIED
        val effectiveTargetPackageState =
            getEffectiveTargetPackageState(targetPackageName, userId, methodName)
                ?: return ACCESS_DENIED

        val isAppFunctionSupported =
            isAppFunctionSupported(interactorPackageName, targetPackageName, userId)
        val isComputerControlSupported =
            isComputerControlSupported(interactorPackageName, targetPackageName, userId)
        if (!isAppFunctionSupported && !isComputerControlSupported) {
            return ACCESS_DENIED
        }

        val flags = service.getState {
            getAccessFlags(
                interactorPackageState,
                userId,
                effectiveTargetPackageState,
                userId,
                isAppFunctionSupported,
            )
        }
        return if (AppInteractionAccessPolicy.isAccessGranted(flags, allowCompatGranted)) {
            ACCESS_ALLOWED
        } else if (flags.hasBits(ACCESS_FLAG_UNREQUESTABLE)) {
            ACCESS_DENIED
        } else {
            ACCESS_REQUESTABLE
        }
    }

    override fun createRequestAccessIntentSender(
        interactorPackageName: String,
        targetPackageNames: Array<String>,
        userId: Int,
        displayId: Int,
        executor: Executor,
        callback: Consumer<@AppInteractionManager.RequestAccessResult IntArray>,
    ): IntentSender? {
        val methodName = "createRequestAccessIntentSender"
        if (!appInteractionAccessControlEnabled()) {
            Slog.w(LOG_TAG, "$methodName: appInteractionAccessControlEnabled flag not enabled")
            return null
        }
        if (!userExists(methodName, userId)) {
            return null
        }
        val effectiveTargetPackageNames =
            targetPackageNames
                .mapTo(LinkedHashSet()) { getEffectiveTargetPackageName(it) }
                .toTypedArray()
        val interactorPackageState =
            getUnfilteredPackageState(interactorPackageName, userId, methodName) ?: return null

        val remoteCallback = RemoteCallback { bundle ->
            val effectiveResults = bundle?.getIntArray(EXTRA_REQUEST_APP_INTERACTION_ACCESS_RESULT)
            val results =
                IntArray(targetPackageNames.size) { index ->
                    val effectiveTargetPackageName =
                        getEffectiveTargetPackageName(targetPackageNames[index])
                    val effectiveIndex =
                        effectiveTargetPackageNames.indexOf(effectiveTargetPackageName)
                    effectiveResults?.getOrNull(effectiveIndex) ?: REQUEST_ACCESS_RESULT_DENIED
                }
            results.forEachIndexed { index, result ->
                if (index >= targetPackageNames.size) return@forEachIndexed
                val targetPackageName = targetPackageNames[index]
                val flagMask =
                    ACCESS_FLAG_MASK_USER or ACCESS_FLAG_ONE_TIME or ACCESS_FLAG_UNREQUESTABLE
                val oldFlags =
                    getAccessFlags(interactorPackageName, userId, targetPackageName, userId) and
                        flagMask
                val newFlags =
                    when (result) {
                        REQUEST_ACCESS_RESULT_ALLOWED -> ACCESS_FLAG_USER_GRANTED
                        REQUEST_ACCESS_RESULT_ONE_TIME -> oldFlags or ACCESS_FLAG_ONE_TIME
                        REQUEST_ACCESS_RESULT_DENIED -> {
                            if (oldFlags.hasBits(ACCESS_FLAG_USER_REVOKED)) {
                                ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE
                            } else {
                                ACCESS_FLAG_USER_REVOKED
                            }
                        }
                        else -> oldFlags
                    }

                updateAccessFlags(
                    interactorPackageName,
                    userId,
                    targetPackageName,
                    userId,
                    flagMask,
                    newFlags,
                )
            }
            executor.execute { callback.accept(results) }
        }

        val hasDisplayId = displayId != Display.INVALID_DISPLAY
        val intent =
            Intent(ACTION_REQUEST_APP_INTERACTION_ACCESS).apply {
                putExtra(EXTRA_INTERACTOR_PACKAGE_NAME, interactorPackageName)
                putExtra(EXTRA_TARGET_PACKAGE_NAMES, effectiveTargetPackageNames)
                putExtra(Intent.EXTRA_USER, UserHandle.of(userId))
                putExtra(Intent.EXTRA_REMOTE_CALLBACK, remoteCallback)
                if (hasDisplayId) {
                    setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        val componentName = intent.resolveActivity(context.packageManager) ?: return null
        intent.setComponent(componentName)
        val optionsBundle =
            ActivityOptions.makeBasic()
                .apply {
                    setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    if (hasDisplayId) {
                        setLaunchDisplayId(displayId)
                    }
                }
                .toBundle()
        val identity = Binder.clearCallingIdentity()
        try {
            return PendingIntent.getActivityAsUser(
                    context,
                    UserHandle.getUid(userId, interactorPackageState.appId),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    optionsBundle,
                    UserHandle.of(userId),
                )
                .intentSender
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun getAccessFlags(
        interactorPackageName: String,
        interactorUserId: Int,
        targetPackageName: String,
        targetUserId: Int,
    ): Int {
        if (!appInteractionAccessControlEnabled()) {
            return 0
        }

        val methodName = "getAppInteractionAccessFlags"
        enforceCallingOrSelfCrossUserPermission(methodName, interactorUserId, targetUserId)
        if (!allUsersExist(methodName, interactorUserId, targetUserId)) {
            return 0
        }

        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val interactorPackageState =
            getFilteredPackageState(interactorPackageName, interactorUserId, methodName) ?: return 0
        val effectiveTargetPackageState =
            getEffectiveTargetPackageState(targetPackageName, targetUserId, methodName) ?: return 0

        val isAppFunctionSupported =
            isAppFunctionSupported(interactorPackageName, targetPackageName, interactorUserId)
        val isComputerControlSupported =
            isComputerControlSupported(interactorPackageName, targetPackageName, interactorUserId)
        if (!isAppFunctionSupported && !isComputerControlSupported) {
            return 0
        }

        return service.getState {
            getAccessFlags(
                interactorPackageState,
                interactorUserId,
                effectiveTargetPackageState,
                targetUserId,
                isAppFunctionSupported,
            )
        }
    }

    private fun GetStateScope.getAccessFlags(
        interactorPackageState: PackageState,
        interactorUserId: Int,
        targetPackageState: PackageState,
        targetUserId: Int,
        isAppFunctionSupported: Boolean,
    ): Int {
        with(policy) {
            val flags =
                getAccessFlags(
                    interactorPackageState.appId,
                    interactorUserId,
                    targetPackageState.appId,
                    targetUserId,
                )
            if (isAppFunctionSupported) {
                val androidPackage = interactorPackageState.androidPackage
                if (
                    androidPackage != null &&
                        androidPackage.targetSdkVersion <= Build.VERSION_CODES.CINNAMON_BUN
                ) {
                    val supportsUserControl =
                        androidPackage.properties[PROPERTY_SUPPORT_APP_FUNCTION_USER_CONTROL]
                            ?.getBoolean() ?: false
                    if (!supportsUserControl) {
                        return flags or AppInteractionManager.ACCESS_FLAG_COMPAT_GRANTED
                    }
                }
            }
            return flags
        }
    }

    override fun updateAccessFlags(
        interactorPackageName: String,
        interactorUserId: Int,
        targetPackageName: String,
        targetUserId: Int,
        flagMask: Int,
        flags: Int,
    ): Boolean {
        if (!appInteractionAccessControlEnabled()) {
            return false
        }

        val methodName = "updateAppInteractionAccessFlags"
        enforceCallingOrSelfCrossUserPermission(methodName, interactorUserId, targetUserId)
        if (!allUsersExist(methodName, interactorUserId, targetUserId)) {
            return false
        }

        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val interactorPackageState =
            getFilteredPackageState(interactorPackageName, interactorUserId, methodName)
                ?: return false
        val effectiveTargetPackageState =
            getEffectiveTargetPackageState(targetPackageName, targetUserId, methodName)
                ?: return false

        if (
            !isAppInteractionSupported(interactorPackageName, targetPackageName, interactorUserId)
        ) {
            return false
        }

        var changed = true
        service.mutateState {
            with(policy) {
                changed =
                    updateAccessFlags(
                        interactorPackageState.appId,
                        interactorUserId,
                        effectiveTargetPackageState.appId,
                        targetUserId,
                        flagMask,
                        flags,
                    )
            }
        }
        return changed
    }

    override fun getInteractorPackageNames(userId: Int): List<String> {
        if (!appInteractionAccessControlEnabled()) {
            return emptyList()
        }

        val methodName = "getInteractorPackageNames"
        if (!userExists(methodName, userId)) {
            return emptyList()
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val interactors = getInteractorPackageNamesInternal(userId)
        return filterPackageNames(interactors, userId)
    }

    override fun getInteractorAccessFlags(packageName: String, userId: Int): Map<String, Int>? {
        if (!appInteractionAccessControlEnabled()) {
            return null
        }

        val methodName = "getInteractorAccessFlags"
        if (!userExists(methodName, userId)) {
            return null
        }
        enforceCallingOrSelfCrossUserPermission(methodName, userId)
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )

        val interactorPackageState =
            getFilteredPackageState(packageName, userId, methodName) ?: return null
        val targetPackageNames = getTargetsForInteractor(packageName, userId) ?: return null
        val appFunctionSupportedTargets =
            appFunctionManagerInternal?.getTargetPackageNamesForAgent(
                packageName,
                userId,
                /* shouldExcludeSelfTarget= */ true,
            )

        return service.getState {
            packageManagerLocal.withFilteredSnapshot().use { snapshot ->
                buildMap {
                    targetPackageNames.forEachIndexed { _, targetPackageName ->
                        val effectiveTargetPackageState =
                            getEffectiveTargetPackageState(
                                targetPackageName,
                                userId,
                                methodName,
                                snapshot,
                            )
                        if (effectiveTargetPackageState != null) {
                            this[targetPackageName] =
                                getAccessFlags(
                                    interactorPackageState,
                                    userId,
                                    effectiveTargetPackageState,
                                    userId,
                                    appFunctionSupportedTargets?.contains(targetPackageName)
                                        ?: false,
                                )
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

        val effectiveTargetPackageState =
            getEffectiveTargetPackageState(packageName, userId, methodName) ?: return null
        val interactorPackageNames = getInteractorsForTarget(packageName, userId) ?: return null
        val appFunctionSupportedInteractors =
            appFunctionManagerInternal?.getAgentPackageNamesForTarget(
                packageName,
                userId,
                /* shouldExcludeSelfAgent= */ true,
            )

        return service.getState {
            packageManagerLocal.withFilteredSnapshot().use { snapshot ->
                buildMap {
                    interactorPackageNames.forEachIndexed { _, interactorPackageName ->
                        val interactorPackageState =
                            filterPackageState(
                                snapshot.getPackageState(interactorPackageName),
                                interactorPackageName,
                                userId,
                            )
                        if (interactorPackageState != null) {
                            this[interactorPackageName] =
                                getAccessFlags(
                                    interactorPackageState,
                                    userId,
                                    effectiveTargetPackageState,
                                    userId,
                                    appFunctionSupportedInteractors?.contains(interactorPackageName)
                                        ?: false,
                                )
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

        val interactorPackageState =
            getFilteredPackageState(interactorPackageName, userId, methodName) ?: return null
        val effectiveTargetPackageState =
            getEffectiveTargetPackageState(targetPackageName, userId, methodName) ?: return null

        val isAppFunctionSupported =
            isAppFunctionSupported(interactorPackageName, targetPackageName, userId)
        val isComputerControlSupported =
            isComputerControlSupported(interactorPackageName, targetPackageName, userId)
        if (!isAppFunctionSupported && !isComputerControlSupported) {
            return null
        }

        return service.getState {
            AppInteractionAccessInfo(
                interactorPackageName,
                targetPackageName,
                isAppFunctionSupported,
                isComputerControlSupported,
                getAccessFlags(
                    interactorPackageState,
                    userId,
                    effectiveTargetPackageState,
                    userId,
                    isAppFunctionSupported,
                ),
            )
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
        enforceCallingOrSelfCrossUserPermission(methodName, userId, allowAll = true)
        if (userId != UserHandle.USER_ALL && !userExists(methodName, userId)) {
            return
        }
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
        enforceCallingOrSelfCrossUserPermission(methodName, userId, allowAll = true)
        if (userId != UserHandle.USER_ALL && !userExists(methodName, userId)) {
            return
        }
        permissionEnforcer.enforceCallingOrSelfAnyPermission(
            methodName,
            Manifest.permission.MANAGE_APP_INTERACTION_ACCESS,
        )
        listeners.removeListener(listener, userId)
    }

    override fun dump(fd: FileDescriptor, pw: PrintWriter, args: Array<out String>?) {
        if (!DumpUtils.checkDumpPermission(context, LOG_TAG, pw)) {
            return
        }

        val writer = IndentingPrintWriter(pw, "  ")

        if (args.isNullOrEmpty() || args[0] == "-a") {
            service.getState {
                state.externalState.appIdPackageNames.forEachIndexed { _, appId, packageNames ->
                    if (
                        state.appInteractionUserStates.anyIndexed { _, _, userState ->
                            appId in userState.appIdAccessFlags
                        }
                    ) {
                        writer.dumpAppIdState(appId, state, packageNames)
                    }
                }
            }
        } else if (args[0] == "--app-id" && args.size == 2) {
            val appId = args[1].toIntOrNull()
            if (appId == null) {
                writer.println("Invalid app ID ${args[1]}.")
                return
            }
            service.getState {
                val packageNames = state.externalState.appIdPackageNames[appId]
                if (packageNames != null) {
                    writer.dumpAppIdState(appId, state, packageNames)
                } else {
                    writer.println("Unknown app ID $appId.")
                }
            }
        } else if (args[0] == "--package" && args.size == 2) {
            val packageName = args[1]
            service.getState {
                val packageState = state.externalState.packageStates[packageName]
                if (packageState != null) {
                    writer.dumpAppIdState(packageState.appId, state, indexedListSetOf(packageName))
                } else {
                    writer.println("Unknown package $packageName.")
                }
            }
        } else {
            writer.println(
                "Usage: dumpsys app_interaction [--app-id <APP_ID>] [--package <PACKAGE_NAME>]"
            )
        }
    }

    private fun IndentingPrintWriter.dumpAppIdState(
        appId: Int,
        state: AccessState,
        packageNames: IndexedListSet<String>,
    ) {
        println("App ID: $appId")
        withIndent {
            state.appInteractionUserStates.forEachIndexed { _, userId, userState ->
                println("User: $userId")
                withIndent {
                    println("App interaction accesses:")
                    withIndent {
                        userState.appIdAccessFlags[appId]?.forEachIndexed { _, targetUid, flags ->
                            val isGranted =
                                AppInteractionAccessPolicy.isAccessGranted(
                                    flags,
                                    allowCompatGranted = true,
                                )
                            val flagsString = flags.flagsToString {
                                AppInteractionManager.flagToString(it)
                            }
                            println("Target UID $targetUid: granted=$isGranted, flags=$flagsString")
                        }
                    }

                    packageNames.forEachIndexed { _, packageName ->
                        println("Package: $packageName")
                        withIndent {
                            println("version=${userState.packageVersions[packageName]}")
                            val androidPackage =
                                state.externalState.packageStates[packageName]?.androidPackage
                            if (androidPackage != null) {
                                val supportsUserControl =
                                    androidPackage.targetSdkVersion >
                                        Build.VERSION_CODES.CINNAMON_BUN ||
                                        androidPackage.properties[
                                                PROPERTY_SUPPORT_APP_FUNCTION_USER_CONTROL]
                                            ?.getBoolean() == true
                                println("supportsUserControl=$supportsUserControl")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun enforceCallingOrSelfCrossUserPermission(
        message: String?,
        interactorUserId: Int,
        targetUserId: Int,
    ) {
        enforceCallingOrSelfCrossUserPermission(message, interactorUserId)
        enforceCallingOrSelfCrossUserPermission(message, targetUserId)
    }

    private fun enforceCallingOrSelfCrossUserPermission(
        message: String?,
        userId: Int,
        allowAll: Boolean = false,
    ) {
        permissionEnforcer.enforceCallingOrSelfCrossUserPermission(
            userId,
            enforceFullPermission = true,
            enforceShellRestriction = true,
            message,
            allowAll,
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
            filterPackageState(
                snapshot.getPackageState(packageName),
                packageName,
                userId,
                methodName,
            )
        }

    private fun filterPackageNames(packageNames: ArraySet<String>, userId: Int): List<String> =
        packageManagerLocal.withFilteredSnapshot().use { snapshot ->
            buildList {
                packageNames.forEachIndexed { _, packageName ->
                    this +=
                        filterPackageState(
                                snapshot.getPackageState(packageName),
                                packageName,
                                userId,
                            )
                            ?.packageName ?: return@forEachIndexed
                }
            }
        }

    private fun getUnfilteredPackageState(
        packageName: String,
        userId: Int,
        methodName: String? = null,
    ): PackageState? =
        packageManagerLocal.withUnfilteredSnapshot().use {
            filterPackageState(it.packageStates[packageName], packageName, userId, methodName)
        }

    // Filters out uninstalled and disabled packages.
    private fun filterPackageState(
        packageState: PackageState?,
        packageName: String,
        userId: Int,
        methodName: String? = null,
    ): PackageState? {
        if (
            packageState == null ||
                !packageState.getUserStateOrDefault(userId).isInstalled ||
                !packageState.isEnabled(userId)
        ) {
            if (methodName != null) {
                Slog.w(LOG_TAG, "$methodName: Unknown package $packageName")
            }
            return null
        }
        return packageState
    }

    // See also ApplicationInfo.enabled and PackageUserStateUtils.isPackageEnabled()
    private fun PackageState.isEnabled(userId: Int): Boolean =
        when (getUserStateOrDefault(userId).enabledState) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> androidPackage?.isEnabled ?: true
        }

    private fun getInteractorPackageNamesInternal(userId: Int): ArraySet<String> {
        val interactors = arraySetOf<String>()
        appFunctionManagerInternal?.getAgentPackageNames(userId)?.let { interactors.addAll(it) }
        computerControlPackageManager?.getInteractorPackageNames(userId)?.let {
            interactors.addAll(it)
        }
        return interactors
    }

    private fun getInteractorsForTarget(targetPackageName: String, userId: Int): ArraySet<String>? {
        val appFunctionInteractors =
            appFunctionManagerInternal?.getAgentPackageNamesForTarget(
                targetPackageName,
                userId,
                /* shouldExcludeSelfAgent= */ true,
            )
        val computerControlInteractors =
            computerControlPackageManager?.getInteractorPackageNamesForTarget(
                targetPackageName,
                userId,
            )
        if (appFunctionInteractors == null && computerControlInteractors == null) {
            return null
        }
        return arraySetOf<String>().apply {
            appFunctionInteractors?.let { addAll(it) }
            computerControlInteractors?.let { addAll(it) }
        }
    }

    private fun getTargetsForInteractor(
        interactorPackageName: String,
        userId: Int,
    ): ArraySet<String>? {
        val appFunctionTargets =
            appFunctionManagerInternal?.getTargetPackageNamesForAgent(
                interactorPackageName,
                userId,
                /* shouldExcludeSelfTarget= */ true,
            )
        val computerControlTargets =
            computerControlPackageManager?.getTargetPackageNamesForInteractor(
                interactorPackageName,
                userId,
            )
        if (appFunctionTargets == null && computerControlTargets == null) {
            return null
        }
        return arraySetOf<String>().apply {
            appFunctionTargets?.let { addAll(it) }
            computerControlTargets?.let { addAll(it) }
        }
    }

    private fun isAppFunctionSupported(
        interactorPackageName: String,
        targetPackageName: String,
        userId: Int,
    ): Boolean =
        appFunctionManagerInternal
            ?.getTargetPackageNamesForAgent(
                interactorPackageName,
                userId,
                /* shouldExcludeSelfTarget= */ true,
            )
            ?.contains(targetPackageName) ?: false

    private fun isComputerControlSupported(
        interactorPackageName: String,
        targetPackageName: String,
        userId: Int,
    ): Boolean =
        computerControlPackageManager
            ?.getTargetPackageNamesForInteractor(interactorPackageName, userId)
            ?.contains(targetPackageName) ?: false

    private fun isAppInteractionSupported(
        interactorPackageName: String,
        targetPackageName: String,
        userId: Int,
    ): Boolean =
        isAppFunctionSupported(interactorPackageName, targetPackageName, userId) ||
            isComputerControlSupported(interactorPackageName, targetPackageName, userId)

    private fun getEffectiveTargetPackageState(
        targetPackageName: String,
        userId: Int,
        methodName: String,
        snapshot: PackageManagerLocal.FilteredSnapshot? = null,
    ): PackageState? {
        val targetPackageState =
            if (snapshot != null) {
                filterPackageState(
                    snapshot.getPackageState(targetPackageName),
                    targetPackageName,
                    userId,
                    methodName,
                )
            } else {
                getFilteredPackageState(targetPackageName, userId, methodName)
            } ?: return null

        val effectiveTargetPackageName = getEffectiveTargetPackageName(targetPackageName)
        if (targetPackageName == effectiveTargetPackageName) {
            return targetPackageState
        }

        return if (snapshot != null) {
            filterPackageState(
                snapshot.getPackageState(effectiveTargetPackageName),
                effectiveTargetPackageName,
                userId,
                methodName,
            )
        } else {
            getFilteredPackageState(effectiveTargetPackageName, userId, methodName)
        }
    }

    private fun getEffectiveTargetPackageName(targetPackageName: String): String {
        val deviceAssistancePackageNames =
            AppInteractionContract.getDeviceAssistancePackageNames(context)
        return if (targetPackageName in deviceAssistancePackageNames) {
            DEVICE_ASSISTANCE_PACKAGE_NAME
        } else {
            targetPackageName
        }
    }

    private class OnAccessChangeListeners(looper: Looper) :
        Handler(looper), AppInteractionAccessPolicy.OnAppInteractionAccessFlagsChangedListener {
        private val listeners =
            SparseArray<RemoteCallbackList<IOnAppInteractionAccessChangeListener>>()

        private val changedInteractorUids = MutableIntSet()

        override fun handleMessage(msg: Message) {
            val interactorUid = msg.what
            val userId = UserHandle.getUserId(interactorUid)
            listeners[userId]?.let { notifyListeners(it, interactorUid) }
            listeners[UserHandle.USER_ALL]?.let { notifyListeners(it, interactorUid) }
        }

        private fun notifyListeners(
            listeners: RemoteCallbackList<IOnAppInteractionAccessChangeListener>,
            interactorUid: Int,
        ) {
            listeners.broadcast { listener ->
                try {
                    listener.onAppInteractionAccessChanged(interactorUid)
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

        override fun onAppInteractionAccessFlagsChanged(interactorUid: Int) {
            changedInteractorUids += interactorUid
        }

        override fun onStateMutated() {
            changedInteractorUids.forEachIndexed { _, interactorUid ->
                obtainMessage(interactorUid).sendToTarget()
            }
            changedInteractorUids.clear()
        }
    }

    companion object {
        private val LOG_TAG = AppInteractionAccessService::class.java.simpleName

        private const val DEVICE_ASSISTANCE_PACKAGE_NAME = "android"
    }
}
