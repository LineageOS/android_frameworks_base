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

package com.android.systemui.apps.apppicker

import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.apps.data.repository.fakeUserVisibleAppsRepository
import com.android.systemui.apps.shared.model.AppShortcutModel as SharedAppShortcutModel
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppPickerViewModelTest : SysuiTestCase() {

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
    fun exposesSortedAppsWithShortcutFlags() =
        kosmos.runTest {
            val viewModel = kosmos.appPickerViewModel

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

            viewModel.activateIn(testScope)
            testScope.runCurrent()

            val appList = viewModel.appList

            // Verify sorting and shortcut flags
            assertThat(appList).hasSize(3)

            assertThat(appList[0].label).isEqualTo("AppA")
            assertThat(appList[0].componentName).isEqualTo(ComponentName("pkg1", "class1"))
            assertThat(appList[0].hasShortcuts).isTrue()

            assertThat(appList[1].label).isEqualTo("AppB")
            assertThat(appList[1].componentName).isEqualTo(ComponentName("pkg2", "class2"))
            assertThat(appList[1].hasShortcuts).isFalse()

            assertThat(appList[2].label).isEqualTo("AppC")
            assertThat(appList[2].componentName).isEqualTo(ComponentName("pkg2", "class3"))
            assertThat(appList[2].hasShortcuts).isTrue()
        }
}
