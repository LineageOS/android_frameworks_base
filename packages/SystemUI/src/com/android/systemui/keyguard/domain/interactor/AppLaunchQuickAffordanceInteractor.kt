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

package com.android.systemui.keyguard.domain.interactor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.biometrics.Utils.toBitmap
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.data.quickaffordance.AppLaunchShortcutInfo
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract as Contract
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLockedInteractor
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class AppLaunchQuickAffordanceInteractor
@Inject
constructor(
    deviceEntryInteractor: DeviceEntryInteractor,
    userVisibleAppsRepository: UserVisibleAppsRepository,
    userLockedInteractor: UserLockedInteractor,
    private val context: Context,
    private val repository: AppLaunchQuickAffordanceRepository,
    private val selectedUserInteractor: SelectedUserInteractor,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Application private val applicationScope: CoroutineScope,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val packageManager: PackageManager = context.packageManager

    private val iconResourceIdCache = ConcurrentHashMap<String, Int>()
    private val labelCache = ConcurrentHashMap<String, String>()

    private val currentUser: Flow<UserHandle> =
        selectedUserInteractor.selectedUser.map { UserHandle.of(it) }

    private val committedShortcuts: Flow<Map<String, AppLaunchShortcutInfo>> =
        selectedUserInteractor.selectedUser.flatMapLatest { userId ->
            repository.storedAppLaunchShortcutInfos(userId)
        }

    val activeShortcuts: StateFlow<Map<String, AppLaunchShortcutInfo>> =
        combine(
                committedShortcuts,
                repository.stagedAppLaunchShortcutInfos,
                deviceEntryInteractor.isDeviceEntered,
                currentUser,
                userLockedInteractor.isUserUnlocked(UserHandle.CURRENT),
                userVisibleAppsRepository.userVisibleApps,
            ) { args ->
                val committedShortcuts = args[0] as Map<String, AppLaunchShortcutInfo>
                val stagedShortcuts = args[1] as Map<String, AppLaunchShortcutInfo>
                val isDeviceEntered = args[2] as Boolean
                val currentUser = args[3] as UserHandle
                val isCurrentUserUnlocked = args[4] as Boolean
                // arg[5] intentionally not declared

                // Short circuit if current user has never unlocked.
                if (!isCurrentUserUnlocked) {
                    return@combine emptyMap()
                }
                val shorcutsMap = if (isDeviceEntered) stagedShortcuts else committedShortcuts
                val result = mutableMapOf<String, AppLaunchShortcutInfo>()
                iconResourceIdCache.clear()
                labelCache.clear()
                shorcutsMap.forEach { (key, info) ->
                    if (isShortcutValid(info, currentUser)) {
                        result[key] = info
                        iconResourceIdCache[info.key] =
                            queryShortcutIconResourceId(info, currentUser)
                        labelCache[info.key] = queryShortcutLabel(info, currentUser)
                    }
                }
                result
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .onEach { notifyLockscreenQuickAffordanceChanges() }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = emptyMap(),
            )

    /**
     * Check each element of the AppLaunchShortcutInfo, if available, and ensure that it is valid
     */
    private fun isShortcutValid(info: AppLaunchShortcutInfo, currentUser: UserHandle): Boolean {
        // TODO(b/525099320) possibly remove shortcuts if they are valid within here
        val packageName = info.packageName
        val isPackageEnabled =
            try {
                launcherApps?.isPackageEnabled(packageName, currentUser) ?: false
            } catch (e: Exception) {
                false
            }
        if (!isPackageEnabled) {
            return false
        }

        if (info.className != null) {
            val component = ComponentName(packageName, info.className)
            val isActivityEnabled =
                try {
                    launcherApps?.isActivityEnabled(component, currentUser) ?: false
                } catch (e: Exception) {
                    false
                }
            if (!isActivityEnabled) {
                return false
            }
        }

        val appShortcutId = info.appShortcutId
        if (appShortcutId != null) {
            return isAppShortcutIdValid(info, currentUser)
        }
        return true
    }

    private fun isAppShortcutIdValid(info: AppLaunchShortcutInfo, user: UserHandle): Boolean {
        val appShortcutId = info.appShortcutId ?: return false
        val query =
            LauncherApps.ShortcutQuery().apply {
                setPackage(info.packageName)
                setShortcutIds(listOf(appShortcutId))
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            }
        val shortcuts =
            try {
                launcherApps?.getShortcuts(query, user)
            } catch (e: Exception) {
                Log.e(TAG, "Error while retrieving app shortcuts", e)
                null
            }
        return !shortcuts.isNullOrEmpty()
    }

    fun hasFlagShowWhenLocked(info: AppLaunchShortcutInfo): Boolean {
        val componentName =
            if (info.className != null) {
                ComponentName(info.packageName, info.className)
            } else {
                val launchIntent = getIntentForPackageName(info) ?: return false
                launchIntent.component ?: return false
            }
        try {
            val activityInfo = packageManager.getActivityInfo(componentName, 0)
            val hasFlagShowWhenLocked =
                (activityInfo.flags and ActivityInfo.FLAG_SHOW_WHEN_LOCKED) != 0
            return hasFlagShowWhenLocked
        } catch (e: Exception) {
            return false
        }
    }

    fun getShortcutIconResourceId(info: AppLaunchShortcutInfo): Int {
        val userId = selectedUserInteractor.getSelectedUserId()
        return iconResourceIdCache[info.key]
            ?: queryShortcutIconResourceId(info, UserHandle.of(userId))
    }

    /** To be used only when the user is unlocked */
    fun getShortcutLabel(info: AppLaunchShortcutInfo): String {
        val userId = selectedUserInteractor.getSelectedUserId()
        return labelCache[info.key] ?: queryShortcutLabel(info, UserHandle.of(userId))
    }

    private fun queryShortcutIconResourceId(info: AppLaunchShortcutInfo, user: UserHandle): Int {
        val appShortcutId = info.appShortcutId
        if (appShortcutId != null) {
            val query =
                LauncherApps.ShortcutQuery().apply {
                    setPackage(info.packageName)
                    setShortcutIds(listOf(appShortcutId))
                    setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    )
                }
            val shortcuts =
                try {
                    // This must not be called when the user is locked
                    launcherApps?.getShortcuts(query, user)
                } catch (e: Exception) {
                    Log.e(TAG, "Error while getting ShortcutIconResourceId", e)
                    null
                }
            val shortcut = shortcuts?.firstOrNull()
            if (shortcut != null) {
                return shortcut.iconResourceId
            }
        }

        try {
            val appInfo = launcherApps?.getApplicationInfo(info.packageName, 0, user)
            if (appInfo != null) {
                return appInfo.icon
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load icon resource ID for ${info.packageName}", e)
        }

        return 0
    }

    fun queryShortcutLabel(key: String): String? {
        val info = getAppLaunchShortcutInfo(key) ?: return null
        return queryShortcutLabel(info, UserHandle.of(selectedUserInteractor.getSelectedUserId()))
    }

    fun queryShortcutLabel(info: AppLaunchShortcutInfo, currentUser: UserHandle): String {
        val appShortcutId = info.appShortcutId
        if (appShortcutId != null) {
            val query =
                LauncherApps.ShortcutQuery().apply {
                    setPackage(info.packageName)
                    setShortcutIds(listOf(appShortcutId))
                    setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    )
                }
            val shortcuts =
                try {
                    launcherApps?.getShortcuts(query, currentUser)
                } catch (e: Exception) {
                    null
                }
            val shortcut = shortcuts?.firstOrNull()
            if (shortcut != null) {
                val label = shortcut.label
                if (label != null) {
                    return label.toString()
                }
            }
        }

        try {
            val appInfo = launcherApps?.getApplicationInfo(info.packageName, 0, currentUser)
            if (appInfo != null) {
                val label =
                    packageManager.getUserBadgedLabel(
                        appInfo.loadLabel(packageManager),
                        currentUser,
                    )
                if (label != null) {
                    return label.toString()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load label for ${info.packageName}", e)
        }

        return ""
    }

    fun getShortcutIcon(info: AppLaunchShortcutInfo): Drawable? {
        val userId = selectedUserInteractor.getSelectedUserId()
        val user = UserHandle.of(userId)
        val appShortcutId = info.appShortcutId
        if (appShortcutId != null) {
            val query =
                LauncherApps.ShortcutQuery().apply {
                    setPackage(info.packageName)
                    setShortcutIds(listOf(appShortcutId))
                    setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                    )
                }
            val shortcuts =
                try {
                    launcherApps?.getShortcuts(query, user)
                } catch (e: Exception) {
                    null
                }
            val shortcutInfo = shortcuts?.firstOrNull()
            if (shortcutInfo != null) {
                val icon = launcherApps?.getShortcutIconDrawable(shortcutInfo, 0)
                if (icon != null) return getScaledIconDrawable(icon)
            }
        }
        return try {
            val icon =
                if (info.className != null) {
                    packageManager.getActivityIcon(ComponentName(info.packageName, info.className))
                } else {
                    packageManager.getApplicationIcon(info.packageName)
                }
            getScaledIconDrawable(icon)
        } catch (e: Exception) {
            null
        }
    }

    private fun getScaledIconDrawable(drawable: Drawable): Drawable {
        val res = context.resources
        val iconSize = (ICON_DRAWABLE_SIZE * res.displayMetrics.density).toInt()

        val isAdaptive = drawable is AdaptiveIconDrawable
        val targetDrawable =
            if (isAdaptive && drawable.monochrome != null) {
                drawable.monochrome
            } else if (isAdaptive) {
                drawable.foreground
            } else {
                drawable
            }

        val bitmap = createBitmap(iconSize, iconSize)
        val canvas = Canvas(bitmap)
        // There is extra padding around the adaptiveIconDrawable that we should remove
        if (isAdaptive) {
            val offset = ((ICON_SCALE - 1f) * iconSize / 2f).toInt()
            targetDrawable?.setBounds(-offset, -offset, iconSize + offset, iconSize + offset)
        } else {
            targetDrawable?.setBounds(0, 0, iconSize, iconSize)
        }
        targetDrawable?.draw(canvas)

        return bitmap.toDrawable(res)
    }

    fun getIntentForPackageName(info: AppLaunchShortcutInfo): Intent? {
        val userId = selectedUserInteractor.getSelectedUserId()
        val packageManager = context.createContextAsUser(UserHandle.of(userId), 0).packageManager
        return packageManager.getLaunchIntentForPackage(info.packageName)
    }

    fun getIntentForClassName(info: AppLaunchShortcutInfo): Intent {
        return Intent().apply { component = ComponentName(info.packageName, info.className!!) }
    }

    fun launchAppShortcut(info: AppLaunchShortcutInfo) {
        val appShortcutId = info.appShortcutId
        if (appShortcutId == null) {
            Log.e(TAG, "Tried to launch App Shortcut with a null appShortcutId")
            return
        }
        try {
            launcherApps?.startShortcut(
                info.packageName,
                appShortcutId,
                null,
                null,
                UserHandle.of(selectedUserInteractor.getSelectedUserId()),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch app shortcut", e)
        }
    }

    private fun notifyLockscreenQuickAffordanceChanges() {
        context.contentResolver.notifyChange(
            Contract.LockScreenQuickAffordances.SelectionTable.URI,
            null,
        )
        context.contentResolver.notifyChange(
            Contract.LockScreenQuickAffordances.AffordanceTable.URI,
            null,
        )
    }

    private fun ensureStagedShortcutsInitialized() {
        if (repository.stagedAppLaunchShortcutInfos.value.isEmpty()) {
            val userId = selectedUserInteractor.getSelectedUserId()
            val stored = repository.getStoredAppLaunchShortcutInfos(userId)
            if (stored.isNotEmpty()) {
                repository.stagedAppLaunchShortcutInfos.value = stored
            }
        }
    }

    /**
     * Retrieve the latest staged or committed shortcut info for the given key synchronously. This
     * avoids asynchronous flow delays for picker/settings queries.
     */
    fun getAppLaunchShortcutInfo(key: String): AppLaunchShortcutInfo? {
        ensureStagedShortcutsInitialized()
        return repository.stagedAppLaunchShortcutInfos.value[key]
    }

    fun stageShortcutChange(
        packageName: String,
        className: String?,
        shortcutId: String?,
        targetKey: String? = null,
    ): String? {
        ensureStagedShortcutsInitialized()
        val userId = selectedUserInteractor.getSelectedUserId()
        val key = targetKey ?: repository.getFirstAvailableStagedKey(userId) ?: return null
        val info = AppLaunchShortcutInfo(key, packageName, className, shortcutId)
        repository.stagedAppLaunchShortcutInfos.value =
            repository.stagedAppLaunchShortcutInfos.value.toMutableMap().apply { put(key, info) }
        notifyLockscreenQuickAffordanceChanges()
        return key
    }

    fun stageShortcutDeletion(key: String) {
        ensureStagedShortcutsInitialized()
        repository.stagedAppLaunchShortcutInfos.value =
            repository.stagedAppLaunchShortcutInfos.value.toMutableMap().apply { remove(key) }
        notifyLockscreenQuickAffordanceChanges()
    }

    fun getPackageNameForIconResourceId(iconResourceId: Int): String? {
        // First try to retrieve the package name from stagedShortcuts
        repository.stagedAppLaunchShortcutInfos.value.values.forEach { info ->
            if (getShortcutIconResourceId(info) == iconResourceId) {
                return info.packageName
            }
        }
        // Fall back to stored
        val userId = selectedUserInteractor.getSelectedUserId()
        repository.getStoredAppLaunchShortcutInfos(userId).values.forEach { info ->
            if (getShortcutIconResourceId(info) == iconResourceId) {
                return info.packageName
            }
        }
        return null
    }

    fun applyChanges() {
        val userId = selectedUserInteractor.getSelectedUserId()
        repository.applyChanges(userId)
        notifyLockscreenQuickAffordanceChanges()
    }

    fun hasStagedChanges(): Boolean {
        val userId = selectedUserInteractor.getSelectedUserId()
        val committed = repository.getStoredAppLaunchShortcutInfos(userId)
        val staged = repository.stagedAppLaunchShortcutInfos.value
        return committed != staged
    }

    fun resetChanges() {
        val userId = selectedUserInteractor.getSelectedUserId()
        repository.stagedAppLaunchShortcutInfos.value =
            repository.getStoredAppLaunchShortcutInfos(userId)
        notifyLockscreenQuickAffordanceChanges()
    }

    fun getAffordanceIconBitmap(
        packageName: String,
        iconResourceId: Int,
        user: UserHandle,
    ): Bitmap? {
        return try {
            val packageContext = context.createPackageContextAsUser(packageName, 0, user)
            val drawable = packageContext.getDrawable(iconResourceId) ?: return null
            val scaledDrawable = getScaledIconDrawable(drawable)
            return scaledDrawable.toBitmap()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Error loading affordance icon: package=$packageName, resId=0x${Integer.toHexString(iconResourceId)}",
                e,
            )
            null
        }
    }

    companion object {
        private const val TAG = "AppLaunchQuickAffordanceInteractor"
        // See the following link for documentation on max foreground and background sizes
        // https://developer.android.com/develop/ui/compose/system/icon_design_adaptive#design-adaptive-icons
        // 66dp is max size for the foreground
        // 108dp is the size of the background
        // 1-66dp/108dp=0.39 + 1 = 1.39
        private const val ICON_SCALE = 1.39f
        private const val ICON_DRAWABLE_SIZE = 36
    }
}
