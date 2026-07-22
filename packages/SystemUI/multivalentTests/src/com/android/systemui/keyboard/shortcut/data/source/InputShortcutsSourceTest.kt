/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyboard.shortcut.data.source

import android.content.res.mainResources
import android.hardware.input.KeyGlyphMap
import android.hardware.input.fakeInputManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.KeyEvent.KEYCODE_BRIGHTNESS_DOWN
import android.view.KeyEvent.KEYCODE_BRIGHTNESS_UP
import android.view.KeyEvent.KEYCODE_CONTEXTUAL_INSERT
import android.view.KeyEvent.KEYCODE_EMOJI_PICKER
import android.view.KeyEvent.META_FUNCTION_ON
import android.view.KeyEvent.META_META_ON
import android.view.KeyboardShortcutGroup
import android.view.WindowManager.KeyboardShortcutsReceiver
import android.view.mockWindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.hardware.input.Flags.FLAG_KEYBOARD_BACKLIGHT_SHORTCUTS
import com.android.systemui.Flags.FLAG_SHORTCUT_HELPER_KEY_GLYPH
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testScope
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.any
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class InputShortcutsSourceTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private val mockWindowManager = kosmos.mockWindowManager
    private val inputManager = kosmos.fakeInputManager.inputManager
    private val source = InputShortcutsSource(kosmos.mainResources, mockWindowManager, inputManager)

    private var wmImeShortcutGroups: List<KeyboardShortcutGroup>? = null

    @Before
    fun setUp() {
        kosmos.fakeInputManager.addPhysicalKeyboard(TEST_DEVICE_ID)
        kosmos.fakeInputManager.setSupportedKeys(TEST_DEVICE_ID, listOf(KEYCODE_CONTEXTUAL_INSERT))
        whenever(mockWindowManager.requestImeKeyboardShortcuts(any(), any())).thenAnswer {
            val receiver = it.arguments[0] as KeyboardShortcutsReceiver
            receiver.onKeyboardShortcutsReceived(wmImeShortcutGroups)
        }
    }

    @Test
    fun shortcutGroups_wmReturnsNullList_returnsSingleGroup() =
        testScope.runTest {
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(1)
        }

    @Test
    fun shortcutGroups_wmReturnsEmptyList_returnsSingleGroup() =
        testScope.runTest {
            wmImeShortcutGroups = emptyList()

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(1)
        }

    @Test
    fun shortcutGroups_wmReturnsGroups_returnsWmGroupsPlusOne() =
        testScope.runTest {
            wmImeShortcutGroups =
                listOf(
                    KeyboardShortcutGroup("wm ime group 1"),
                    KeyboardShortcutGroup("wm ime group 2"),
                    KeyboardShortcutGroup("wm ime group 3"),
                )

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(4)
        }

    @Test
    @EnableFlags(FLAG_SHORTCUT_HELPER_KEY_GLYPH)
    fun shortcutGroups_flagEnabled_inputManagerReturnsKeyGlyph_returnsEmojiShortcut() =
        testScope.runTest {
            val mockKeyGlyph = mock(KeyGlyphMap::class.java)
            whenever(mockKeyGlyph.functionRowKeys).thenReturn(intArrayOf(KEYCODE_EMOJI_PICKER))
            whenever(inputManager.getKeyGlyphMap(TEST_DEVICE_ID)).thenReturn(mockKeyGlyph)
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            val keyCodes = groups[0].items.map { it.keycode }
            assertThat(keyCodes).contains(KEYCODE_EMOJI_PICKER)
        }

    @Test
    @DisableFlags(FLAG_SHORTCUT_HELPER_KEY_GLYPH)
    fun shortcutGroups_flagDisabled_inputManagerReturnsKeyGlyph_returnsNoEmojiShortcut() =
        testScope.runTest {
            val mockKeyGlyph = mock(KeyGlyphMap::class.java)
            whenever(mockKeyGlyph.functionRowKeys).thenReturn(intArrayOf(KEYCODE_EMOJI_PICKER))
            whenever(inputManager.getKeyGlyphMap(TEST_DEVICE_ID)).thenReturn(mockKeyGlyph)
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            val keyCodes = groups[0].items.map { it.keycode }
            assertThat(keyCodes).doesNotContain(KEYCODE_EMOJI_PICKER)
        }

    @Test
    @EnableFlags(FLAG_KEYBOARD_BACKLIGHT_SHORTCUTS)
    fun shortcutGroups_flagEnabled_containsKeyboardBacklightShortcutsAtStart() =
        testScope.runTest {
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(1)
            assertThat(groups[0].label.toString())
                .isEqualTo(context.getString(R.string.shortcut_helper_category_input))

            val shortcuts = groups[0].items.map { c -> Triple(c.label, c.modifiers, c.keycode) }

            val keyboardBacklightShortcuts =
                listOf(
                    Triple(
                        context.getString(R.string.group_input_make_keyboard_brighter),
                        META_META_ON,
                        KEYCODE_BRIGHTNESS_UP,
                    ),
                    Triple(
                        context.getString(R.string.group_input_dim_keyboard),
                        META_META_ON,
                        KEYCODE_BRIGHTNESS_DOWN,
                    ),
                )

            assertThat(shortcuts.take(2))
                .containsExactlyElementsIn(keyboardBacklightShortcuts)
                .inOrder()
        }

    @Test
    @DisableFlags(FLAG_KEYBOARD_BACKLIGHT_SHORTCUTS)
    fun shortcutGroups_flagDisabled_doesNotContainKeyboardBacklightShortcuts() =
        testScope.runTest {
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(1)
            assertThat(groups[0].label.toString())
                .isEqualTo(context.getString(R.string.shortcut_helper_category_input))

            val shortcuts = groups[0].items.map { c -> Triple(c.label, c.modifiers, c.keycode) }

            val keyboardBacklightShortcuts =
                listOf(
                    Triple(
                        context.getString(R.string.group_input_make_keyboard_brighter),
                        META_META_ON,
                        KEYCODE_BRIGHTNESS_UP,
                    ),
                    Triple(
                        context.getString(R.string.group_input_dim_keyboard),
                        META_META_ON,
                        KEYCODE_BRIGHTNESS_DOWN,
                    ),
                )

            assertThat(shortcuts).doesNotContain(keyboardBacklightShortcuts[0])
            assertThat(shortcuts).doesNotContain(keyboardBacklightShortcuts[1])
        }

    @Test
    @DisableFlags(FLAG_SHORTCUT_HELPER_KEY_GLYPH)
    fun shortcutGroups_doesNotContainCapsLockShortcutByDefault() =
        testScope.runTest {
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            assertThat(groups).hasSize(1)
            assertThat(groups[0].label.toString())
                .isEqualTo(context.getString(R.string.shortcut_helper_category_input))

            val shortcutLabels = groups[0].items.map { it.label.toString() }

            assertThat(shortcutLabels)
                .doesNotContain(context.getString(R.string.input_toggle_caps_lock))
        }

    @Test
    @EnableFlags(FLAG_SHORTCUT_HELPER_KEY_GLYPH)
    fun shortcutGroups_flagEnabled_quickInsertPresent_returnsQuickInsertCapsLockShortcut() =
        testScope.runTest {
            val deviceIdWithQuickInsert = 5678
            kosmos.fakeInputManager.addPhysicalKeyboard(deviceIdWithQuickInsert)
            kosmos.fakeInputManager.setSupportedKeys(
                deviceIdWithQuickInsert,
                listOf(KEYCODE_CONTEXTUAL_INSERT),
            )
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(deviceIdWithQuickInsert)

            val shortcuts = groups[0].items.map { c -> Triple(c.label, c.modifiers, c.keycode) }

            val capsLockShortcut =
                Triple(
                    context.getString(R.string.input_toggle_caps_lock),
                    META_FUNCTION_ON,
                    KEYCODE_CONTEXTUAL_INSERT,
                )

            assertThat(shortcuts).contains(capsLockShortcut)
        }

    @Test
    @EnableFlags(FLAG_SHORTCUT_HELPER_KEY_GLYPH)
    fun shortcutGroups_flagEnabled_quickInsertNotPresent_doesNotReturnCapsLockShortcut() =
        testScope.runTest {
            kosmos.fakeInputManager.removeKeysFromKeyboard(
                TEST_DEVICE_ID,
                KEYCODE_CONTEXTUAL_INSERT,
            )
            wmImeShortcutGroups = null

            val groups = source.shortcutGroups(TEST_DEVICE_ID)

            val shortcutLabels = groups[0].items.map { it.label.toString() }

            assertThat(shortcutLabels)
                .doesNotContain(context.getString(R.string.input_toggle_caps_lock))
        }

    companion object {
        private const val TEST_DEVICE_ID = 1234
    }
}
