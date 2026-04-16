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
package com.android.wm.shell.windowdecor.common

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityManager.TaskDescription
import android.content.res.Configuration
import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import android.graphics.Color
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.startingsurface.StartingSurface
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Tests for [ThemeUtils].
 *
 * Build/Install/Run: `atest WMShellUnitTests:ThemeUtilsTest`
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class ThemeUtilsTest : ShellTestCase() {

    private val configuration = Configuration().apply { uiMode = UI_MODE_NIGHT_YES }
    private val startingSurface = mock<StartingSurface>()

    private lateinit var decorThemeUtil: DecorThemeUtil
    private lateinit var decorThemeUtilNoStartingSurface: DecorThemeUtil

    @Before
    fun setUp() {
        decorThemeUtil = DecorThemeUtil.Factory(Optional.of(startingSurface)).create(mContext)
        decorThemeUtilNoStartingSurface = DecorThemeUtil.Factory(Optional.empty()).create(mContext)
        mContext.getOrCreateTestableResources().overrideConfiguration(configuration)
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION)
    fun getAppTheme_darkTaskBackground_returnsDarkTheme() {
        val taskInfo = createTaskWithBgColor(COLOR_DARK)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isDark()).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION)
    fun getAppTheme_lightTaskBackground_returnsLightTheme() {
        val taskInfo = createTaskWithBgColor(COLOR_LIGHT)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isLight()).isTrue()
    }

    @Test
    @DisableFlags(
        Flags.FLAG_APPHEADER_LAUNCH_COLOR_BUGFIX,
        Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION,
    )
    fun getAppTheme_transparentTaskBg_returnsSystemTheme() {
        val taskInfo = createTaskWithBgColor(Color.TRANSPARENT)

        setSystemTheme(isDark = true)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isDark()).isTrue()

        setSystemTheme(isDark = false)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isLight()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION)
    fun getAppTheme_darkTaskTopOpaqueBackground_returnsDarkTheme() {
        val taskInfo = createTaskWithTopOpaqueBgColor(COLOR_DARK)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isDark()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION)
    fun getAppTheme_lightTaskTopOpaqueBackground_returnsLightTheme() {
        val taskInfo = createTaskWithTopOpaqueBgColor(COLOR_LIGHT)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isLight()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_TOP_OPAQUE_BACKGROUND_COLOR_FOR_CAPTION)
    fun getAppTheme_transparentTaskTopOpaqueBg_returnsSystemTheme() {
        val taskInfo = createTaskWithTopOpaqueBgColor(Color.TRANSPARENT)

        setSystemTheme(isDark = true)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isDark()).isTrue()

        setSystemTheme(isDark = false)
        assertThat(decorThemeUtil.getAppTheme(taskInfo).isLight()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_APPHEADER_LAUNCH_COLOR_BUGFIX)
    fun getAppTheme_transparentTaskBg_flagEnabled_returnsStartingSurfaceTheme() {
        setSystemTheme(isDark = true)
        whenever(startingSurface.getBackgroundColor(any())).thenReturn(COLOR_LIGHT)
        val taskInfo = createTaskWithBgColor(Color.TRANSPARENT)

        assertThat(decorThemeUtil.getAppTheme(taskInfo).isLight()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_APPHEADER_LAUNCH_COLOR_BUGFIX)
    fun getAppTheme_transparentTaskBg_startingSurfaceNull_returnsSystemTheme() {
        setSystemTheme(isDark = true)
        val taskInfo = createTaskWithBgColor(Color.TRANSPARENT)
        assertThat(decorThemeUtilNoStartingSurface.getAppTheme(taskInfo).isDark()).isTrue()
    }

    private fun setSystemTheme(isDark: Boolean) {
        configuration.uiMode = if (isDark) UI_MODE_NIGHT_YES else UI_MODE_NIGHT_NO
    }

    private fun createTaskWithBgColor(bgColor: Int): RunningTaskInfo =
        TestRunningTaskInfoBuilder("TestTask")
            .setTaskDescriptionBuilder(TaskDescription.Builder().setBackgroundColor(bgColor))
            .build()

    private fun createTaskWithTopOpaqueBgColor(topOpaqueBgColor: Int): RunningTaskInfo {
        val task =
            TestRunningTaskInfoBuilder("TestTask")
                .setTaskDescriptionBuilder(TaskDescription.Builder())
                .build()
        task.taskDescription?.topOpaqueBackgroundColor = topOpaqueBgColor
        return task
    }

    companion object {
        private const val COLOR_LIGHT = Color.WHITE
        private const val COLOR_DARK = Color.BLACK
    }
}
