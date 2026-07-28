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
package com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut.ShortcutId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [ShortcutRepositoryImpl]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class ShortcutRepositoryTest {

    private lateinit var repository: ShortcutRepository

    @Before
    fun setUp() {
        repository = ShortcutRepositoryImpl()
    }

    @Test
    fun getShortcuts_returnsUnifiedList() = runTest {
        val shortcuts = repository.getShortcuts().first()

        val expectedIds =
            listOf(
                ShortcutId.ID_ASSISTANT_VALUE,
                ShortcutId.ID_A11YSETTING_VALUE,
                ShortcutId.ID_POWER_VALUE,
                ShortcutId.ID_RECENT_VALUE,
                ShortcutId.ID_VOLUME_DOWN_VALUE,
                ShortcutId.ID_VOLUME_UP_VALUE,
                ShortcutId.ID_BRIGHTNESS_DOWN_VALUE,
                ShortcutId.ID_BRIGHTNESS_UP_VALUE,
                ShortcutId.ID_LOCKSCREEN_VALUE,
                ShortcutId.ID_QUICKSETTING_VALUE,
                ShortcutId.ID_NOTIFICATION_VALUE,
                ShortcutId.ID_SCREENSHOT_VALUE,
            )
        assertThat(shortcuts.map { it.shortcutId }).containsExactlyElementsIn(expectedIds).inOrder()
    }
}
