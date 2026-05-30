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

import android.content.Context
import android.graphics.drawable.Icon
import android.os.UserHandle
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.media.dialog.data.model.NotificationIcons
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/** Repository for [CommonNotifCollection] interaction logic. */
class MediaNotificationRepository
@Inject
constructor(
    @Application private val context: Context,
    private val notifCollection: CommonNotifCollection,
    @Main private val mainDispatcher: CoroutineDispatcher,
) {
    /**
     * Gets a [Flow] of [NotificationIcons] for a given package name. Emits the current icons
     * immediately upon collection, and then emits updates whenever the notification is added,
     * updated, or removed. All interactions with [CommonNotifCollection] are performed on the Main
     * thread (handled internally via [mainDispatcher]).
     */
    fun getNotificationIconsFlow(
        packageName: String?,
        userHandle: UserHandle,
    ): Flow<NotificationIcons> =
        callbackFlow {
                if (packageName.isNullOrEmpty()) {
                    trySend(NotificationIcons(null, null))
                    close()
                    return@callbackFlow
                }

                fun sendCurrentIcons() {
                    val mediaEntry =
                        notifCollection.allNotifs.firstOrNull { entry ->
                            entry.sbn.packageName == packageName &&
                                entry.sbn.user == userHandle &&
                                entry.sbn.notification.isMediaNotification
                        }

                    val notification = mediaEntry?.sbn?.notification
                    val smallIcon: Icon? = notification?.getSmallIcon()
                    val largeIcon: Icon? = notification?.getLargeIcon()
                    trySend(NotificationIcons(smallIcon, largeIcon))
                }

                // Emit initial state immediately
                sendCurrentIcons()

                val listener =
                    object : NotifCollectionListener {
                        override fun onEntryAdded(entry: NotificationEntry) {
                            if (
                                entry.sbn.packageName == packageName &&
                                    entry.sbn.user == userHandle &&
                                    entry.sbn.notification.isMediaNotification
                            ) {
                                sendCurrentIcons()
                            }
                        }

                        override fun onEntryUpdated(entry: NotificationEntry) {
                            if (
                                entry.sbn.packageName == packageName &&
                                    entry.sbn.user == userHandle &&
                                    entry.sbn.notification.isMediaNotification
                            ) {
                                sendCurrentIcons()
                            }
                        }

                        override fun onEntryRemoved(entry: NotificationEntry, reason: Int) {
                            if (
                                entry.sbn.packageName == packageName && entry.sbn.user == userHandle
                            ) {
                                sendCurrentIcons()
                            }
                        }
                    }

                notifCollection.addCollectionListener(listener)

                awaitClose { notifCollection.removeCollectionListener(listener) }
            }
            // NotifCollection APIs must be called on the main thread.
            .flowOn(mainDispatcher)
}
