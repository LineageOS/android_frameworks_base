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

package com.android.systemui.statusbar.notification

import android.graphics.drawable.AnimatedImageDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableLooper.RunWithLooper
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.ConversationLayout
import com.android.internal.widget.MessagingGroup
import com.android.internal.widget.MessagingImageMessage
import com.android.internal.widget.MessagingLayout
import com.android.internal.widget.MessagingLinearLayout
import com.android.systemui.Flags.FLAG_VISUAL_STABILITY_USE_STACK_EXPANSION_FLOW
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceUntilIdle
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.statusbar.fakeStatusBarStateController
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.collection.notifcollection.commonNotifCollection
import com.android.systemui.statusbar.notification.headsup.AlertModel
import com.android.systemui.statusbar.notification.headsup.OnHeadsUpChangedListener
import com.android.systemui.statusbar.notification.headsup.headsUpManager
import com.android.systemui.statusbar.notification.headsup.mockHeadsUpManager
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.NotificationContentView
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.withArgCaptor
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@RunWithLooper(setAsMainLooper = true)
class AnimatedImageNotificationManagerTest : SysuiTestCase() {

    @JvmField @Rule val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos()
    private val Kosmos.underTest by Kosmos.Fixture { animatedImageNotificationManager }

    @Before
    fun setUp() {
        with(kosmos) {
            headsUpManager = mockHeadsUpManager
            statusBarStateController = fakeStatusBarStateController
            underTest.bind()
        }
    }

    @Test
    @EnableFlags(FLAG_VISUAL_STABILITY_USE_STACK_EXPANSION_FLOW)
    fun bind_startsAnimationsOnVisibleStack_stopsOnInvisibleStack() = kosmos.runTest {
        enableSingleShade()
        val animatedDrawable: AnimatedImageDrawable = mock()
        val (entry, _) = createRowAndEntry(animatedDrawable)
        whenever(commonNotifCollection.allNotifs).thenReturn(listOf(entry))

        // When stack visibility changes to visible
        setSceneTransition(Idle(Scenes.Shade))
        advanceUntilIdle()
        verify(animatedDrawable).start()

        // When stack visibility changes to invisible
        setSceneTransition(Idle(Scenes.Gone))
        advanceUntilIdle()
        verify(animatedDrawable).stop()

        // When stack visibility changes to visible (Lockscreen)
        setSceneTransition(Idle(Scenes.Lockscreen))
        advanceUntilIdle()
        verify(animatedDrawable, times(2)).start()

        // When stack visibility changes to invisible (Gone)
        setSceneTransition(Idle(Scenes.Gone))
        advanceUntilIdle()
        verify(animatedDrawable, times(2)).stop()
    }

    @Test
    @EnableFlags(FLAG_VISUAL_STABILITY_USE_STACK_EXPANSION_FLOW)
    fun bind_startsAnimationsOnVisibleStack_stopsOnInvisibleStack_messagingLayout() =
        kosmos.runTest {
            enableSingleShade()
            val animatedDrawable: AnimatedImageDrawable = mock()
            val (entry, _) = createRowAndEntry(animatedDrawable, useConversationLayout = false)
            whenever(commonNotifCollection.allNotifs).thenReturn(listOf(entry))

            // When stack visibility changes to visible
            setSceneTransition(Idle(Scenes.Shade))
            advanceUntilIdle()
            verify(animatedDrawable).start()

            // When stack visibility changes to invisible
            setSceneTransition(Idle(Scenes.Gone))
            advanceUntilIdle()
            verify(animatedDrawable).stop()
        }

    @Test
    @EnableFlags(FLAG_VISUAL_STABILITY_USE_STACK_EXPANSION_FLOW)
    fun bind_ignoresStatusBarStateShadeExpansionChanges() {
        val animatedDrawable: AnimatedImageDrawable = mock()
        val (entry, _) = createRowAndEntry(animatedDrawable)
        whenever(kosmos.commonNotifCollection.allNotifs).thenReturn(listOf(entry))

        // Triggering expanded changed should do nothing when the flag is enabled
        kosmos.fakeStatusBarStateController.fakeShadeExpansionFullyChanged(true)
        verify(animatedDrawable, never()).start()
    }

    @Test
    fun bind_startsAnimationsOnHeadsUpNotification() {
        val headsUpListener =
            withArgCaptor<OnHeadsUpChangedListener> {
                verify(kosmos.mockHeadsUpManager).addListener(capture())
            }

        val animatedDrawable: AnimatedImageDrawable = mock()
        val (entry, row) = createRowAndEntry(animatedDrawable)
        whenever(row.isHeadsUp).thenReturn(true)
        val alertModel: AlertModel = mock()
        whenever(alertModel.entry).thenReturn(entry)

        headsUpListener.onHeadsUpStateChanged(alertModel, true)
        verify(animatedDrawable).start()
    }

    @Test
    @DisableFlags(FLAG_VISUAL_STABILITY_USE_STACK_EXPANSION_FLOW)
    fun bind_legacyFlow_updatesOnStatusBarExpansion() {
        val animatedDrawable: AnimatedImageDrawable = mock()
        val (entry, _) = createRowAndEntry(animatedDrawable)
        whenever(kosmos.commonNotifCollection.allNotifs).thenReturn(listOf(entry))

        // When status bar expanded changes to true
        kosmos.fakeStatusBarStateController.fakeShadeExpansionFullyChanged(true)
        verify(animatedDrawable).start()

        // When status bar expanded changes to false
        kosmos.fakeStatusBarStateController.fakeShadeExpansionFullyChanged(false)
        verify(animatedDrawable).stop()
    }

    private fun createRowAndEntry(
        animatedDrawable: AnimatedImageDrawable,
        useConversationLayout: Boolean = true,
    ): Pair<NotificationEntry, ExpandableNotificationRow> {
        val row: ExpandableNotificationRow = mock()
        val contentView: NotificationContentView = mock()
        whenever(row.layouts).thenReturn(arrayOf(contentView))

        val messagingGroup: MessagingGroup = mock()
        val layout: View =
            if (useConversationLayout) {
                mock<ConversationLayout>().also {
                    whenever(it.messagingGroups).thenReturn(arrayListOf(messagingGroup))
                }
            } else {
                mock<MessagingLayout>().also {
                    whenever(it.messagingGroups).thenReturn(arrayListOf(messagingGroup))
                }
            }
        whenever(contentView.allViews).thenReturn(arrayOf(layout))

        val messageContainer: MessagingLinearLayout = mock()
        whenever(messagingGroup.messageContainer).thenReturn(messageContainer)

        val imageMessage: MessagingImageMessage = mock()
        whenever(messageContainer.childCount).thenReturn(1)
        whenever(messageContainer.getChildAt(0)).thenReturn(imageMessage)

        whenever(imageMessage.drawable).thenReturn(animatedDrawable)

        val entry = kosmos.buildNotificationEntry().apply { setRow(row) }
        return Pair(entry, row)
    }
}
