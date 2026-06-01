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

package com.google.android.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestLintTask
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test

class TranslatablePathDataDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = TranslatablePathDataDetector()

    override fun getIssues(): List<Issue> = listOf(TranslatablePathDataDetector.ISSUE)

    override fun lint(): TestLintTask = super.lint().allowMissingSdk(true)

    @Test
    fun testTranslatablePathData_isFlagged() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expect(
                """
                res/drawable/vd_flashlight_off.xml:7: Error: The string resource path_flashlight_off is used as android:pathData but is translatable (strings are translatable by default). Please set translatable="false" on the string resource declaration to prevent pseudo-localization crashes. [TranslatablePathData]
                        android:pathData="@string/path_flashlight_off" />
                        ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """
            )
    }

    @Test
    fun testUntranslatablePathData_isClean() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="false">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testStaticPathData_isClean() {
        lint()
            .files(
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="M10 20L30 40" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testTranslatablePathDataWithPackagePrefix_isFlagged() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@com.example.app:string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expect(
                """
                res/drawable/vd_flashlight_off.xml:7: Error: The string resource path_flashlight_off is used as android:pathData but is translatable (strings are translatable by default). Please set translatable="false" on the string resource declaration to prevent pseudo-localization crashes. [TranslatablePathData]
                        android:pathData="@com.example.app:string/path_flashlight_off" />
                        ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """
            )
    }

    @Test
    fun testNonAndroidNamespacePathData_isClean() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        xmlns:custom="http://schemas.example.com/custom"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            custom:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testTranslatablePathData_explicitTrue_isFlagged() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="true">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expect(
                """
                res/drawable/vd_flashlight_off.xml:7: Error: The string resource path_flashlight_off is used as android:pathData but is translatable (strings are translatable by default). Please set translatable="false" on the string resource declaration to prevent pseudo-localization crashes. [TranslatablePathData]
                        android:pathData="@string/path_flashlight_off" />
                        ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """
            )
    }

    @Test
    fun testTranslatablePathData_explicitTrueUppercase_isFlagged() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="TRUE">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expect(
                """
                res/drawable/vd_flashlight_off.xml:7: Error: The string resource path_flashlight_off is used as android:pathData but is translatable (strings are translatable by default). Please set translatable="false" on the string resource declaration to prevent pseudo-localization crashes. [TranslatablePathData]
                        android:pathData="@string/path_flashlight_off" />
                        ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """
            )
    }

    @Test
    fun testUntranslatablePathData_explicitFalseUppercase_isClean() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="FALSE">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testUntranslatablePathData_explicitFalseWhitespace_isClean() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="  false  ">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testUntranslatablePathData_zero_isClean() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="0">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expectClean()
    }

    @Test
    fun testTranslatablePathData_one_isFlagged() {
        lint()
            .files(
                xml(
                    "res/values/strings.xml",
                    """
                    <resources>
                        <string name="path_flashlight_off" translatable="1">M10 20L30 40</string>
                    </resources>
                    """
                ).indented(),
                xml(
                    "res/drawable/vd_flashlight_off.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android"
                        android:width="24dp"
                        android:height="24dp"
                        android:viewportWidth="24"
                        android:viewportHeight="24">
                        <path
                            android:pathData="@string/path_flashlight_off" />
                    </vector>
                    """
                ).indented()
            )
            .run()
            .expect(
                """
                res/drawable/vd_flashlight_off.xml:7: Error: The string resource path_flashlight_off is used as android:pathData but is translatable (strings are translatable by default). Please set translatable="false" on the string resource declaration to prevent pseudo-localization crashes. [TranslatablePathData]
                        android:pathData="@string/path_flashlight_off" />
                        ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """
            )
    }
}
