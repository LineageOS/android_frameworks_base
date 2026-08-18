/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.permission.access.appop

import android.app.AppOpsManager
import android.companion.virtual.VirtualDeviceManager
import android.os.Binder
import android.os.Handler
import android.os.UserHandle
import android.permission.PermissionManager
import android.util.ArrayMap
import android.util.ArraySet
import android.util.LongSparseArray
import android.util.Slog
import android.util.SparseArray
import android.util.SparseBooleanArray
import android.util.SparseIntArray
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.util.IntPair
import com.android.server.appop.AppOpsCheckingServiceInterface
import com.android.server.appop.AppOpsCheckingServiceInterface.AppOpsModeChangedListener
import com.android.server.permission.access.AccessCheckingService
import com.android.server.permission.access.GetStateScope
import com.android.server.permission.access.appop.AppOpModes.MODE_ALLOWED
import com.android.server.permission.access.appop.AppOpModes.MODE_ERRORED
import com.android.server.permission.access.appop.AppOpModes.MODE_FOREGROUND
import com.android.server.permission.access.appop.AppOpModes.MODE_IGNORED
import com.android.server.permission.access.collection.forEachIndexed
import com.android.server.permission.access.collection.minusAssign
import com.android.server.permission.access.collection.set
import com.android.server.permission.access.permission.DevicePermissionPolicy
import com.android.server.permission.access.permission.PermissionFlags
import com.android.server.permission.access.permission.PermissionPolicy
import com.android.server.permission.access.permission.PermissionService
import com.android.server.permission.access.util.hasBits

class AppOpService(private val service: AccessCheckingService) : AppOpsCheckingServiceInterface {
    private val packagePolicy = service.getPolicy(PackageAppOpPolicy::class.java)
    private val appIdPolicy = service.getPolicy(AppIdAppOpPolicy::class.java)
    private val permissionPolicy = service.getPolicy(PermissionPolicy::class.java)
    private val devicePermissionPolicy = service.getPolicy(DevicePermissionPolicy::class.java)

    private val context = service.context

    // Maps UID-based app op to its permission.
    private val uidAppOpToPermissionNames = SparseArray<String>()

    // Maps package-based app op to its permission.
    private val packageAppOpToPermissionNames = SparseArray<String>()

    // Maps appop code to its runtime permission
    private val runtimeAppOpToPermissionNames = SparseArray<String>()

    // Maps runtime permission to its appop codes
    private val runtimePermissionNameToAppOp = ArrayMap<String, Int>()

    private var foregroundableOps = SparseBooleanArray()

    /* Maps foreground permissions to their background permission. Background permissions aren't
    required to be runtime */
    private val foregroundToBackgroundPermissionName = ArrayMap<String, String>()

    /* Maps background permissions to their foreground permissions. Background permissions aren't
    required to be runtime */
    private val backgroundToForegroundPermissionNames = ArrayMap<String, ArraySet<String>>()

    private lateinit var handler: Handler

    @Volatile private var listeners = ArraySet<AppOpsModeChangedListener>()
    private val listenersLock = Any()

    fun initialize() {
        // TODO(b/252883039): Wrong handler. Inject main thread handler here.
        handler = Handler(context.mainLooper)

        appIdPolicy.addOnAppOpModeChangedListener(OnAppIdAppOpModeChangedListener())
        packagePolicy.addOnAppOpModeChangedListener(OnPackageAppOpModeChangedListener())
    }

    @VisibleForTesting
    override fun writeState() {
        // Not implemented because writes are handled automatically.
    }

    override fun readState() {
        // Not implemented because reads are handled automatically.
    }

    @VisibleForTesting
    override fun shutdown() {
        // Not implemented because writes are handled automatically.
    }

    override fun systemReady() {
        createPermissionAppOpMapping()
        val permissionListener = OnPermissionFlagsChangedListener()
        permissionPolicy.addOnPermissionFlagsChangedListener(permissionListener)
        devicePermissionPolicy.addOnPermissionFlagsChangedListener(permissionListener)
    }

    private fun createPermissionAppOpMapping() {
        val permissions = service.getState { with(permissionPolicy) { getPermissions() } }

        for (appOpCode in 0 until AppOpsManager._NUM_OP) {
            // Ops that default to MODE_FOREGROUND are foregroundable.
            if (AppOpsManager.opToDefaultMode(appOpCode) == AppOpsManager.MODE_FOREGROUND) {
                foregroundableOps[appOpCode] = true
            }
            AppOpsManager.opToPermission(appOpCode)?.let { permissionName ->
                // Multiple ops might map to a single permission but only one is considered the
                // runtime appop calculations.
                if (appOpCode == AppOpsManager.permissionToOpCode(permissionName)) {
                    val permission =
                        checkNotNull(permissions[permissionName]) {
                            "Missing permission definition for permission \"$permissionName\"" +
                                " associated with app op $appOpCode"
                        }

                    if (permission.isRuntime || AppOpsManager.opIsUidAppOpPermission(appOpCode)) {
                        uidAppOpToPermissionNames[appOpCode] = permissionName
                    }
                    if (AppOpsManager.opIsPackageAppOpPermission(appOpCode)) {
                        packageAppOpToPermissionNames[appOpCode] = permissionName
                    }
                    if (permission.isRuntime) {
                        runtimePermissionNameToAppOp[permissionName] = appOpCode
                        runtimeAppOpToPermissionNames[appOpCode] = permissionName
                        permission.permissionInfo.backgroundPermission?.let {
                            backgroundPermissionName ->
                            // Note: background permission may not be runtime,
                            // e.g. microphone/camera.
                            foregroundableOps[appOpCode] = true
                            foregroundToBackgroundPermissionName[permissionName] =
                                backgroundPermissionName
                            backgroundToForegroundPermissionNames
                                .getOrPut(backgroundPermissionName, ::ArraySet)
                                .add(permissionName)
                        }
                    }
                }
            }
        }
    }

    override fun getNonDefaultUidModes(
        uid: Int,
        deviceId: String,
        isPccUid: Boolean,
    ): SparseIntArray {
        val appId = UserHandle.getAppId(uid)
        val userId = UserHandle.getUserId(uid)
        service.getState {
            val modes =
                with(appIdPolicy) { opNameMapToOpSparseArray(getAppOpModes(appId, userId)?.map) }
            uidAppOpToPermissionNames.forEachIndexed { _, appOpCode, permissionName ->
                val isRuntimePermission = appOpCode in runtimeAppOpToPermissionNames
                val appOpName = AppOpsManager.opToPublicName(appOpCode)
                val mode =
                    getUidModeWithPermissionState(
                        appId,
                        userId,
                        deviceId,
                        appOpName,
                        permissionName,
                        isRuntimePermission,
                        isPccUid,
                    )
                if (mode != AppOpsManager.opToDefaultMode(appOpCode)) {
                    modes[appOpCode] = mode
                } else {
                    modes -= appOpCode
                }
            }

            return modes
        }
    }

    override fun getNonDefaultPackageModes(
        packageName: String,
        userId: Int,
        isPccUid: Boolean,
    ): SparseIntArray {
        service.getState {
            val modes = opNameMapToOpSparseArray(getPackageModes(packageName, userId))
            packageAppOpToPermissionNames.forEachIndexed { _, appOpCode, permissionName ->
                val mode =
                    getPackageModeWithPermissionState(packageName, userId, permissionName, isPccUid)
                        ?: return@forEachIndexed
                if (mode != AppOpsManager.opToDefaultMode(appOpCode)) {
                    modes[appOpCode] = mode
                } else {
                    modes -= appOpCode
                }
            }
            return modes
        }
    }

    override fun getUidsWithOpMode(op: Int, mode: Int, userId: Int): List<Int> {
        val opName = AppOpsManager.opToPublicName(op)
        return service.getState { with(appIdPolicy) { getUidsWithOpMode(opName, mode, userId) } }
    }

    override fun getUidMode(uid: Int, deviceId: String, op: Int, isPccUid: Boolean): Int {
        val appId = UserHandle.getAppId(uid)
        val userId = UserHandle.getUserId(uid)
        val appOpName = AppOpsManager.opToPublicName(op)
        val permissionName = uidAppOpToPermissionNames[op]

        if (permissionName == null) {
            return service.getState { with(appIdPolicy) { getAppOpMode(appId, userId, appOpName) } }
        }

        val isRuntimePermission = op in runtimeAppOpToPermissionNames
        return service.getState {
            getUidModeWithPermissionState(
                appId,
                userId,
                deviceId,
                appOpName,
                permissionName,
                isRuntimePermission,
                isPccUid,
            )
        }
    }

    private fun getUidModes(uid: Int): ArrayMap<String, Int>? {
        val appId = UserHandle.getAppId(uid)
        val userId = UserHandle.getUserId(uid)
        return service.getState { with(appIdPolicy) { getAppOpModes(appId, userId) } }?.map
    }

    private fun GetStateScope.getUidModeWithPermissionState(
        appId: Int,
        userId: Int,
        deviceId: String,
        appOpName: String,
        permissionName: String,
        isRuntimePermission: Boolean,
        isPccUid: Boolean,
    ): Int {
        val checkDevicePermissionFlags =
            deviceId != VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT &&
                permissionName in PermissionManager.DEVICE_AWARE_PERMISSIONS
        val permissionFlags =
            if (checkDevicePermissionFlags) {
                with(devicePermissionPolicy) {
                    getPermissionFlags(appId, deviceId, userId, permissionName)
                }
            } else {
                with(permissionPolicy) { getPermissionFlags(appId, userId, permissionName) }
            }

        if (!isRuntimePermission) {
            // We don't need to handle fuller permission in this non-runtime permission case,
            // because we are only inspecting the PRIVATE_COMPUTE_CORE_ONLY flag and not
            // inspecting the granted state here.
            if (!isPccUid && permissionFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY)) {
                return MODE_ERRORED
            }
            return with(appIdPolicy) { getAppOpMode(appId, userId, appOpName) }
        }

        val backgroundPermissionName = foregroundToBackgroundPermissionName[permissionName]
        val backgroundPermissionFlags =
            if (backgroundPermissionName != null) {
                if (checkDevicePermissionFlags) {
                    with(devicePermissionPolicy) {
                        getPermissionFlags(appId, deviceId, userId, backgroundPermissionName)
                    }
                } else {
                    with(permissionPolicy) {
                        getPermissionFlags(appId, userId, backgroundPermissionName)
                    }
                }
            } else {
                PermissionFlags.RUNTIME_GRANTED
            }
        val result =
            evaluateModeFromPermissionFlags(permissionFlags, backgroundPermissionFlags, isPccUid)
        if (result != MODE_IGNORED) {
            return result
        }

        val fullerPermissionName =
            PermissionService.getFullerPermission(permissionName) ?: return result
        val fullerAppOpName =
            runtimePermissionNameToAppOp[fullerPermissionName]?.let {
                AppOpsManager.opToPublicName(it)
            } ?: appOpName
        return getUidModeWithPermissionState(
            appId,
            userId,
            deviceId,
            fullerAppOpName,
            fullerPermissionName,
            isRuntimePermission,
            isPccUid,
        )
    }

    private fun evaluateModeFromPermissionFlags(
        foregroundFlags: Int,
        backgroundFlags: Int,
        isPccUid: Boolean,
    ): Int {
        val isForegroundGranted =
            PermissionFlags.isAppOpGranted(foregroundFlags) &&
                (isPccUid || !foregroundFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY))
        return if (isForegroundGranted) {
            val isBackgroundGranted =
                PermissionFlags.isAppOpGranted(backgroundFlags) &&
                    (isPccUid ||
                        !backgroundFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY))
            if (isBackgroundGranted) {
                MODE_ALLOWED
            } else {
                MODE_FOREGROUND
            }
        } else {
            MODE_IGNORED
        }
    }

    override fun setUidMode(uid: Int, deviceId: String, code: Int, mode: Int): Boolean {
        val appId = UserHandle.getAppId(uid)
        val userId = UserHandle.getUserId(uid)
        val appOpName = AppOpsManager.opToPublicName(code)

        if (code in runtimeAppOpToPermissionNames) {
            val oldMode = service.getState {
                with(appIdPolicy) { getAppOpMode(appId, userId, appOpName) }
            }
            val wouldHaveChanged = oldMode != mode
            if (wouldHaveChanged) {
                Slog.e(
                    LOG_TAG,
                    "Blocked setUidMode call for runtime permission app op:" +
                        " uid = $uid," +
                        " code = ${AppOpsManager.opToName(code)}," +
                        " mode = ${AppOpsManager.modeToName(mode)}," +
                        " callingUid = ${Binder.getCallingUid()}," +
                        " oldMode = ${AppOpsManager.modeToName(oldMode)}",
                    RuntimeException(),
                )
            }
            return false
        }

        var wasChanged: Boolean
        service.mutateState {
            wasChanged = with(appIdPolicy) { setAppOpMode(appId, userId, appOpName, mode) }
        }
        return wasChanged
    }

    override fun getPackageMode(packageName: String, op: Int, userId: Int, isPccUid: Boolean): Int {
        val opName = AppOpsManager.opToPublicName(op)
        val permissionName = packageAppOpToPermissionNames[op]
        return service.getState {
            getPackageModeWithPermissionState(packageName, userId, permissionName, isPccUid)
                ?: with(packagePolicy) { getAppOpMode(packageName, userId, opName) }
        }
    }

    private fun GetStateScope.getPackageModeWithPermissionState(
        packageName: String,
        userId: Int,
        permissionName: String?,
        isPccUid: Boolean,
    ): Int? {
        if (permissionName == null) {
            return null
        }
        val appId = state.externalState.packageStates[packageName]?.appId ?: return null
        val permissionFlags =
            with(permissionPolicy) { getPermissionFlags(appId, userId, permissionName) }
        if (!isPccUid && permissionFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY)) {
            return MODE_ERRORED
        }
        return null
    }

    private fun getPackageModes(packageName: String, userId: Int): ArrayMap<String, Int>? =
        service.getState { with(packagePolicy) { getAppOpModes(packageName, userId) } }?.map

    override fun setPackageMode(packageName: String, appOpCode: Int, mode: Int, userId: Int) {
        val appOpName = AppOpsManager.opToPublicName(appOpCode)

        if (appOpCode in runtimeAppOpToPermissionNames) {
            Slog.w(
                LOG_TAG,
                "(packageName=$packageName, userId=$userId)'s appop state" +
                    " for runtime op $appOpName should not be set directly.",
                RuntimeException(),
            )
            return
        }
        service.mutateState {
            with(packagePolicy) { setAppOpMode(packageName, userId, appOpName, mode) }
        }
    }

    override fun removeUid(uid: Int) {
        val appId = UserHandle.getAppId(uid)
        val userId = UserHandle.getUserId(uid)
        service.mutateState { with(appIdPolicy) { removeAppOpModes(appId, userId) } }
    }

    override fun removePackage(packageName: String, userId: Int): Boolean {
        var wasChanged: Boolean
        service.mutateState {
            wasChanged = with(packagePolicy) { removeAppOpModes(packageName, userId) }
        }
        return wasChanged
    }

    private fun opNameMapToOpSparseArray(modes: ArrayMap<String, Int>?): SparseIntArray =
        if (modes == null) {
            SparseIntArray()
        } else {
            val opSparseArray = SparseIntArray(modes.size)
            modes.forEachIndexed { _, opName, opMode ->
                opSparseArray.put(AppOpsManager.strOpToOp(opName), opMode)
            }
            opSparseArray
        }

    override fun clearAllModes() {
        // We don't need to implement this because it's only called in AppOpsService#readState
        // and we have our own persistence.
    }

    override fun getForegroundOps(
        uid: Int,
        deviceId: String,
        isPccUid: Boolean,
    ): SparseBooleanArray {
        return SparseBooleanArray().apply {
            getUidModes(uid)?.forEachIndexed { _, op, mode ->
                if (mode == AppOpsManager.MODE_FOREGROUND) {
                    this[AppOpsManager.strOpToOp(op)] = true
                }
            }
            foregroundableOps.forEachIndexed { _, op, _ ->
                if (getUidMode(uid, deviceId, op, isPccUid) == AppOpsManager.MODE_FOREGROUND) {
                    this[op] = true
                }
            }
        }
    }

    override fun getForegroundOps(
        packageName: String,
        userId: Int,
        isPccUid: Boolean,
    ): SparseBooleanArray {
        return SparseBooleanArray().apply {
            getPackageModes(packageName, userId)?.forEachIndexed { _, op, mode ->
                if (mode == AppOpsManager.MODE_FOREGROUND) {
                    this[AppOpsManager.strOpToOp(op)] = true
                }
            }
            foregroundableOps.forEachIndexed { _, op, _ ->
                if (
                    getPackageMode(packageName, op, userId, isPccUid) ==
                        AppOpsManager.MODE_FOREGROUND
                ) {
                    this[op] = true
                }
            }
        }
    }

    override fun addAppOpsModeChangedListener(listener: AppOpsModeChangedListener): Boolean {
        synchronized(listenersLock) {
            val newListeners = ArraySet(listeners)
            val result = newListeners.add(listener)
            listeners = newListeners
            return result
        }
    }

    override fun removeAppOpsModeChangedListener(listener: AppOpsModeChangedListener): Boolean {
        synchronized(listenersLock) {
            val newListeners = ArraySet(listeners)
            val result = newListeners.remove(listener)
            listeners = newListeners
            return result
        }
    }

    private inner class OnAppIdAppOpModeChangedListener :
        AppIdAppOpPolicy.OnAppOpModeChangedListener() {
        // (uid, appOpCode) -> newMode
        private val pendingChanges = LongSparseArray<Int>()

        override fun onAppOpModeChanged(
            appId: Int,
            userId: Int,
            appOpName: String,
            oldMode: Int,
            newMode: Int,
        ) {
            val uid = UserHandle.getUid(userId, appId)
            val appOpCode = AppOpsManager.strOpToOp(appOpName)
            val key = IntPair.of(uid, appOpCode)

            pendingChanges[key] = newMode
        }

        override fun onStateMutated() {
            val listenersLocal = listeners
            pendingChanges.forEachIndexed { _, key, mode ->
                listenersLocal.forEachIndexed { _, listener ->
                    val uid = IntPair.first(key)
                    val appOpCode = IntPair.second(key)

                    listener.onUidModeChanged(
                        uid,
                        appOpCode,
                        mode,
                        VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT,
                    )
                }
            }

            pendingChanges.clear()
        }
    }

    private inner class OnPackageAppOpModeChangedListener :
        PackageAppOpPolicy.OnAppOpModeChangedListener() {
        // (packageName, userId, appOpCode) -> newMode
        private val pendingChanges = ArrayMap<Triple<String, Int, Int>, Int>()

        override fun onAppOpModeChanged(
            packageName: String,
            userId: Int,
            appOpName: String,
            oldMode: Int,
            newMode: Int,
        ) {
            val appOpCode = AppOpsManager.strOpToOp(appOpName)
            val key = Triple(packageName, userId, appOpCode)

            pendingChanges[key] = newMode
        }

        override fun onStateMutated() {
            val listenersLocal = listeners
            pendingChanges.forEachIndexed { _, key, mode ->
                listenersLocal.forEachIndexed { _, listener ->
                    val packageName = key.first
                    val userId = key.second
                    val appOpCode = key.third

                    listener.onPackageModeChanged(packageName, userId, appOpCode, mode)
                }
            }

            pendingChanges.clear()
        }
    }

    private inner class OnPermissionFlagsChangedListener :
        PermissionPolicy.OnPermissionFlagsChangedListener,
        DevicePermissionPolicy.OnDevicePermissionFlagsChangedListener {
        // (uid, deviceId, appOpCode) -> newMode
        private val pendingChanges = ArrayMap<Triple<Int, String, Int>, Int>()

        override fun onPermissionFlagsChanged(
            appId: Int,
            userId: Int,
            permissionName: String,
            oldFlags: Int,
            newFlags: Int,
        ) {
            onDevicePermissionFlagsChanged(
                appId,
                userId,
                VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT,
                permissionName,
                oldFlags,
                newFlags,
            )
        }

        override fun onDevicePermissionFlagsChanged(
            appId: Int,
            userId: Int,
            deviceId: String,
            permissionName: String,
            oldFlags: Int,
            newFlags: Int,
        ) {
            backgroundToForegroundPermissionNames[permissionName]?.let { foregroundPermissions ->
                // This is a background permission; there may be multiple foreground permissions
                // affected.
                foregroundPermissions.forEachIndexed { _, foregroundPermissionName ->
                    runtimePermissionNameToAppOp[foregroundPermissionName]?.let { appOpCode ->
                        val foregroundPermissionFlags =
                            getPermissionFlags(appId, userId, foregroundPermissionName)
                        addPendingChangedModeIfNeeded(
                            appId,
                            userId,
                            deviceId,
                            appOpCode,
                            foregroundPermissionFlags,
                            oldFlags,
                            foregroundPermissionFlags,
                            newFlags,
                        )
                    }
                }
            }
                ?: foregroundToBackgroundPermissionName[permissionName]?.let { backgroundPermission
                    ->
                    runtimePermissionNameToAppOp[permissionName]?.let { appOpCode ->
                        val backgroundPermissionFlags =
                            getPermissionFlags(appId, userId, backgroundPermission)
                        addPendingChangedModeIfNeeded(
                            appId,
                            userId,
                            deviceId,
                            appOpCode,
                            oldFlags,
                            backgroundPermissionFlags,
                            newFlags,
                            backgroundPermissionFlags,
                        )
                    }
                }
                ?: runtimePermissionNameToAppOp[permissionName]?.let { appOpCode ->
                    addPendingChangedModeIfNeeded(
                        appId,
                        userId,
                        deviceId,
                        appOpCode,
                        oldFlags,
                        PermissionFlags.RUNTIME_GRANTED,
                        newFlags,
                        PermissionFlags.RUNTIME_GRANTED,
                    )
                }
        }

        private fun getPermissionFlags(appId: Int, userId: Int, permissionName: String): Int =
            service.getState {
                with(permissionPolicy) { getPermissionFlags(appId, userId, permissionName) }
            }

        private fun addPendingChangedModeIfNeeded(
            appId: Int,
            userId: Int,
            deviceId: String,
            appOpCode: Int,
            oldForegroundFlags: Int,
            oldBackgroundFlags: Int,
            newForegroundFlags: Int,
            newBackgroundFlags: Int,
        ) {
            val oldMode =
                evaluateModeFromPermissionFlags(oldForegroundFlags, oldBackgroundFlags, false)
            val newMode =
                evaluateModeFromPermissionFlags(newForegroundFlags, newBackgroundFlags, false)

            if (oldMode != newMode) {
                val uid = UserHandle.getUid(userId, appId)
                pendingChanges[Triple(uid, deviceId, appOpCode)] = newMode
            }
        }

        override fun onStateMutated() {
            val listenersLocal = listeners
            pendingChanges.forEachIndexed { _, key, mode ->
                listenersLocal.forEachIndexed { _, listener ->
                    val uid = key.first
                    val deviceId = key.second
                    val appOpCode = key.third

                    listener.onUidModeChanged(uid, appOpCode, mode, deviceId)
                }
            }

            pendingChanges.clear()
        }
    }

    companion object {
        private val LOG_TAG = AppOpService::class.java.simpleName
    }
}
