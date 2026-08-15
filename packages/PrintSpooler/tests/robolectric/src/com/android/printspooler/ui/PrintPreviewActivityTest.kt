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

package com.android.printspooler.ui

import android.content.Intent
import android.os.IBinder
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.print.PrintJobId
import android.print.PrintJobInfo
import android.print.PrintManager
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.printspooler.flags.Flags
import com.android.printspooler.model.PrintSpoolerProvider
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewActivityTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @get:Rule val composeTestRule = createEmptyComposeRule()

    @Before
    fun setUp() {
        val mockProvider = mock(PrintSpoolerProvider::class.java)
        PrintPreviewActivity.providerFactory = { _, _ -> mockProvider }
    }

    @After
    fun tearDown() {
        PrintPreviewActivity.providerFactory = { context, callback ->
            PrintSpoolerProvider(context, callback)
        }
    }

    @Test
    fun launchWithValidIntent_doesNotCrash() {
        val printJob =
            PrintJobInfo().apply {
                setLabel("Test Job")
                setId(PrintJobId("test_id"))
            }
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)
                .apply {
                    putExtra(PrintManager.EXTRA_PRINT_JOB, printJob)
                    putExtra(PrintManager.EXTRA_PRINT_DOCUMENT_ADAPTER, mock(IBinder::class.java))
                }

        ActivityScenario.launch<PrintPreviewActivity>(intent).use { scenario ->
            scenario.onActivity {
                // Activity successfully reached onActivity block
            }
        }
    }

    @Test
    fun launchWithoutPrintJobExtra_throwsException() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)

        var exceptionCaught = false
        try {
            ActivityScenario.launch<PrintPreviewActivity>(intent)
        } catch (e: Exception) {
            val rootCause = generateSequence<Throwable>(e) { it.cause }.last()
            if (rootCause is IllegalArgumentException) {
                exceptionCaught = true
            } else {
                throw e
            }
        }
        assertTrue(exceptionCaught, "Expected IllegalArgumentException to be thrown")
    }

    @Test
    fun launchWithoutDocumentAdapterExtra_throwsException() {
        val printJob =
            PrintJobInfo().apply {
                setLabel("Test Job")
                setId(PrintJobId("test_id"))
            }
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)
                .apply { putExtra(PrintManager.EXTRA_PRINT_JOB, printJob) }

        var exceptionCaught = false
        try {
            ActivityScenario.launch<PrintPreviewActivity>(intent)
        } catch (e: Exception) {
            val rootCause = generateSequence<Throwable>(e) { it.cause }.last()
            if (rootCause is IllegalArgumentException) {
                exceptionCaught = true
            } else {
                throw e
            }
        }
        assertTrue(exceptionCaught, "Expected IllegalArgumentException to be thrown")
    }

    @Test
    fun layout_compactWidth_rendersSingleColumn() {
        val printJob =
            PrintJobInfo().apply {
                setLabel("Test Job")
                setId(PrintJobId("test_id"))
            }
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)
                .apply {
                    putExtra(PrintManager.EXTRA_PRINT_JOB, printJob)
                    putExtra(PrintManager.EXTRA_PRINT_DOCUMENT_ADAPTER, mock(IBinder::class.java))
                }

        ActivityScenario.launch<PrintPreviewActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PrintPreviewScreen(
                        uiState = PrintUiState(title = "Test", pageCount = 1),
                        isWide = false,
                        onCancel = {},
                    )
                }
            }
            composeTestRule.onNodeWithTag("SingleColumnLayout").assertExists()
            composeTestRule.onNodeWithTag("DualColumnLayout").assertDoesNotExist()
        }
    }

    @Test
    fun layout_mediumOrExpandedWidth_rendersDualColumn() {
        val printJob =
            PrintJobInfo().apply {
                setLabel("Test Job")
                setId(PrintJobId("test_id"))
            }
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)
                .apply {
                    putExtra(PrintManager.EXTRA_PRINT_JOB, printJob)
                    putExtra(PrintManager.EXTRA_PRINT_DOCUMENT_ADAPTER, mock(IBinder::class.java))
                }

        ActivityScenario.launch<PrintPreviewActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PrintPreviewScreen(
                        uiState = PrintUiState(title = "Test", pageCount = 1),
                        isWide = true,
                        onCancel = {},
                    )
                }
            }
            composeTestRule.onNodeWithTag("DualColumnLayout").assertExists()
            composeTestRule.onNodeWithTag("SingleColumnLayout").assertDoesNotExist()
        }
    }
}
