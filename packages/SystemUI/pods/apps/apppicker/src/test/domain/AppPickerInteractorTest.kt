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

package com.android.systemui.apps.apppicker.domain

import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.apps.apppicker.appPickerInteractor
import com.android.systemui.apps.apppicker.fakeAppShortcutsRepository
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.apps.data.repository.fakeUserVisibleAppsRepository
import com.android.systemui.apps.shared.model.AppShortcutModel as SharedAppShortcutModel
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppPickerInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private val fakeAppsRepository = kosmos.fakeUserVisibleAppsRepository
    private val fakeShortcutsRepository = kosmos.fakeAppShortcutsRepository

    @Mock private lateinit var mockDrawable: Drawable

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
    }

    @Test
    fun processedDataExposesSortedAppsWithShortcutFlags() =
        kosmos.runTest {
            val interactor = kosmos.appPickerInteractor

            // Set up apps: AppB (pkg2, class2), AppA (pkg1, class1), AppC (pkg2, class3)
            // They should be sorted by label: AppA, AppB, AppC
            fakeAppsRepository.appsByUserId.value =
                mapOf(
                    0 to
                        listOf(
                            UserVisibleAppModel(0, "pkg2", "class2", "AppB", 0, mockDrawable),
                            UserVisibleAppModel(0, "pkg1", "class1", "AppA", 0, mockDrawable),
                            UserVisibleAppModel(0, "pkg2", "class3", "AppC", 0, mockDrawable),
                        )
                )

            // Set up shortcuts:
            // Shortcut for AppA (targets class1)
            // Shortcut for AppC (targets class3)
            // AppB has no shortcuts
            fakeShortcutsRepository.shortcuts.value =
                listOf(
                    SharedAppShortcutModel(
                        "pkg1",
                        "class1",
                        "shortcut1",
                        "Shortcut 1",
                        mockDrawable,
                    ),
                    SharedAppShortcutModel(
                        "pkg2",
                        "class3",
                        "shortcut3",
                        "Shortcut 3",
                        mockDrawable,
                    ),
                )

            val processedData by testScope.collectLastValue(interactor.processedData)
            testScope.runCurrent()

            val sortedApps = processedData!!.sortedApps
            assertThat(sortedApps).hasSize(3)

            assertThat(sortedApps[0].label).isEqualTo("AppA")
            assertThat(sortedApps[0].componentName).isEqualTo(ComponentName("pkg1", "class1"))
            assertThat(sortedApps[0].hasShortcuts).isTrue()

            assertThat(sortedApps[1].label).isEqualTo("AppB")
            assertThat(sortedApps[1].componentName).isEqualTo(ComponentName("pkg2", "class2"))
            assertThat(sortedApps[1].hasShortcuts).isFalse()

            assertThat(sortedApps[2].label).isEqualTo("AppC")
            assertThat(sortedApps[2].componentName).isEqualTo(ComponentName("pkg2", "class3"))
            assertThat(sortedApps[2].hasShortcuts).isTrue()
        }

    @Test
    fun processedDataResolvesShortcutsCorrectly() =
        kosmos.runTest {
            val interactor = kosmos.appPickerInteractor

            // Set up apps:
            // App1: pkg1, class1 (launcher)
            // App2: pkg2, class2 (launcher, default)
            // App3: pkg2, class3 (launcher)
            fakeAppsRepository.appsByUserId.value =
                mapOf(
                    0 to
                        listOf(
                            UserVisibleAppModel(0, "pkg1", "class1", "App1", 0, mockDrawable),
                            UserVisibleAppModel(0, "pkg2", "class2", "App2", 0, mockDrawable),
                            UserVisibleAppModel(0, "pkg2", "class3", "App3", 0, mockDrawable),
                        )
                )

            // Set up shortcuts:
            // S1: pkg1, class1 (matches App1)
            // S2: pkg1, class_non_launcher (should default to App1)
            // S3: pkg2, null (should default to App2)
            // S4: pkg2, class3 (matches App3)
            fakeShortcutsRepository.shortcuts.value =
                listOf(
                    SharedAppShortcutModel("pkg1", "class1", "s1", "Shortcut 1", mockDrawable),
                    SharedAppShortcutModel(
                        "pkg1",
                        "class_non_launcher",
                        "s2",
                        "Shortcut 2",
                        mockDrawable,
                    ),
                    SharedAppShortcutModel("pkg2", null, "s3", "Shortcut 3", mockDrawable),
                    SharedAppShortcutModel("pkg2", "class3", "s4", "Shortcut 4", mockDrawable),
                )

            val processedData by testScope.collectLastValue(interactor.processedData)
            testScope.runCurrent()

            val shortcutsMap = processedData!!.shortcuts

            // 1. Test App1 (pkg1, class1)
            val shortcuts1 = shortcutsMap[ComponentName("pkg1", "class1")]
            assertThat(shortcuts1).hasSize(2)
            assertThat(shortcuts1?.map { it.shortcutId }).containsExactly("s1", "s2")

            // 2. Test App2 (pkg2, class2 - default for pkg2)
            val shortcuts2 = shortcutsMap[ComponentName("pkg2", "class2")]
            assertThat(shortcuts2).hasSize(1)
            assertThat(shortcuts2?.map { it.shortcutId }).containsExactly("s3")

            // 3. Test App3 (pkg2, class3)
            val shortcuts3 = shortcutsMap[ComponentName("pkg2", "class3")]
            assertThat(shortcuts3).hasSize(1)
            assertThat(shortcuts3?.map { it.shortcutId }).containsExactly("s4")
        }
}
