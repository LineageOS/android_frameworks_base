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
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.print.PrintJobInfo
import android.print.PrintManager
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

@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewActivityTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Before
    fun setUp() {
        val mockProvider = org.mockito.Mockito.mock(PrintSpoolerProvider::class.java)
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
        val printJob = org.mockito.Mockito.mock(PrintJobInfo::class.java)
        org.mockito.Mockito.`when`(printJob.label).thenReturn("Test Job")
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), PrintPreviewActivity::class.java)
                .apply { putExtra(PrintManager.EXTRA_PRINT_JOB, printJob) }

        ActivityScenario.launch<PrintPreviewActivity>(intent).use { scenario ->
            scenario.onActivity {
                // Activity successfully reached onActivity block
            }
        }
    }

    @Test
    fun launchWithNullIntent_throwsException() {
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
}
