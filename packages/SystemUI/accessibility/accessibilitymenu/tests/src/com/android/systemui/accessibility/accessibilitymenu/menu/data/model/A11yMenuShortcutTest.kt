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

package com.android.systemui.accessibility.accessibilitymenu.menu.data.model

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.accessibility.accessibilitymenu.R
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut.ShortcutId
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class A11yMenuShortcutTest {

    @Test
    fun constructor_populatesFromShortcutId() {
        val shortcut = A11yMenuShortcut(ShortcutId.ID_POWER_VALUE)
        assertThat(shortcut.shortcutId).isEqualTo(ShortcutId.ID_POWER_VALUE)
        assertThat(shortcut.imageSrc).isEqualTo(R.drawable.ic_logo_a11y_power)
        assertThat(shortcut.imageColor).isEqualTo(R.color.power_color)
        assertThat(shortcut.imgContentDescription).isEqualTo(R.string.power_utterance)
        assertThat(shortcut.labelText).isEqualTo(R.string.power_label)
    }

    @Test
    fun equalsAndHashCode_sameShortcutId_areEqual() {
        val shortcut1 = A11yMenuShortcut(ShortcutId.ID_ASSISTANT_VALUE)
        val shortcut2 = A11yMenuShortcut(ShortcutId.ID_ASSISTANT_VALUE)
        assertThat(shortcut1).isEqualTo(shortcut2)
        assertThat(shortcut1.hashCode()).isEqualTo(shortcut2.hashCode())
    }

    @Test
    fun equalsAndHashCode_differentShortcutId_areNotEqual() {
        val shortcut1 = A11yMenuShortcut(ShortcutId.ID_ASSISTANT_VALUE)
        val shortcut2 = A11yMenuShortcut(ShortcutId.ID_POWER_VALUE)
        assertThat(shortcut1).isNotEqualTo(shortcut2)
    }

    @Test
    fun shortcutId_enumProperties_populatedCorrectly() {
        val shortcutId = ShortcutId.ID_SCREENSHOT_VALUE
        assertThat(shortcutId.stableId).isEqualTo(12)
        assertThat(shortcutId.imageSrc).isEqualTo(R.drawable.ic_logo_a11y_screenshot)
        assertThat(shortcutId.imageColor).isEqualTo(R.color.screenshot_color)
        assertThat(shortcutId.imgContentDescription).isEqualTo(R.string.screenshot_utterance)
        assertThat(shortcutId.labelText).isEqualTo(R.string.screenshot_label)
    }

    @Test
    fun allShortcutIds_haveUniqueStableIds() {
        val stableIds = ShortcutId.entries.map { it.stableId }
        assertThat(stableIds).containsNoDuplicates()
    }

    @Test
    fun allShortcutIds_haveValidResources() {
        for (shortcutId in ShortcutId.entries) {
            assertThat(shortcutId.imageSrc).isNotEqualTo(0)
            assertThat(shortcutId.imageColor).isNotEqualTo(0)
            assertThat(shortcutId.imgContentDescription).isNotEqualTo(0)
            assertThat(shortcutId.labelText).isNotEqualTo(0)
        }
    }
}
