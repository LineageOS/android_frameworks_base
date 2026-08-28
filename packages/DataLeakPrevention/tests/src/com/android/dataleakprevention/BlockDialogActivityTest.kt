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

package com.android.dataleakprevention

import android.app.dataleakprevention.flags.Flags
import android.content.Intent
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_ADMIN_MESSAGE as EXTRA_ADMIN_MESSAGE
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT as EXTRA_MAIN_CONTENT
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_TITLE as EXTRA_TITLE
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [BlockDialogActivity]. */
@RunWith(AndroidJUnit4::class)
@HiltAndroidTest
class BlockDialogActivityTest {

    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1) val setFlagsRule = SetFlagsRule()

    @get:Rule(order = 2) val composeTestRule = createEmptyComposeRule()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    fun onCreate_activityLaunches() {
        ActivityScenario.launch(BlockDialogActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity)
                assertFalse(activity.isFinishing)
            }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    fun onCreate_withExtras_populatesViewsAndHandlesVisibility() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), BlockDialogActivity::class.java)
                .apply {
                    putExtra(EXTRA_TITLE, "Test Blocked Title")
                    putExtra(EXTRA_MAIN_CONTENT, "Test Explanation of the block")
                    putExtra(EXTRA_ADMIN_MESSAGE, "Test Admin custom message")
                }
        ActivityScenario.launch<BlockDialogActivity>(intent).use { scenario ->
            scenario.onActivity { activity -> assertNotNull(activity) }
            composeTestRule.onNodeWithText("Test Blocked Title").assertIsDisplayed()
            composeTestRule.onNodeWithText("Test Explanation of the block").assertIsDisplayed()
            composeTestRule.onNodeWithText("Message from your admin").assertIsDisplayed()
            composeTestRule.onNodeWithText("Test Admin custom message").assertIsDisplayed()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    fun onCreate_noAdminMessage_hidesAdminSection() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), BlockDialogActivity::class.java)
                .apply {
                    putExtra(EXTRA_TITLE, "Test Blocked Title")
                    putExtra(EXTRA_MAIN_CONTENT, "Test Explanation of the block")
                    // No EXTRA_ADMIN_MESSAGE
                }
        ActivityScenario.launch<BlockDialogActivity>(intent).use { scenario ->
            scenario.onActivity { activity -> assertNotNull(activity) }
            composeTestRule.onNodeWithText("Message from your admin").assertDoesNotExist()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    fun onClick_gotItButton_finishesActivity() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), BlockDialogActivity::class.java)
        ActivityScenario.launch<BlockDialogActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity)
                assertFalse(activity.isFinishing)
            }
            composeTestRule.onNodeWithText("Got it").performClick()
            composeTestRule.waitForIdle()
            scenario.onActivity { activity -> assertTrue(activity.isFinishing) }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    fun onNewIntent_updatesUIWithNewExtras() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), BlockDialogActivity::class.java)
                .apply {
                    putExtra(EXTRA_TITLE, "First Blocked Title")
                    putExtra(EXTRA_MAIN_CONTENT, "First Explanation of the block")
                }
        ActivityScenario.launch<BlockDialogActivity>(intent).use { scenario ->
            // Check first state is displayed properly
            composeTestRule.onNodeWithText("First Blocked Title").assertIsDisplayed()
            composeTestRule.onNodeWithText("First Explanation of the block").assertIsDisplayed()

            // Construct new intent to simulate onNewIntent invocation
            val newIntent =
                Intent(ApplicationProvider.getApplicationContext(), BlockDialogActivity::class.java)
                    .apply {
                        putExtra(EXTRA_TITLE, "Second Blocked Title")
                        putExtra(EXTRA_MAIN_CONTENT, "Second Explanation of the block")
                        putExtra(EXTRA_ADMIN_MESSAGE, "Second Admin custom message")
                    }

            // Deliver the new intent to the active scenario's activity instance
            scenario.onActivity { activity -> activity.onNewIntent(newIntent) }
            composeTestRule.waitForIdle()

            // Verify that the UI recomposed with the new extras!
            composeTestRule.onNodeWithText("Second Blocked Title").assertIsDisplayed()
            composeTestRule.onNodeWithText("Second Explanation of the block").assertIsDisplayed()
            composeTestRule.onNodeWithText("Message from your admin").assertIsDisplayed()
            composeTestRule.onNodeWithText("Second Admin custom message").assertIsDisplayed()
        }
    }
}
