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

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.statusbar.notification.collection.NotifCollection.REASON_UNKNOWN
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.atLeastOnce
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaNotificationRepositoryTest : SysuiTestCase() {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packageName = "com.test.pkg"

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope
    private val notifCollection = mock<CommonNotifCollection>()

    @Before
    fun setUp() {
        kosmos.testCase = this
    }

    @Test
    fun getNotificationIconsFlow_emitsInitialCollection() =
        testScope.runTest {
            setupMockNotification(packageName)
            val repository = createRepository()

            val icons by
                collectLastValue(repository.getNotificationIconsFlow(packageName, UserHandle.of(0)))
            runCurrent()

            assertThat(icons).isNotNull()
            assertThat(icons?.smallIcon).isNull()
            assertThat(icons?.largeIcon).isNull()
        }

    @Test
    fun getNotificationIconsFlow_nullPackageName_emitsEmptyAndCloses() =
        testScope.runTest {
            val repository = createRepository()

            val flow = repository.getNotificationIconsFlow(packageName = null, UserHandle.of(0))
            val firstEmission = flow.first()

            assertThat(firstEmission.smallIcon).isNull()
            assertThat(firstEmission.largeIcon).isNull()
        }

    @Test
    fun getNotificationIconsFlow_notificationAdded_emitsUpdates() =
        testScope.runTest {
            val listenerCaptor = argumentCaptor<NotifCollectionListener>()
            setupMockNotification(packageName = "other")
            val repository = createRepository()
            val notificationIcons by
                collectLastValue(repository.getNotificationIconsFlow(packageName, UserHandle.of(0)))
            runCurrent()
            verify(notifCollection).addCollectionListener(listenerCaptor.capture())
            val listener = listenerCaptor.firstValue
            val updatedMockIcon = mock<Icon>()
            val notifWithNewIcon = mockNotificationWithIcon(updatedMockIcon)
            val sbnMock = mockSbn(packageName, notifWithNewIcon)
            val entry = mock<NotificationEntry> { on { sbn } doReturn sbnMock }
            notifCollection.stub { on { allNotifs } doReturn listOf(entry) }

            listener.onEntryAdded(entry)
            runCurrent()

            assertThat(notificationIcons).isNotNull()
            assertThat(notificationIcons?.smallIcon).isEqualTo(updatedMockIcon)
        }

    @Test
    fun getNotificationIconsFlow_notificationUpdated_emitsUpdates() =
        testScope.runTest {
            val listenerCaptor = argumentCaptor<NotifCollectionListener>()
            setupMockNotification(packageName = "other")
            val repository = createRepository()
            val notificationIcons by
                collectLastValue(repository.getNotificationIconsFlow(packageName, UserHandle.of(0)))
            runCurrent()
            verify(notifCollection).addCollectionListener(listenerCaptor.capture())
            val listener = listenerCaptor.firstValue
            val updatedMockIcon = mock<Icon>()
            val notifWithNewIcon = mockNotificationWithIcon(updatedMockIcon)
            val sbnMock = mockSbn(packageName, notifWithNewIcon)
            val entry = mock<NotificationEntry> { on { sbn } doReturn sbnMock }
            notifCollection.stub { on { allNotifs } doReturn listOf(entry) }

            listener.onEntryUpdated(entry)
            runCurrent()

            assertThat(notificationIcons).isNotNull()
            assertThat(notificationIcons?.smallIcon).isEqualTo(updatedMockIcon)
        }

    @Test
    fun getNotificationIconsFlow_cancelingCollection_unregistersListener() =
        testScope.runTest {
            val listenerCaptor = argumentCaptor<NotifCollectionListener>()
            setupMockNotification(packageName)
            val repository = createRepository()
            val collectJob = launch {
                repository.getNotificationIconsFlow(packageName, UserHandle.of(0)).collect {}
            }
            runCurrent()
            verify(notifCollection).addCollectionListener(listenerCaptor.capture())
            val listener = listenerCaptor.firstValue

            collectJob.cancel()
            runCurrent()

            verify(notifCollection, atLeastOnce()).removeCollectionListener(listener)
        }

    @Test
    fun getNotificationIconsFlow_crossUserPackageActive_filtersByCorrectUserHandle() =
        testScope.runTest {
            val listenerCaptor = argumentCaptor<NotifCollectionListener>()
            val repository = createRepository()
            val user0 = UserHandle.of(0)
            val user1 = UserHandle.of(1)

            val mockIconUser0 = mock<Icon>()
            val mockIconUser1 = mock<Icon>()
            val notifUser0 = mockNotificationWithIcon(mockIconUser0)
            val notifUser1 = mockNotificationWithIcon(mockIconUser1)

            val sbnUser1 = mockSbn(packageName, notifUser1, user1)
            val entryUser1 = mock<NotificationEntry> { on { sbn } doReturn sbnUser1 }
            val sbnUser0 = mockSbn(packageName, notifUser0, user0)
            val entryUser0 = mock<NotificationEntry> { on { sbn } doReturn sbnUser0 }

            notifCollection.stub { on { allNotifs } doReturn listOf(entryUser1, entryUser0) }

            val notificationIcons by
                collectLastValue(repository.getNotificationIconsFlow(packageName, user0))
            runCurrent()

            assertThat(notificationIcons?.smallIcon).isEqualTo(mockIconUser0)

            verify(notifCollection).addCollectionListener(listenerCaptor.capture())
            val listener = listenerCaptor.firstValue

            listener.onEntryAdded(entryUser1)
            runCurrent()

            assertThat(notificationIcons).isNotNull()
            assertThat(notificationIcons?.smallIcon).isEqualTo(mockIconUser0)
            assertThat(notificationIcons?.smallIcon).isNotEqualTo(mockIconUser1)
        }

    @Test
    fun getNotificationIconsFlow_notificationRemoved_NoFallback_emitsNullIcons() =
        testScope.runTest {
            val listenerCaptor = argumentCaptor<NotifCollectionListener>()
            setupMockNotification(packageName = "other")
            val repository = createRepository()
            val notificationIcons by
                collectLastValue(repository.getNotificationIconsFlow(packageName, UserHandle.of(0)))
            runCurrent()
            verify(notifCollection).addCollectionListener(listenerCaptor.capture())
            val listener = listenerCaptor.firstValue
            val sbnMock = mockSbn(packageName, mockNotification())
            val entry = mock<NotificationEntry> { on { sbn } doReturn sbnMock }

            notifCollection.stub { on { allNotifs } doReturn emptyList() }

            listener.onEntryRemoved(entry, REASON_UNKNOWN)
            runCurrent()

            assertThat(notificationIcons).isNotNull()
            assertThat(notificationIcons?.smallIcon).isNull()
            assertThat(notificationIcons?.largeIcon).isNull()
        }

    private fun createRepository(): MediaNotificationRepository {
        return MediaNotificationRepository(
            context = context,
            notifCollection = notifCollection,
            mainDispatcher = testDispatcher,
        )
    }

    private fun setupMockNotification(packageName: String) {
        val notification = mockNotification()
        val sbn = mockSbn(packageName, notification)
        val entry = mockEntry(sbn)

        notifCollection.stub { on { allNotifs } doReturn listOf(entry) }
    }

    private fun mockNotificationWithIcon(icon: Icon): Notification {
        val notification = mock<Notification>()
        notification.stub {
            on { getSmallIcon() } doReturn icon
            on { isMediaNotification } doReturn true
        }
        return notification
    }

    private fun mockNotification(): Notification {
        val builder = android.app.Notification.Builder(context, "xml").setContentTitle("Title")
        return builder.build()
    }

    private fun mockSbn(
        packageName: String,
        notification: Notification,
        userHandle: UserHandle = UserHandle.of(0),
    ): StatusBarNotification {
        return mock {
            on { getNotification() } doReturn notification
            on { getPackageName() } doReturn packageName
            on { getUser() } doReturn userHandle
        }
    }

    private fun mockEntry(sbn: StatusBarNotification): NotificationEntry {
        return mock { on { getSbn() } doReturn sbn }
    }
}
