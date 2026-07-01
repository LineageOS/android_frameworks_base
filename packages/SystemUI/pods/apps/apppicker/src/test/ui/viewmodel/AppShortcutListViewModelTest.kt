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
class AppShortcutListViewModelTest : SysuiTestCase() {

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
    fun resolvesShortcutsCorrectly() =
        kosmos.runTest {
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

            val factory = kosmos.appShortcutListViewModelFactory

            // 1. Test App1 (pkg1, class1)
            // Should get S1 and S2 (resolved to class1 because it was non-launcher)
            val vm1 = factory.create(ComponentName("pkg1", "class1"))
            vm1.activateIn(testScope)
            testScope.runCurrent()
            val app1 = vm1.app
            val shortcuts1 = vm1.shortcuts

            assertThat(app1?.label).isEqualTo("App1")
            assertThat(shortcuts1).hasSize(2)
            assertThat(shortcuts1?.map { it.shortcutId }).containsExactly("s1", "s2")

            // 2. Test App2 (pkg2, class2 - default for pkg2)
            // Should get S3 (resolved to class2 because it was null)
            val vm2 = factory.create(ComponentName("pkg2", "class2"))
            vm2.activateIn(testScope)
            testScope.runCurrent()
            val app2 = vm2.app
            val shortcuts2 = vm2.shortcuts

            assertThat(app2?.label).isEqualTo("App2")
            assertThat(shortcuts2).hasSize(1)
            assertThat(shortcuts2?.map { it.shortcutId }).containsExactly("s3")

            // 3. Test App3 (pkg2, class3)
            // Should get S4 (explicitly matched)
            val vm3 = factory.create(ComponentName("pkg2", "class3"))
            vm3.activateIn(testScope)
            testScope.runCurrent()
            val app3 = vm3.app
            val shortcuts3 = vm3.shortcuts

            assertThat(app3?.label).isEqualTo("App3")
            assertThat(shortcuts3).hasSize(1)
            assertThat(shortcuts3?.map { it.shortcutId }).containsExactly("s4")
        }
}
