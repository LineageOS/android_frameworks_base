/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.util

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** A JUnit Rule that captures Compose screenshots when a test fails. */
class ScreenshotOnFailureRule(private val composeRule: ComposeContentTestRule) : TestWatcher() {
    override fun starting(description: Description?) {
        super.starting(description)
        val testName = description?.displayName ?: return
        val currentCount = testIterations.getOrDefault(testName, 0)
        testIterations[testName] = currentCount + 1
    }

    override fun failed(e: Throwable?, description: Description?) {
        Log.d(TAG, "Test failed. Capturing Compose screenshot...")
        try {
            val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()

            // TODO(b/500893983): Reuse logic from ArtifactSaver.java.
            // This logic is currently mirrored to ensure Compose screenshots follow the
            // same naming convention and storage location as standard UIAutomator artifacts.
            val prefix = "OnFailure"
            val ext = "png"
            val testName = description?.displayName ?: ""
            val iteration = testIterations.getOrDefault(testName, 1)

            val fileName =
                "TestScreenshot-$prefix-${getClassAndMethodName(description)}-it$iteration.$ext"
            val imgFile = artifactFile(fileName)

            if (imgFile.exists()) {
                imgFile.delete()
            }

            BufferedOutputStream(FileOutputStream(imgFile)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 75, out)
                out.flush()
            }
            Log.d(TAG, "Successfully saved Compose screenshot to: ${imgFile.absolutePath}")
        } catch (captureException: Exception) {
            Log.e(TAG, "Failed to capture Compose screenshot.", captureException)
        }
    }

    private fun artifactFile(fileName: String): File {
        return File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, fileName)
    }

    private fun getClassAndMethodName(description: Description?): String {
        val methodName = description?.methodName ?: "EntireClassExecution"
        val testClass = description?.testClass
        val className = testClass?.simpleName ?: "SUITE"
        return "$className.$methodName"
    }

    companion object {
        private const val TAG = "ComposeScreenshotRule"
        private val testIterations = ConcurrentHashMap<String, Int>()
    }
}
