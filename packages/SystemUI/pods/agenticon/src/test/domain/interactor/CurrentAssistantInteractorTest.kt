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

package com.android.systemui.agenticon.domain.interactor

import android.app.StatusBarManager
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.app.role.mockRoleManager
import android.content.ContextWrapper
import android.content.Intent
import android.content.applicationContext
import android.content.mockPackageManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.UserInfo
import android.content.testableContext
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.agentIconRepository
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.common.data.repository.fakePackageChangeRepository
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.model.SelectedUserModel
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.AdditionalAnswers.delegatesTo
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.reset
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class CurrentAssistantInteractorTest : SysuiTestCase() {
    private val kosmos =
        testKosmosNew().apply {
            setAgentIconSupported(true)
            testableContext.setMockPackageManager(mockPackageManager)
        }

    private val Kosmos.underTest by Kosmos.Fixture { currentAssistantInteractor }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagOff_doesNothing() = kosmos.runTest {
        underTest.start()

        verify(mockRoleManager, never()).addOnRoleHoldersChangedListenerAsUser(any(), any(), any())
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagOn_registersListener() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(emptyList())

        underTest.start()

        verify(mockRoleManager)
            .addOnRoleHoldersChangedListenerAsUser(eq(fakeExecutor), any(), eq(UserHandle.ALL))
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagOn_updatesInitialState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(ASSISTANT_APP_PACKAGE))
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE)

        underTest.start()

        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)
        assertThat(defaultState.icon.contentDescription).isEqualTo(ASSISTANT_APP_LABEL)

        assertThat(defaultState.clickAction!!.isImmutable).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun featureDisabled_start_notRegisteredAndNoDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        verify(mockRoleManager, never())
            .addOnRoleHoldersChangedListenerAsUser(eq(fakeExecutor), any(), eq(UserHandle.ALL))

        assertThat(agentIconRepository.defaultState).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun assistantRoleChanged_updatesState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        // Initial start with no assistant
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(emptyList())

        underTest.start()
        assertThat(agentIconRepository.defaultState).isNull()

        // WHEN an assistant is set
        val newAssistantAppPackage = "com.example.new.assistant"
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(newAssistantAppPackage))
        setUpPackageManagerForPackage(newAssistantAppPackage)

        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, user)
        fakeExecutor.runAllReady()

        // Verify state updated
        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo(newAssistantAppPackage)
        assertThat(defaultState.icon.contentDescription).isEqualTo(ASSISTANT_APP_LABEL)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun nonAssistantRoleChanged_doesNotUpdateState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(ASSISTANT_APP_PACKAGE))
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE)

        underTest.start()
        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)

        val listener = getRoleChangedListener()

        // WHEN a non-assistant role changes
        reset(mockRoleManager)
        listener.onRoleHoldersChanged("some_other_role", user)
        fakeExecutor.runAllReady()

        // THEN getRoleHoldersAsUser was not called again
        verify(mockRoleManager, never()).getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any())
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun updateState_updatesToNoAssistant_clearsState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        // Start with assistant

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(ASSISTANT_APP_PACKAGE))
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE)
        underTest.start()
        assertThat(agentIconRepository.defaultState).isNotNull()

        // WHEN the assistant is removed
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(emptyList())

        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, user)
        fakeExecutor.runAllReady()

        // THEN the state is cleared
        assertThat(agentIconRepository.defaultState).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun updateState_assistantHasNoActivity_noDefaultState() = kosmos.runTest {
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(ASSISTANT_APP_PACKAGE))

        val appInfo = ApplicationInfo().apply { this.packageName = packageName }

        val activityInfo =
            ActivityInfo().apply {
                this.packageName = packageName
                this.name = "$packageName.AgentTaskActivity"
                this.icon = 123
                this.applicationInfo = appInfo
            }

        val resolveInfo = ResolveInfo().apply { this.activityInfo = activityInfo }

        // WHEN PackageManager can't resolve the AGENT_TASK_MAIN activity
        whenever(mockPackageManager.resolveActivityAsUser(any(), eq(0), eq(user.identifier)))
            .thenAnswer { invocation ->
                if (
                    (invocation.arguments[0] as Intent).action ==
                        StatusBarManager.ACTION_AGENT_TASK_MAIN
                ) {
                    null
                } else {
                    resolveInfo
                }
            }

        underTest.start()

        // THEN the default state is still null
        assertThat(agentIconRepository.defaultState).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun updateState_assistantActivityDisabled_noDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = false)

        underTest.start()

        assertThat(agentIconRepository.defaultState).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun packageChanged_forAssistantPackage_updatesState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        // Start with initial assistant and valid activity
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = true)

        underTest.start()

        assertThat(agentIconRepository.defaultState).isNotNull()

        // WHEN the activity is disabled
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = false)

        fakePackageChangeRepository.notifyChange(ASSISTANT_APP_PACKAGE, user)
        runCurrent()
        fakeExecutor.runAllReady()

        // THEN state is updated to null
        assertThat(agentIconRepository.defaultState).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun packageChanged_forNonAssistantPackage_doesNotUpdateState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = true)
        underTest.start()
        assertThat(agentIconRepository.defaultState).isNotNull()

        // WHEN a non-assistant package changes
        reset(mockPackageManager)
        setUpPackageManagerForPackage("some.other.package", isActivityEnabled = false)
        fakePackageChangeRepository.notifyChange("some.other.package", user)
        runCurrent()
        fakeExecutor.runAllReady()

        // THEN resolveActivityAsUser is not called again
        verify(mockPackageManager, never()).resolveActivityAsUser(any(), any<Int>(), any())
        // THEN the default state is still present
        assertThat(agentIconRepository.defaultState).isNotNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun packageChanged_forOtherUser_doesNotUpdateState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = true)
        underTest.start()
        assertThat(agentIconRepository.defaultState).isNotNull()

        // WHEN the assistant package changes, but for the non-current user
        reset(mockPackageManager)
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = false)
        val otherUserId = user.identifier + 1
        fakePackageChangeRepository.notifyChange(ASSISTANT_APP_PACKAGE, UserHandle.of(otherUserId))
        runCurrent()
        fakeExecutor.runAllReady()

        // THEN resolveActivityAsUser is not called again
        verify(mockPackageManager, never()).resolveActivityAsUser(any(), any<Int>(), any())
        // THEN the default state is still present
        assertThat(agentIconRepository.defaultState).isNotNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun packageChanged_updateFinishedWithNewIcon_fetchesNewIcon() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE, isActivityEnabled = true)
        underTest.start()
        assertThat(agentIconRepository.defaultState).isNotNull()
        assertThat(agentIconRepository.defaultState?.icon?.contentDescription)
            .isEqualTo(ASSISTANT_APP_LABEL)

        // WHEN the package updates with a new icon
        setUpPackageManagerForPackage(
            ASSISTANT_APP_PACKAGE,
            isActivityEnabled = true,
            appLabel = "Shiny new app label",
        )
        fakePackageChangeRepository.notifyUpdateFinished(ASSISTANT_APP_PACKAGE, user)
        runCurrent()
        fakeExecutor.runAllReady()

        // THEN the default state is updated
        assertThat(agentIconRepository.defaultState).isNotNull()
        assertThat(agentIconRepository.defaultState?.icon?.contentDescription)
            .isEqualTo("Shiny new app label")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_multipleAssistants_usesFirstOne() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(ASSISTANT_APP_PACKAGE, "other.package", "another.package"))
        setUpPackageManagerForPackage(ASSISTANT_APP_PACKAGE)

        underTest.start()

        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)
        assertThat(defaultState.icon.contentDescription).isEqualTo(ASSISTANT_APP_LABEL)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun userSwitched_updatesState() = kosmos.runTest {
        enableAgentIconSetting()
        // Start with initial user and assistant
        val initialUser = fakeUserRepository.getSelectedUserInfo().userHandle
        setPackageAsAssistantRoleHolderForUser(
            packageName = ASSISTANT_APP_PACKAGE,
            user = initialUser,
        )

        underTest.start()
        assertThat(agentIconRepository.defaultState).isNotNull()
        assertThat(agentIconRepository.defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)

        // WHEN we switch to a new user with the setting enabled & different assistant package
        val newUserHandle = UserHandle.of(10)
        context.prepareCreateContextAsUser(newUserHandle, applicationContext)
        val newUserInfo = UserInfo(10, "new_user", 0)
        fakeSettings.putIntForUser(
            Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
            1,
            newUserHandle.identifier,
        )
        setPackageAsAssistantRoleHolderForUser(
            packageName = "com.example.new.assistant",
            user = newUserHandle,
        )
        fakeUserRepository.selectedUser.value =
            SelectedUserModel(newUserInfo, SelectionStatus.SELECTION_COMPLETE)
        fakeExecutor.runAllReady()

        // THEN the state is updated for the new user
        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo("com.example.new.assistant")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun userUnlocked_updatesState() = kosmos.runTest {
        enableAgentIconSetting()
        val user = fakeUserRepository.getSelectedUserInfo().userHandle

        // Start with user locked
        fakeUserRepository.setUserUnlocked(user, false)
        setPackageAsAssistantRoleHolderForUser(packageName = null, user = user)

        underTest.start()
        assertThat(agentIconRepository.defaultState).isNull()

        // WHEN the data is loaded & the user is unlocked
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = user)
        fakeUserRepository.setUserUnlocked(user, true)
        fakeExecutor.runAllReady()

        // THEN the state is updated
        val defaultState = agentIconRepository.defaultState
        assertThat(defaultState).isNotNull()
        assertThat(defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun selectedAssistantChangesForNonForegroundUser_noDefaultChanges() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        // Set the default user and the main user assistants to the same package
        val defaultUser = fakeUserRepository.asDefaultUser().userHandle
        setPackageAsAssistantRoleHolderForUser(
            packageName = ASSISTANT_APP_PACKAGE,
            user = defaultUser,
        )
        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, defaultUser)

        val mainUser = fakeUserRepository.asMainUser().userHandle
        context.prepareCreateContextAsUser(mainUser, applicationContext)
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = mainUser)
        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, mainUser)

        // WHEN the assistant is changed for the default (not current) user
        setPackageAsAssistantRoleHolderForUser(packageName = "other", user = defaultUser)
        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, defaultUser)

        // THEN the default state still has the same package
        assertThat(agentIconRepository.defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun appNotInstalledInSystemUser_secondaryUser_defaultSelected() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        // Start as the default user (0)
        fakeUserRepository.asDefaultUser()
        val mainUser = fakeUserRepository.getMainUser().userHandle
        setPackageAsAssistantRoleHolderForUser(packageName = ASSISTANT_APP_PACKAGE, user = mainUser)
        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, mainUser)

        // Throw an exception when mockPackageManager is queried for getComponentEnabledSetting,
        whenever(mockPackageManager.getComponentEnabledSetting(any())).thenThrow(RuntimeException())

        // And use a different package manager that doesn't throw for the secondary user
        context.prepareCreateContextAsUser(
            mainUser,
            object : ContextWrapper(applicationContext) {
                override fun getPackageManager(): PackageManager {
                    return mock<PackageManager>(defaultAnswer = delegatesTo(mockPackageManager))
                        .also {
                            doReturn(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                                .`when`(it)
                                .getComponentEnabledSetting(any())
                        }
                }
            },
        )
        // Switch to main user (10)
        fakeUserRepository.asMainUser()

        // THEN the default state still has the correct value and there's no exception
        assertThat(agentIconRepository.defaultState!!.packageName).isEqualTo(ASSISTANT_APP_PACKAGE)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun appNotInstalledInSystemUser_secondaryUserPackageManagerThrows_noCrash() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        // Start as the default user (0)
        fakeUserRepository.asDefaultUser()
        val secondaryUser = fakeUserRepository.getMainUser().userHandle
        setPackageAsAssistantRoleHolderForUser(
            packageName = ASSISTANT_APP_PACKAGE,
            user = secondaryUser,
        )
        getRoleChangedListener().onRoleHoldersChanged(RoleManager.ROLE_ASSISTANT, secondaryUser)

        // Throw an exception when mockPackageManager is queried for getComponentEnabledSetting,
        whenever(mockPackageManager.getComponentEnabledSetting(any())).thenThrow(RuntimeException())

        // And use a different package manager that doesn't throw for the secondary user
        context.prepareCreateContextAsUser(
            secondaryUser,
            object : ContextWrapper(applicationContext) {
                override fun getPackageManager(): PackageManager {
                    return mock<PackageManager>(defaultAnswer = delegatesTo(mockPackageManager))
                }
            },
        )
        // Switch to secondary user (10)
        fakeUserRepository.asMainUser()

        // THEN the default state is null, but there's no crash
        assertThat(agentIconRepository.defaultState).isNull()
    }

    private fun Kosmos.setPackageAsAssistantRoleHolderForUser(
        packageName: String?,
        user: UserHandle,
    ) {
        if (packageName != null) {
            whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
                .thenReturn(listOf(packageName))
            setUpPackageManagerForPackage(packageName)
        } else {
            whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
                .thenReturn(emptyList())
        }
    }

    private fun Kosmos.setUpPackageManagerForPackage(
        packageName: String,
        isActivityEnabled: Boolean = true,
        @PackageManager.EnabledState
        componentEnabledSetting: Int = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        appLabel: String = ASSISTANT_APP_LABEL,
    ) {
        val appInfo = ApplicationInfo().apply { this.packageName = packageName }

        val activityInfo =
            ActivityInfo().apply {
                this.packageName = packageName
                this.name = "$packageName.AgentTaskActivity"
                this.icon = 123
                this.applicationInfo = appInfo
                this.enabled = isActivityEnabled
            }

        val resolveInfo = ResolveInfo().apply { this.activityInfo = activityInfo }

        whenever(mockPackageManager.resolveActivityAsUser(any(), eq(0), any()))
            .thenReturn(resolveInfo)

        whenever(mockPackageManager.getApplicationLabel(eq(appInfo))).thenReturn(appLabel)

        whenever(mockPackageManager.getComponentEnabledSetting(activityInfo.componentName))
            .thenReturn(componentEnabledSetting)
    }

    private fun Kosmos.getRoleChangedListener(): OnRoleHoldersChangedListener {
        val listenerCaptor = argumentCaptor<OnRoleHoldersChangedListener>()
        verify(mockRoleManager)
            .addOnRoleHoldersChangedListenerAsUser(any(), listenerCaptor.capture(), any())
        return listenerCaptor.firstValue
    }

    companion object {
        private const val ASSISTANT_APP_PACKAGE = "com.example.assistant"
        private const val ASSISTANT_APP_LABEL = "Assistant App Label"
    }
}
