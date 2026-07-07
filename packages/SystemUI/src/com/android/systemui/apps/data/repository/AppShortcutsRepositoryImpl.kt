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
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.UserHandle
import android.util.Log
import com.android.systemui.apps.shared.model.AppShortcutModel
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserTracker
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.UNLIMITED
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SysUISingleton
class AppShortcutsRepositoryImpl
@Inject
constructor(
    private val userTracker: UserTracker,
    @param:Background private val bgExecutor: Executor,
    @param:Background private val bgDispatcher: CoroutineDispatcher,
    @param:Background private val bgHandler: Handler,
    private val launcherApps: LauncherApps,
) : AppShortcutsRepository {
    override val appShortcuts: Flow<List<AppShortcutModel>>
        get() = conflatedCallbackFlow {
            // Use a channel to synchronize updates between package changes & user changes
            val eventChannel = Channel<Event>(UNLIMITED)
            var currentUser = userTracker.userHandle
            var currentShortcuts = retrieveAppShortcuts(currentUser)

            launch {
                for (event in eventChannel) {
                    Log.d(TAG, "Processing event: $event")
                    if (event !is Event.UserChanged && currentUser != event.userHandle) continue
                    when (event) {
                        is Event.FetchAndUpdate -> {
                            val newPackageShortcuts =
                                retrieveAppShortcuts(event.userHandle, event.packageName)

                            currentShortcuts =
                                currentShortcuts.filter { it.packageName != event.packageName } +
                                    newPackageShortcuts
                            trySendWithFailureLogging(currentShortcuts, TAG, event.reason)
                        }
                        is Event.RemovePackages -> {
                            currentShortcuts =
                                currentShortcuts.filterNot {
                                    event.packageNames.contains(it.packageName)
                                }
                            trySendWithFailureLogging(currentShortcuts, TAG, event.reason)
                        }
                        is Event.UpdateShortcuts -> {
                            currentShortcuts =
                                currentShortcuts.filter { it.packageName != event.packageName } +
                                    event.shortcuts
                            trySendWithFailureLogging(currentShortcuts, TAG, event.reason)
                        }

                        is Event.UserChanged -> {
                            currentUser = event.userHandle
                            currentShortcuts = retrieveAppShortcuts(currentUser)
                            trySendWithFailureLogging(currentShortcuts, TAG, event.reason)
                        }
                    }
                }
            }

            val packageChangeCallback: LauncherApps.Callback =
                object : LauncherApps.Callback() {
                    override fun onPackageAdded(packageName: String, userHandle: UserHandle) {
                        if (userTracker.userHandle != userHandle) return
                        eventChannel.trySend(
                            Event.FetchAndUpdate(packageName, userHandle, ON_PACKAGE_ADDED)
                        )
                    }

                    override fun onPackageChanged(packageName: String, userHandle: UserHandle) {
                        if (userTracker.userHandle != userHandle) return
                        eventChannel.trySend(
                            Event.FetchAndUpdate(packageName, userHandle, ON_PACKAGE_CHANGED)
                        )
                    }

                    override fun onPackagesAvailable(
                        packageNames: Array<out String?>,
                        user: UserHandle,
                        replacing: Boolean,
                    ) {
                        if (userTracker.userHandle != user) return
                        for (packageName in packageNames) {
                            if (packageName != null) {
                                eventChannel.trySend(
                                    Event.FetchAndUpdate(packageName, user, ON_PACKAGES_AVAILABLE)
                                )
                            }
                        }
                    }

                    override fun onPackagesUnavailable(
                        packageNames: Array<out String?>,
                        user: UserHandle,
                        replacing: Boolean,
                    ) {
                        if (userTracker.userHandle != user) return
                        val nonNullPackages = packageNames.filterNotNull()
                        eventChannel.trySend(
                            Event.RemovePackages(nonNullPackages, user, ON_PACKAGES_UNAVAILABLE)
                        )
                    }

                    override fun onPackageRemoved(packageName: String, userHandle: UserHandle) {
                        if (userTracker.userHandle != userHandle) return
                        eventChannel.trySend(
                            Event.RemovePackages(
                                listOf(packageName),
                                userHandle,
                                ON_PACKAGE_REMOVED,
                            )
                        )
                    }

                    override fun onShortcutsChanged(
                        packageName: String,
                        shortcuts: List<ShortcutInfo>,
                        user: UserHandle,
                    ) {
                        if (userTracker.userHandle != user) return
                        val models = shortcuts.toAppShortcutModelList()
                        eventChannel.trySend(
                            Event.UpdateShortcuts(packageName, models, user, ON_SHORTCUTS_CHANGED)
                        )
                    }
                }

            val userChangeCallback =
                object : UserTracker.Callback {
                    override fun onUserChanged(newUser: Int, userContext: Context) {
                        eventChannel.trySend(Event.UserChanged(UserHandle.of(newUser)))
                    }
                }

            userTracker.addCallback(userChangeCallback, bgExecutor)
            launcherApps.registerCallback(packageChangeCallback, bgHandler)

            trySendWithFailureLogging(
                element = currentShortcuts,
                loggingTag = TAG,
                elementDescription = INITIAL_VALUE,
            )

            awaitClose {
                userTracker.removeCallback(userChangeCallback)
                launcherApps.unregisterCallback(packageChangeCallback)
                eventChannel.close()
            }
        }

    private suspend fun retrieveAppShortcuts(
        userHandle: UserHandle,
        packageName: String? = null,
    ): List<AppShortcutModel> {
        return withContext(bgDispatcher) {
            launcherApps
                .getShortcuts(
                    LauncherApps.ShortcutQuery().apply {
                        setQueryFlags(
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                        )
                        setPackage(packageName)
                    },
                    userHandle,
                )
                ?.toAppShortcutModelList() ?: emptyList()
        }
    }

    override suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return withContext(bgDispatcher) {
            try {
                launcherApps.getShortcutIconDrawable(shortcutInfo, 0)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load shortcut icon", e)
                null
            }
        }
    }

    private fun List<ShortcutInfo>.toAppShortcutModelList(): List<AppShortcutModel> {
        return this.map { shortcutInfo ->
            AppShortcutModel(
                packageName = shortcutInfo.`package`,
                className = (shortcutInfo.activity ?: shortcutInfo.intent?.component)?.className,
                shortcutId = shortcutInfo.id,
                label = shortcutInfo.label,
                shortcutInfo = shortcutInfo,
            )
        }
    }

    sealed interface Event {
        val userHandle: UserHandle
        val reason: String

        data class UserChanged(
            override val userHandle: UserHandle,
            override val reason: String = ON_USER_CHANGED,
        ) : Event

        data class FetchAndUpdate(
            val packageName: String,
            override val userHandle: UserHandle,
            override val reason: String,
        ) : Event

        data class RemovePackages(
            val packageNames: List<String>,
            override val userHandle: UserHandle,
            override val reason: String,
        ) : Event

        data class UpdateShortcuts(
            val packageName: String,
            val shortcuts: List<AppShortcutModel>,
            override val userHandle: UserHandle,
            override val reason: String,
        ) : Event
    }

    private companion object {
        private const val TAG = "AppShortcutsRepository"
        private const val ON_PACKAGE_ADDED = "onPackageAdded"
        private const val ON_PACKAGE_CHANGED = "onPackageChanged"
        private const val ON_PACKAGE_REMOVED = "onPackageRemoved"
        private const val ON_PACKAGES_AVAILABLE = "onPackagesAvailable"
        private const val ON_PACKAGES_UNAVAILABLE = "onPackagesUnavailable"
        private const val ON_USER_CHANGED = "onUserChanged"
        private const val ON_SHORTCUTS_CHANGED = "onShortcutsChanged"
        private const val INITIAL_VALUE = "InitialValue"
    }
}
