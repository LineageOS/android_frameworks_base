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

package com.android.systemui.qs.panels.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.UserInfo
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.BRIGHTNESS
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.MEDIA
import com.android.systemui.qs.panels.shared.model.QsShadeComponent.TILES_GRID
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.settings.userFileManager
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.user.data.repository.userRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
internal class QSPreferencesRepositoryForShadeComponentsTest(private val preferenceKey: String) :
    SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest: QSPreferencesRepository by Kosmos.Fixture {
        qsPreferencesRepository
    }

    @DisableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun shadeComponents_flagDisabled_isEmptyFlow() = kosmos.runTest {
        val latest by collectLastValue(shadeComponentsUnderTest())
        assertThat(latest).isNull()
    }

    @DisableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun shadeComponents_flagDisabled_willNotWrite() = kosmos.runTest {
        writeQsShadeComponents(QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID))

        val latest by collectLastValue(shadeComponentsUnderTest())
        assertThat(latest).isNull()
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun shadeComponents_desktopStatusBarEnabled_isEmptyFlow() = kosmos.runTest {
        enableUsingDesktopStatusBar()

        val latest by collectLastValue(shadeComponentsUnderTest())
        assertThat(latest).isNull()
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun shadeComponents_desktopStatusBarEnabled_willNotWrite() = kosmos.runTest {
        enableUsingDesktopStatusBar()

        writeQsShadeComponents(QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID))

        val latest by collectLastValue(shadeComponentsUnderTest())
        assertThat(latest).isNull()
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun invalidShadeComponents_singleItem_throwsException() = kosmos.runTest {
        assertThrows(IllegalArgumentException::class.java) {
            writeQsShadeComponents(QsShadeComponentOrdering(MEDIA))
        }
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun invalidShadeComponents_rightSizeWithRepeatedItem_throwsException() = kosmos.runTest {
        assertThrows(IllegalArgumentException::class.java) {
            writeQsShadeComponents(QsShadeComponentOrdering(MEDIA, BRIGHTNESS, MEDIA))
        }
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun invalidShadeComponents_allItemsWithRepeatedItem_throwsException() = kosmos.runTest {
        assertThrows(IllegalArgumentException::class.java) {
            writeQsShadeComponents(QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID, MEDIA))
        }
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun shadeComponents_updatesFromSharedPreferences() = kosmos.runTest {
        val latest by collectLastValue(shadeComponentsUnderTest())
        assertThat(latest).isEqualTo(defaultShadeComponents())

        val newComponents = QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID)
        setShadeComponentsInSharedPreferences(preferenceKey, newComponents)
        assertThat(latest).isEqualTo(newComponents)
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun writeQsShadeComponents_savesToSharedPreferences() = kosmos.runTest {
        val newComponents = QsShadeComponentOrdering(MEDIA, BRIGHTNESS, TILES_GRID)
        writeQsShadeComponents(newComponents)
        assertThat(getShadeComponentsFromSharedPreferences(preferenceKey)).isEqualTo(newComponents)
    }

    @EnableFlags(QsLayoutMode.FLAG_NAME)
    @Test
    fun qsShadeComponents_updatesFromUserChange() = kosmos.runTest {
        fakeUserRepository.setUserInfos(USERS)
        val latest by collectLastValue(shadeComponentsUnderTest())

        fakeUserRepository.setSelectedUserInfo(PRIMARY_USER)
        val newComponents = QsShadeComponentOrdering(TILES_GRID, MEDIA, BRIGHTNESS)
        setShadeComponentsInSharedPreferences(preferenceKey, newComponents)

        fakeUserRepository.setSelectedUserInfo(ANOTHER_USER)
        val otherComponents = QsShadeComponentOrdering(BRIGHTNESS, MEDIA, TILES_GRID)
        setShadeComponentsInSharedPreferences(preferenceKey, otherComponents)

        fakeUserRepository.setSelectedUserInfo(PRIMARY_USER)
        assertThat(latest).isEqualTo(newComponents)
    }

    private fun Kosmos.shadeComponentsUnderTest(): Flow<QsShadeComponentOrdering> {
        return when (preferenceKey) {
            SINGLE_SHADE_COMPONENTS_KEY -> underTest.qsSingleShadeComponents
            DUAL_SHADE_COMPONENTS_KEY -> underTest.qsDualShadeComponents
            else -> {
                throw IllegalStateException("Unrecognized preference key '$preferenceKey'")
            }
        }
    }

    private fun Kosmos.defaultShadeComponents(): QsShadeComponentOrdering {
        return when (preferenceKey) {
            SINGLE_SHADE_COMPONENTS_KEY ->
                defaultQsShadeComponentsRepository.defaultSingleShadeComponents
            DUAL_SHADE_COMPONENTS_KEY ->
                defaultQsShadeComponentsRepository.defaultDualShadeComponents
            else -> {
                throw IllegalStateException("Unrecognized preference key '$preferenceKey'")
            }
        }
    }

    private fun Kosmos.writeQsShadeComponents(components: QsShadeComponentOrdering) {
        when (preferenceKey) {
            SINGLE_SHADE_COMPONENTS_KEY -> underTest.writeQsSingleShadeComponents(components)
            DUAL_SHADE_COMPONENTS_KEY -> underTest.writeQsDualShadeComponents(components)
            else -> {
                throw IllegalStateException("Unrecognized preference key '$preferenceKey'")
            }
        }
    }

    private fun Kosmos.getSharedPreferences(): SharedPreferences {
        return userFileManager.getSharedPreferences(
            QSPreferencesRepository.FILE_NAME,
            Context.MODE_PRIVATE,
            userRepository.getSelectedUserInfo().id,
        )
    }

    private fun Kosmos.setShadeComponentsInSharedPreferences(
        key: String,
        components: QsShadeComponentOrdering,
    ) {
        getSharedPreferences()
            .edit()
            .putString(key, components.elements.joinToString(",") { it.name })
            .apply()
    }

    private fun Kosmos.getShadeComponentsFromSharedPreferences(
        key: String
    ): QsShadeComponentOrdering {
        val str = getSharedPreferences().getString(key, null) ?: return defaultShadeComponents()
        return QsShadeComponentOrdering(str.split(",").map { QsShadeComponent.valueOf(it) })
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun data(): List<String> = listOf(SINGLE_SHADE_COMPONENTS_KEY, DUAL_SHADE_COMPONENTS_KEY)

        private const val SINGLE_SHADE_COMPONENTS_KEY = "single_shade_components"
        private const val DUAL_SHADE_COMPONENTS_KEY = "dual_shade_components"

        private const val PRIMARY_USER_ID = 0
        private val PRIMARY_USER = UserInfo(PRIMARY_USER_ID, "user 0", UserInfo.FLAG_MAIN)
        private const val ANOTHER_USER_ID = 1
        private val ANOTHER_USER = UserInfo(ANOTHER_USER_ID, "user 1", UserInfo.FLAG_FULL)
        private val USERS = listOf(PRIMARY_USER, ANOTHER_USER)
    }
}
