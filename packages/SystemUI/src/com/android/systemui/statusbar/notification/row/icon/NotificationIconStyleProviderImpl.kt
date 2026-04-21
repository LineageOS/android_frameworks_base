/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row.icon

import android.annotation.WorkerThread
import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.service.notification.StatusBarNotification
import com.android.systemui.Dumpable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dump.DumpManager
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.withIncreasedIndent
import com.android.systemui.notifications.content.icon.NotificationIconStyleProvider
import com.android.systemui.statusbar.notification.collection.NotifCollectionCache
import com.android.systemui.util.time.SystemClock
import java.io.PrintWriter
import javax.inject.Inject

/**
 * Base implementation of [NotificationIconStyleProvider] that provides the implementation of
 * [shouldShowAppIcon]. This includes the logic which checks [Notification.EXTRA_PREFER_SMALL_ICON]
 * but not the logic which has to interact with a real package manager to check for an app icon.
 */
abstract class NotificationIconStyleProviderBase : NotificationIconStyleProvider {
    override fun shouldShowAppIcon(notification: StatusBarNotification, context: Context): Boolean {
        return !prefersSmallIcon(notification.notification) &&
            packageHasAppIcon(notification, context)
    }

    private fun prefersSmallIcon(notification: Notification): Boolean {
        return notification.extras.getBoolean(Notification.EXTRA_PREFER_SMALL_ICON)
    }

    abstract fun packageHasAppIcon(notification: StatusBarNotification, context: Context): Boolean
}

@SysUISingleton
class NotificationIconStyleProviderImpl
@Inject
constructor(dumpManager: DumpManager, systemClock: SystemClock) :
    NotificationIconStyleProviderBase(), Dumpable {
    init {
        dumpManager.registerNormalDumpable(TAG, this)
    }

    private val cache = NotifCollectionCache<Boolean>(systemClock = systemClock)

    override fun packageHasAppIcon(notification: StatusBarNotification, context: Context): Boolean {
        return cache.getOrFetch(notification.packageName) {
            val packageContext = notification.getPackageContext(context)
            !belongsToHeadlessSystemApp(packageContext)
        }
    }

    @WorkerThread
    private fun belongsToHeadlessSystemApp(context: Context): Boolean {
        val info = context.applicationInfo
        if (info != null) {
            if ((info.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                // It's not a system app at all.
                return false
            } else {
                // If there's no launch intent, it's probably a headless app. Check for both
                // direct-aware and -unaware intents; otherwise this will almost certainly fail
                // for notifications posted before unlocking.
                val packageLaunchIntent =
                    context.packageManager.getLaunchIntentForPackage(
                        info.packageName,
                        /* includeDirectBootUnaware= */ true,
                    )
                return packageLaunchIntent == null
            }
        } else {
            // If for some reason we don't have the app info, we don't know; best assume it's
            // not a system app.
            return false
        }
    }

    override fun purgeCache(wantedPackages: Collection<String>) {
        cache.purge(wantedPackages)
    }

    override fun dump(pwOrig: PrintWriter, args: Array<out String>) {
        val pw = pwOrig.asIndenting()
        pw.println("cache information:")
        pw.withIncreasedIndent { cache.dump(pw, args) }
    }

    companion object {
        const val TAG = "NotificationIconStyleProviderImpl"
    }
}
