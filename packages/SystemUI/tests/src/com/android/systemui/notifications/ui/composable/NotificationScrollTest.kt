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

package com.android.systemui.notifications.ui.composable

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.snapshot.ObserveReadsRoot
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags.FLAG_SCROLL_SHADE_ON_BOTTOM_NOTIF_EXPAND
import com.android.systemui.SysuiTestCase
import com.android.systemui.jank.interactionJankMonitor
import com.android.systemui.scene.session.shared.SessionStorage
import com.android.systemui.scene.session.ui.composable.SaveableSession
import com.android.systemui.scene.session.ui.composable.Session
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackAppearanceInteractor
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.notificationsPlaceholderViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class NotificationScrollTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()
    private val kosmos = testKosmos()

    @Composable
    private fun shadeSession(): SaveableSession {
        return remember {
            object : SaveableSession, Session by Session(SessionStorage()) {
                @Composable
                override fun <T : Any> rememberSaveableSession(
                    vararg inputs: Any?,
                    saver: Saver<T, out Any>,
                    key: String?,
                    init: () -> T,
                ): T = rememberSession(key, inputs = inputs, init = init)
            }
        }
    }

    @Test
    @EnableFlags(FLAG_SCROLL_SHADE_ON_BOTTOM_NOTIF_EXPAND)
    fun syntheticScroll_emitsSameValueTwiceWithoutConflation() {
        val viewModel = kosmos.notificationsPlaceholderViewModelFactory.create(Scenes.Shade)
        val stackAppearanceInteractor = kosmos.notificationStackAppearanceInteractor
        val scrollState = ScrollState(initial = 0)

        val mockScrollView = mock(NotificationScrollView::class.java)
        val mockCallback = mock(SwipeToExpandCallback::class.java)
        whenever(mockScrollView.getExpandHelperCallback()).thenReturn(mockCallback)

        composeTestRule.setContent {
            PlatformTheme {
                TestContentScope {
                    ObserveReadsRoot {
                        ScrollingNotificationPanel(
                            tag = "Test",
                            shadeSession = shadeSession(),
                            stackScrollView = mockScrollView,
                            viewModel = viewModel,
                            jankMonitor = kosmos.interactionJankMonitor,
                            stackTopPadding = 0.dp,
                            stackBottomPadding = { 0.dp },
                            contentScrollState = scrollState,
                            isEmptySpaceClickable = false,
                            onEmptySpaceClick = {},
                            scrollableContent = {
                                Spacer(Modifier.size(width = 100.dp, height = 2000.dp))
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(scrollState.value).isEqualTo(0)

        // Emit a synthetic scroll delta of 50 pixels twice in a row
        composeTestRule.runOnUiThread {
            stackAppearanceInteractor.scrollSyntheticallyBy(50f)
            stackAppearanceInteractor.scrollSyntheticallyBy(50f)
        }
        composeTestRule.waitForIdle()

        // Verify that the Compose column scrolled by 100 pixels (50 + 50),
        // proving that consecutive identical deltas are not conflated!
        assertThat(scrollState.value).isEqualTo(100)
    }
}
