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

package com.android.systemui.media.dialog.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.RouteListingPreference
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Handles intent resolution, package manager queries, and IPC calls related to navigating out of
 * the Media Output Switcher dialog.
 */
class MediaNavigationRepository
@Inject
constructor(
    @Application private val context: Context,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /** Resolves the launch intent for the given package name. */
    suspend fun getAppLaunchIntent(packageName: String, userHandle: UserHandle): Intent? =
        withContext(backgroundDispatcher) {
            context
                .createContextAsUser(userHandle, /* flags= */ 0)
                .packageManager
                .getLaunchIntentForPackage(packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }

    /** Resolves the in-app media routing settings intent. */
    fun getInAppRoutingIntent(componentName: ComponentName, routeId: String): Intent =
        Intent(RouteListingPreference.ACTION_TRANSFER_MEDIA).apply {
            component = componentName
            putExtra(RouteListingPreference.EXTRA_ROUTE_ID, routeId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Resolves the missing permissions dialog intent. */
    fun getResolveMissingPermissionsIntent(
        componentName: ComponentName,
        permissions: List<String>,
    ): Intent =
        Intent(RouteListingPreference.ACTION_RESOLVE_MISSING_PERMISSIONS).apply {
            component = componentName
            putStringArrayListExtra(
                RouteListingPreference.EXTRA_MISSING_PERMISSIONS,
                ArrayList(permissions),
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Resolves the Bluetooth pairing/settings intent. */
    suspend fun getBluetoothSettingsIntent(): Intent =
        withContext(backgroundDispatcher) {
            val launchIntent =
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            val deepLinkIntent = Intent(Settings.ACTION_SETTINGS_EMBED_DEEP_LINK_ACTIVITY)
            if (deepLinkIntent.resolveActivity(context.packageManager) != null) {
                deepLinkIntent.apply {
                    setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(
                        Settings.EXTRA_SETTINGS_EMBEDDED_DEEP_LINK_INTENT_URI,
                        launchIntent.toUri(Intent.URI_INTENT_SCHEME),
                    )
                    putExtra(
                        Settings.EXTRA_SETTINGS_EMBEDDED_DEEP_LINK_HIGHLIGHT_MENU_KEY,
                        PAGE_CONNECTED_DEVICES_KEY,
                    )
                }
            } else {
                launchIntent
            }
        }

    /** Resolves the Low Energy (LE) Audio sharing settings intent. */
    fun getAudioSharingIntent(): Intent =
        Intent(ACTION_AUDIO_SHARING).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val bundle = Bundle().apply { putBoolean(EXTRA_START_LE_AUDIO_SHARING, true) }
            putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, bundle)
        }

    companion object {
        private const val ACTION_AUDIO_SHARING =
            "com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS"
        private const val PAGE_CONNECTED_DEVICES_KEY = "top_level_connected_devices"
        private const val EXTRA_START_LE_AUDIO_SHARING = "START_LE_AUDIO_SHARING"
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
    }
}
