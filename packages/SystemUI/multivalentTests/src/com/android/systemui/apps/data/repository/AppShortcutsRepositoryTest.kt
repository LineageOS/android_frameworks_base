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

package com.android.systemui.apps.data.repository

import android.content.pm.UserInfo
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.apps.shared.model.AppShortcutModel
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.keyboard.shortcut.fakeLauncherApps
import com.android.systemui.keyboard.shortcut.fakes.buildShortcutInfo
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.settings.fakeUserTracker
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@ExperimentalCoroutinesApi
@RunWith(AndroidJUnit4::class)
class AppShortcutsRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val fakeLauncherApps = kosmos.fakeLauncherApps
    private val fakeUserTracker = kosmos.fakeUserTracker

    private lateinit var underTest: AppShortcutsRepository

    @Before
    fun setUp() {
        underTest = kosmos.appShortcutsRepository
    }

    @Test
    fun appShortcutsInitialValueReturnsEmptyList() = runTest {
        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()
        assertThat(shortcuts).isEmpty()
    }

    @Test
    fun appShortcutsRetrievesAllShortcuts() = runTest {
        val user = fakeUserTracker.userHandle
        val shortcut1 = buildShortcutInfo("pkg1", "id1", "label1")
        val shortcut2 = buildShortcutInfo("pkg2", "id2", "label2")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut1))
        fakeLauncherApps.populateShortcutsForPackage("pkg2", user, listOf(shortcut2))

        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut1,
                ),
                AppShortcutModel(
                    packageName = "pkg2",
                    className = null,
                    shortcutId = "id2",
                    label = "label2",
                    shortcutInfo = shortcut2,
                ),
            )
    }

    @Test
    fun appShortcutsUpdatesAfterShortcutChange() = runTest {
        val user = fakeUserTracker.userHandle
        val shortcut1 = buildShortcutInfo("pkg1", "id1", "label1")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut1))

        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut1,
                )
            )

        // Trigger change
        val shortcut1Updated = buildShortcutInfo("pkg1", "id1", "label1Updated")
        val shortcut2 = buildShortcutInfo("pkg1", "id2", "label2")
        fakeLauncherApps.setShortcutsForPackage("pkg1", user, listOf(shortcut1Updated, shortcut2))
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1Updated",
                    shortcutInfo = shortcut1Updated,
                ),
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id2",
                    label = "label2",
                    shortcutInfo = shortcut2,
                ),
            )
    }

    @Test
    fun appShortcutsUpdatesAfterUserChange() = runTest {
        val user1 = UserInfo(10, "user10", 0)
        val user2 = UserInfo(11, "user11", 0)
        // Initial user is user1
        fakeUserTracker.set(userInfos = listOf(user1, user2), selectedUserIndex = 0)

        val shortcutUser1 = buildShortcutInfo("pkg1", "id1", "labelUser1")
        fakeLauncherApps.populateShortcutsForPackage(
            "pkg1",
            UserHandle.of(user1.id),
            listOf(shortcutUser1),
        )

        val shortcutUser2 = buildShortcutInfo("pkg2", "id2", "labelUser2")
        fakeLauncherApps.populateShortcutsForPackage(
            "pkg2",
            UserHandle.of(user2.id),
            listOf(shortcutUser2),
        )

        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        // Initial user is user1, so we only see user1's app shortcuts
        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "labelUser1",
                    shortcutInfo = shortcutUser1,
                )
            )

        // Switch to user2
        fakeUserTracker.set(userInfos = listOf(user1, user2), selectedUserIndex = 1)
        runCurrent()

        // Now we see only user 2's shortcuts
        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg2",
                    className = null,
                    shortcutId = "id2",
                    label = "labelUser2",
                    shortcutInfo = shortcutUser2,
                )
            )
    }

    @Test
    fun appShortcutsUpdateAfterInstallAndUninstall() = runTest {
        val user = fakeUserTracker.userHandle
        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()
        assertThat(shortcuts).isEmpty()

        // Install package with shortcuts (onPackageAdded)
        val shortcut = buildShortcutInfo("pkg1", "id1", "label1")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut))
        fakeLauncherApps.installPackageForUser("pkg1", "MainActivity", user)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut,
                )
            )

        // Uninstall package (onPackageRemoved)
        fakeLauncherApps.uninstallPackageForUser("pkg1", "MainActivity", user)
        runCurrent()

        assertThat(shortcuts).isEmpty()
    }

    @Test
    fun appShortcutsIgnoresEventsForOtherUsers() = runTest {
        val user1 = UserInfo(10, "user10", 0)
        val user2 = UserInfo(11, "user11", 0)
        fakeUserTracker.set(listOf(user1, user2), 0) // sets to user1

        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()
        assertThat(shortcuts).isEmpty()

        // Trigger shortcuts changed for user 2
        val shortcutUser2 = buildShortcutInfo("pkg2", "id2", "labelUser2")
        fakeLauncherApps.setShortcutsForPackage(
            "pkg2",
            UserHandle.of(user2.id),
            listOf(shortcutUser2),
        )
        runCurrent()

        // Flow should still be empty for user 1
        assertThat(shortcuts).isEmpty()

        // Trigger package added for user 2
        val shortcutUser2_2 = buildShortcutInfo("pkg2", "id3", "labelUser2_2")
        fakeLauncherApps.populateShortcutsForPackage(
            "pkg2",
            UserHandle.of(user2.id),
            listOf(shortcutUser2_2),
        )
        fakeLauncherApps.installPackageForUser("pkg2", "MainActivity", UserHandle.of(user2.id))
        runCurrent()

        assertThat(shortcuts).isEmpty()
    }

    @Test
    fun appShortcutsUpdateAfterPackageChanged() = runTest {
        val user = fakeUserTracker.userHandle
        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        // Populate shortcuts
        val shortcut = buildShortcutInfo("pkg1", "id1", "label1")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut))

        // Trigger package changed
        fakeLauncherApps.triggerPackageChanged("pkg1", user)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut,
                )
            )
    }

    @Test
    fun appShortcutsUpdateAfterPackagesAvailable() = runTest {
        val user = fakeUserTracker.userHandle
        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        val shortcut1 = buildShortcutInfo("pkg1", "id1", "label1")
        val shortcut2 = buildShortcutInfo("pkg2", "id2", "label2")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut1))
        fakeLauncherApps.populateShortcutsForPackage("pkg2", user, listOf(shortcut2))

        // Trigger packages available
        fakeLauncherApps.triggerPackagesAvailable(arrayOf("pkg1", "pkg2"), user)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut1,
                ),
                AppShortcutModel(
                    packageName = "pkg2",
                    className = null,
                    shortcutId = "id2",
                    label = "label2",
                    shortcutInfo = shortcut2,
                ),
            )
    }

    @Test
    fun appShortcutsUpdatesAfterPackagesUnavailable() = runTest {
        val user = fakeUserTracker.userHandle

        val shortcut1 = buildShortcutInfo("pkg1", "id1", "label1")
        val shortcut2 = buildShortcutInfo("pkg2", "id2", "label2")
        fakeLauncherApps.populateShortcutsForPackage("pkg1", user, listOf(shortcut1))
        fakeLauncherApps.populateShortcutsForPackage("pkg2", user, listOf(shortcut2))

        val shortcuts by collectLastValue(underTest.appShortcuts)
        runCurrent()

        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg1",
                    className = null,
                    shortcutId = "id1",
                    label = "label1",
                    shortcutInfo = shortcut1,
                ),
                AppShortcutModel(
                    packageName = "pkg2",
                    className = null,
                    shortcutId = "id2",
                    label = "label2",
                    shortcutInfo = shortcut2,
                ),
            )

        // Trigger packages unavailable (pkg1 becomes unavailable, so it should be removed)
        fakeLauncherApps.triggerPackagesUnavailable(arrayOf("pkg1"), user)
        runCurrent()

        // pkg2 should remain
        assertThat(shortcuts)
            .containsExactly(
                AppShortcutModel(
                    packageName = "pkg2",
                    className = null,
                    shortcutId = "id2",
                    label = "label2",
                    shortcutInfo = shortcut2,
                )
            )
    }
}
