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

package com.android.systemui.qs.tiles.dialog

import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.internal.app.MediaRouteChooserContentManager
import com.android.internal.app.MediaRouteControllerContentManager
import com.android.systemui.SysuiTestCase
import com.android.systemui.qs.tiles.impl.mediaroute.mediaRouteChooserContentManager
import com.android.systemui.qs.tiles.impl.mediaroute.mediaRouteControllerContentManager
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class CastDetailsContentTest : SysuiTestCase() {
    @get:Rule val composeRule = createComposeRule()
    private val kosmos = testKosmos()
    private val chooserContentManager: MediaRouteChooserContentManager =
        kosmos.mediaRouteChooserContentManager
    private val controllerContentManager: MediaRouteControllerContentManager =
        kosmos.mediaRouteControllerContentManager
    private val viewModel: CastDetailsViewModel =
        mock<CastDetailsViewModel> {
            on { createChooserContentManager() } doReturn chooserContentManager
            on { createControllerContentManager() } doReturn controllerContentManager
        }

    @Test
    fun shouldShowChooserDialogTrue_showChooserUI() {
        viewModel.stub { on { shouldShowChooserDialog() } doReturn true }

        val contentReady = CompletableDeferred<Unit>()
        composeRule.setContent {
            LookaheadScope {
                CastDetailsContent(viewModel, onContentReady = { contentReady.complete(Unit) })
            }
        }
        while (!contentReady.isCompleted) {
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag(CastDetailsViewModel.CHOOSER_VIEW_TEST_TAG).assertExists()
        composeRule
            .onNodeWithTag(CastDetailsViewModel.CONTROLLER_VIEW_TEST_TAG)
            .assertDoesNotExist()
        composeRule.onNodeWithText("Disconnect").assertDoesNotExist()

        verify(chooserContentManager).bindViews(any())
        verify(chooserContentManager).onAttachedToWindow()
    }

    @Test
    fun shouldShowChooserDialogFalse_showControllerUI() {
        viewModel.stub { on { shouldShowChooserDialog() } doReturn false }

        val contentReady = CompletableDeferred<Unit>()
        composeRule.setContent {
            LookaheadScope {
                CastDetailsContent(viewModel, onContentReady = { contentReady.complete(Unit) })
            }
        }
        while (!contentReady.isCompleted) {
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag(CastDetailsViewModel.CONTROLLER_VIEW_TEST_TAG).assertExists()
        composeRule.onNodeWithText("Disconnect").assertExists()
        composeRule.onNodeWithTag(CastDetailsViewModel.CHOOSER_VIEW_TEST_TAG).assertDoesNotExist()

        verify(controllerContentManager).bindViews(any())
        verify(controllerContentManager).onAttachedToWindow()
    }

    @Test
    fun clickOnDisconnectButton_shouldCallDisconnect() {
        viewModel.stub { on { shouldShowChooserDialog() } doReturn false }

        composeRule.setContent { CastControllerDisconnectButton(controllerContentManager) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Disconnect").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        verify(controllerContentManager).onDisconnectButtonClick()
    }

    @Test
    fun customizeView_multipleItems_configuresFocusAndBackgrounds() {
        viewModel.stub { on { shouldShowChooserDialog() } doReturn true }
        var boundListView: ListView? = null
        val testAdapter = createTestAdapter(itemCount = 3)
        chooserContentManager.stub {
            on { bindViews(any()) } doAnswer
                { invocation ->
                    val container = invocation.getArgument<View>(0)
                    val listView = container.findViewById<ListView>(R.id.media_route_list)
                    listView.adapter = testAdapter
                    boundListView = listView
                    null
                }
        }

        val contentReady = CompletableDeferred<Unit>()
        composeRule.setContent {
            LookaheadScope {
                CastDetailsContent(viewModel, onContentReady = { contentReady.complete(Unit) })
            }
        }
        while (!contentReady.isCompleted) {
            composeRule.waitForIdle()
        }

        val listView = boundListView!!
        assertThat(listView.itemsCanFocus).isTrue()
        assertThat(listView.childCount).isEqualTo(3)

        for (i in 0 until listView.childCount) {
            val child = listView.getChildAt(i) as LinearLayout
            assertThat(child.isFocusable).isTrue()
            assertThat(child.defaultFocusHighlightEnabled).isFalse()
            assertThat(child.background).isNull()

            val entry = child.getChildAt(0) as LinearLayout
            assertThat(entry.background).isNotNull()
        }
    }

    @Test
    fun clickOnChildItem_forwardsToPerformItemClick() {
        viewModel.stub { on { shouldShowChooserDialog() } doReturn true }
        var boundListView: ListView? = null
        val testAdapter = createTestAdapter(itemCount = 2)
        val mockItemClickListener = mock<AdapterView.OnItemClickListener>()
        chooserContentManager.stub {
            on { bindViews(any()) } doAnswer
                { invocation ->
                    val container = invocation.getArgument<View>(0)
                    val listView = container.findViewById<ListView>(R.id.media_route_list)
                    listView.adapter = testAdapter
                    listView.onItemClickListener = mockItemClickListener
                    boundListView = listView
                    null
                }
        }

        val contentReady = CompletableDeferred<Unit>()
        composeRule.setContent {
            LookaheadScope {
                CastDetailsContent(viewModel, onContentReady = { contentReady.complete(Unit) })
            }
        }
        while (!contentReady.isCompleted) {
            composeRule.waitForIdle()
        }

        val listView = boundListView!!
        val child = listView.getChildAt(0) as LinearLayout
        composeRule.runOnUiThread { child.performClick() }
        composeRule.waitForIdle()

        verify(mockItemClickListener).onItemClick(eq(listView), eq(child), eq(0), eq(0L))
    }

    private fun createTestAdapter(itemCount: Int): BaseAdapter {
        return object : BaseAdapter() {
            override fun getCount(): Int = itemCount

            override fun getItem(position: Int): Any = "Device $position"

            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val root =
                    LinearLayout(parent.context).apply {
                        val entry =
                            LinearLayout(parent.context).apply {
                                addView(TextView(parent.context).apply { id = R.id.text1 })
                                addView(TextView(parent.context).apply { id = R.id.text2 })
                            }
                        addView(entry)
                    }
                return root
            }
        }
    }
}
