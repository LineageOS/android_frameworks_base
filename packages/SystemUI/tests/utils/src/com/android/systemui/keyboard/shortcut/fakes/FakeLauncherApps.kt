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

package com.android.systemui.keyboard.shortcut.fakes

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.UserHandle
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class FakeLauncherApps {

    private val activityListPerUser: MutableMap<Int, MutableList<LauncherActivityInfo>> =
        mutableMapOf()
    private val callbacks: MutableList<LauncherApps.Callback> = mutableListOf()
    private val shortcutsPerUser: MutableMap<Int, MutableList<ShortcutInfo>> = mutableMapOf()

    val launcherApps: LauncherApps = mock {
        on { getShortcutIcon(any()) }.then { mock<Icon>() }
        on { getShortcutIconDrawable(any(), any()) }.then { null }
        on { getShortcuts(any(), any()) }
            .then {
                val query = it.getArgument<LauncherApps.ShortcutQuery>(0)
                val userHandle = it.getArgument<UserHandle>(1)

                val packageField =
                    LauncherApps.ShortcutQuery::class.java.getDeclaredField("mPackage").apply {
                        isAccessible = true
                    }
                val packageName = packageField.get(query) as? String

                val userShortcuts =
                    shortcutsPerUser.getOrDefault(userHandle.identifier, emptyList())
                if (packageName != null) {
                    userShortcuts.filter { it.`package` == packageName }
                } else {
                    userShortcuts
                }
            }
        on { getActivityList(anyOrNull(), any()) }
            .then {
                val userHandle = it.getArgument<UserHandle>(1)

                activityListPerUser.getOrDefault(userHandle.identifier, emptyList())
            }
        on { registerCallback(any(), any()) }
            .then {
                val callback = it.getArgument<LauncherApps.Callback>(0)

                callbacks.add(callback)
            }
        on { unregisterCallback(any()) }
            .then {
                val callback = it.getArgument<LauncherApps.Callback>(0)

                callbacks.remove(callback)
            }
    }

    fun installPackageForUser(
        packageName: String,
        className: String,
        userHandle: UserHandle,
        iconRes: Int = 0,
        label: String = "",
    ) {
        val launcherActivityInfo: LauncherActivityInfo =
            buildLauncherActivityInfo(packageName, className, label, iconRes ?: 0)

        if (!activityListPerUser.containsKey(userHandle.identifier)) {
            activityListPerUser[userHandle.identifier] = mutableListOf()
        }

        activityListPerUser[userHandle.identifier]!!.add(launcherActivityInfo)

        callbacks.forEach { it.onPackageAdded(/* pkg= */ packageName, userHandle) }
    }

    private fun buildLauncherActivityInfo(
        packageName: String,
        className: String,
        label: String?,
        iconRes: Int = 0,
    ): LauncherActivityInfo {

        val applicationInfo: ApplicationInfo =
            ApplicationInfo().also {
                it.iconRes = iconRes
                it.packageName = packageName
            }

        val mockDrawable = mock<Drawable>()
        return mock {
            on { componentName }
                .thenReturn(ComponentName(/* pkg= */ packageName, /* cls= */ className))
            on { this.applicationInfo }.thenReturn(applicationInfo)
            on { this.label }.thenReturn(label)
            on { getIcon(any()) }.thenReturn(mockDrawable)
        }
    }

    fun uninstallPackageForUser(packageName: String, className: String, userHandle: UserHandle) {
        activityListPerUser[userHandle.identifier]?.removeIf {
            it.componentName.packageName == packageName && it.componentName.className == className
        }

        callbacks.forEach { it.onPackageRemoved(/* pkg= */ packageName, userHandle) }
    }

    fun populateShortcutsForPackage(
        packageName: String,
        userHandle: UserHandle,
        shortcuts: List<ShortcutInfo>,
    ) {
        val userId = userHandle.identifier
        val userShortcuts = shortcutsPerUser.getOrPut(userId) { mutableListOf() }
        userShortcuts.removeIf { it.`package` == packageName }
        userShortcuts.addAll(shortcuts)
    }

    fun setShortcutsForPackage(
        packageName: String,
        userHandle: UserHandle,
        shortcuts: List<ShortcutInfo>,
    ) {
        populateShortcutsForPackage(packageName, userHandle, shortcuts)
        callbacks.forEach { it.onShortcutsChanged(packageName, shortcuts, userHandle) }
    }

    fun triggerPackageChanged(packageName: String, userHandle: UserHandle) {
        callbacks.forEach { it.onPackageChanged(packageName, userHandle) }
    }

    fun triggerPackagesAvailable(
        packageNames: Array<String>,
        userHandle: UserHandle,
        replacing: Boolean = false,
    ) {
        callbacks.forEach { it.onPackagesAvailable(packageNames, userHandle, replacing) }
    }

    fun triggerPackagesUnavailable(
        packageNames: Array<String>,
        userHandle: UserHandle,
        replacing: Boolean = false,
    ) {
        callbacks.forEach { it.onPackagesUnavailable(packageNames, userHandle, replacing) }
    }
}

fun buildShortcutInfo(packageName: String, id: String, label: String): ShortcutInfo {
    return mock {
        on { `package` } doReturn packageName
        on { this.id } doReturn id
        on { this.label } doReturn label
    }
}
