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

package com.android.systemui.apps.data.repository

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.UserHandle
import android.util.Log
import androidx.annotation.WorkerThread
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserTracker
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@SysUISingleton
class UserVisibleAppsRepositoryImpl
@Inject
constructor(
    private val userTracker: UserTracker,
    @Background private val bgExecutor: Executor,
    @Background private val bgHandler: Handler,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val launcherApps: LauncherApps,
) : UserVisibleAppsRepository {

    override val userVisibleApps: Flow<List<UserVisibleAppModel>>
        get() = conflatedCallbackFlow {
            val packageChangeCallback: LauncherApps.Callback =
                object : LauncherApps.Callback() {
                    override fun onPackageAdded(packageName: String, userHandle: UserHandle) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_PACKAGE_ADDED,
                        )
                    }

                    override fun onPackageChanged(packageName: String, userHandle: UserHandle) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_PACKAGE_CHANGED,
                        )
                    }

                    override fun onPackageRemoved(packageName: String, userHandle: UserHandle) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_PACKAGE_REMOVED,
                        )
                    }

                    override fun onPackagesAvailable(
                        packages: Array<out String>,
                        userHandle: UserHandle,
                        replacing: Boolean,
                    ) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_PACKAGES_AVAILABLE,
                        )
                    }

                    override fun onPackagesUnavailable(
                        packages: Array<out String>,
                        userHandle: UserHandle,
                        replacing: Boolean,
                    ) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_PACKAGES_UNAVAILABLE,
                        )
                    }
                }

            val userChangeCallback =
                object : UserTracker.Callback {
                    override fun onUserChanged(newUser: Int, userContext: Context) {
                        trySendWithFailureLogging(
                            element = retrieveUserVisibleApps(),
                            loggingTag = TAG,
                            elementDescription = ON_USER_CHANGED,
                        )
                    }
                }

            userTracker.addCallback(userChangeCallback, bgExecutor)
            launcherApps.registerCallback(packageChangeCallback, bgHandler)

            trySendWithFailureLogging(
                element = retrieveUserVisibleApps(),
                loggingTag = TAG,
                elementDescription = INITIAL_VALUE,
            )

            awaitClose {
                userTracker.removeCallback(userChangeCallback)
                launcherApps.unregisterCallback(packageChangeCallback)
            }
        }

    @WorkerThread
    private fun retrieveUserVisibleApps(): List<UserVisibleAppModel> {
        return retrieveUserVisibleApps(userTracker.userHandle)
    }

    @WorkerThread
    override fun retrieveUserVisibleApps(userHandle: UserHandle): List<UserVisibleAppModel> {
        return launcherApps.getActivityList(/* packageName= */ null, userHandle).map {
            launcherActivityInfo ->
            UserVisibleAppModel(
                uid = launcherActivityInfo.applicationInfo.uid,
                packageName = launcherActivityInfo.applicationInfo.packageName,
                className = launcherActivityInfo.componentName.className,
                applicationIconRes = launcherActivityInfo.applicationInfo.iconRes,
                launcherActivityInfo = launcherActivityInfo,
            )
        }
    }

    override suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return withContext(bgDispatcher) {
            try {
                launcherActivityInfo.getIcon(0)
            } catch (e: Exception) {
                Log.d(
                    TAG,
                    "Failed to load app activity icon for ${launcherActivityInfo.componentName}",
                    e,
                )
                null
            }
        }
    }

    override suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence? {
        return withContext(bgDispatcher) {
            try {
                launcherActivityInfo.getLabel()
            } catch (e: Exception) {
                Log.d(TAG, "Failed to load label for ${launcherActivityInfo.componentName}", e)
                null
            }
        }
    }

    private companion object {
        const val TAG = "UserVisibleAppsRepository"
        const val ON_PACKAGE_ADDED = "onPackageAdded"
        const val ON_PACKAGE_CHANGED = "onPackageChanged"
        const val ON_PACKAGE_REMOVED = "onPackageRemoved"
        const val ON_PACKAGES_AVAILABLE = "onPackagesAvailable"
        const val ON_PACKAGES_UNAVAILABLE = "onPackagesUnavailable"
        const val ON_USER_CHANGED = "onUserChanged"
        const val INITIAL_VALUE = "InitialValue"
    }
}
