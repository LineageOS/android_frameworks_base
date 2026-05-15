/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.notetask.quickaffordance

import android.app.role.RoleManager
import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.ApplicationInfoFlags
import android.hardware.input.InputSettings
import android.os.UserHandle
import android.os.UserManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.LockScreenState
import com.android.systemui.keyguard.data.repository.KeyguardQuickAffordanceRepository
import com.android.systemui.notetask.LaunchNotesRoleSettingsTrampolineActivity.Companion.ACTION_MANAGE_NOTES_ROLE_FROM_QUICK_AFFORDANCE
import com.android.systemui.notetask.LockscreenNoteTakingAvailability
import com.android.systemui.notetask.NoteTaskController
import com.android.systemui.notetask.NoteTaskEntryPoint
import com.android.systemui.notetask.NoteTaskInfoResolver
import com.android.systemui.notetask.NoteTaskSetConsentActivity
import com.android.systemui.notetask.NoteTaskUserResolver
import com.android.systemui.notetask.repository.NotesRoleChangedRepository
import com.android.systemui.res.R
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract as Contract
import com.android.systemui.stylus.StylusManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.MockitoSession
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

/** atest SystemUITests:NoteTaskQuickAffordanceConfigTest */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
internal class NoteTaskQuickAffordanceConfigTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock lateinit var controller: NoteTaskController
    @Mock lateinit var stylusManager: StylusManager
    @Mock lateinit var repository: KeyguardQuickAffordanceRepository
    @Mock lateinit var userManager: UserManager
    @Mock lateinit var roleManager: RoleManager
    @Mock lateinit var packageManager: PackageManager
    @Mock lateinit var lockscreenNoteTakingAvailability: LockscreenNoteTakingAvailability
    @Mock lateinit var userResolver: NoteTaskUserResolver
    @Mock lateinit var notesRoleChangedRepository: NotesRoleChangedRepository

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var mockitoSession: MockitoSession

    private val spiedContext = spy(context)
    private val spiedResources = spy(spiedContext.resources)

    @Before
    fun setUp(): Unit = runBlocking {
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .initMocks(this@NoteTaskQuickAffordanceConfigTest)
                .mockStatic(InputSettings::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()

        whenever(
                packageManager.getApplicationInfoAsUser(
                    any(),
                    any<ApplicationInfoFlags>(),
                    any<UserHandle>(),
                )
            )
            .thenReturn(ApplicationInfo())
        whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(UserHandle.SYSTEM)
        whenever(roleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_NOTES), any<UserHandle>()))
            .thenReturn(listOf("com.google.test.notes"))
        whenever(lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled()).thenReturn(true)
        whenever(lockscreenNoteTakingAvailability.shouldShowNotesInLockscreenShortcutPicker())
            .thenReturn(true)
        whenever(notesRoleChangedRepository.notesRoleHolderChangedForUserFlow)
            .thenReturn(flowOf(UserHandle.SYSTEM))

        whenever(spiedContext.resources).thenReturn(spiedResources)
    }

    @After
    fun tearDown() {
        mockitoSession.finishMocking()
    }

    private fun createUnderTest(isEnabled: Boolean = true): NoteTaskQuickAffordanceConfig =
        NoteTaskQuickAffordanceConfig(
            context = spiedContext,
            controller = controller,
            stylusManager = { stylusManager },
            userManager = userManager,
            keyguardMonitor = mock(),
            lazyRepository = { repository },
            lockscreenNoteTakingAvailability = lockscreenNoteTakingAvailability,
            userResolver = userResolver,
            isEnabled = isEnabled,
            noteTaskInfoResolver = NoteTaskInfoResolver(roleManager, packageManager),
            backgroundDispatcher = testDispatcher,
            applicationScope = testScope.backgroundScope,
            notesRoleChangedRepository = notesRoleChangedRepository,
        )

    private fun createLockScreenStateVisible(): LockScreenState =
        LockScreenState.Visible(
            icon =
                Icon.Resource(
                    resId = R.drawable.ic_note_task_shortcut_keyguard,
                    contentDescription =
                        ContentDescription.Resource(R.string.note_task_button_label),
                )
        )

    // region lockScreenState
    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userLocked_customizationDisabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userLocked_customizationDisabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userLocked_customizationEnabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userLocked_customizationEnabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userUnlocked_customizationDisabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userUnlocked_customizationDisabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userUnlocked_customizationEnabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userUnlocked_customizationEnabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitVisible() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(createLockScreenStateVisible())
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUnused_userUnlocked_customizationEnabled_notesLockScreenShortcutSelected_lockscreenNoteTakingDisabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(false)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(false)

            whenever(lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled())
                .thenReturn(false)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userLocked_customizationDisabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userLocked_customizationDisabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userLocked_customizationEnabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userLocked_customizationEnabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(false)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userUnlocked_customizationDisabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitVisible() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(createLockScreenStateVisible())
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userUnlocked_customizationDisabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitVisible() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(false)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(createLockScreenStateVisible())
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userUnlocked_customizationEnabled_notesLockScreenShortcutNotSelected_lockscreenNoteTakingEnabled_shouldEmitHidden() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections()
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(LockScreenState.Hidden)
        }

    @Suppress("ktlint:standard:max-line-length")
    @Test
    fun lockScreenState_stylusUsed_userUnlocked_customizationEnabled_notesLockScreenShortcutSelected_lockscreenNoteTakingEnabled_shouldEmitVisible() =
        runTest {
            val underTest = createUnderTest()
            TestConfig()
                .setStylusEverUsed(true)
                .setUserUnlocked(true)
                .setLockScreenCustomizationEnabled(true)
                .setConfigSelections(underTest)
                .setLockScreenNoteTakingEnabled(true)

            val actual by collectLastValue(underTest.lockScreenState)

            assertThat(actual).isEqualTo(createLockScreenStateVisible())
        }

    // endregion

    @Test
    fun onTriggered_shouldLaunchNoteTask() {
        val underTest = createUnderTest(isEnabled = false)

        underTest.onTriggered(expandable = null)

        verify(controller).showNoteTask(entryPoint = NoteTaskEntryPoint.QUICK_AFFORDANCE)
    }

    // region getPickerScreenState
    @Test
    fun getPickerScreenState_isEnabledFalse_shouldReturnUnavailableOnDevice() = runTest {
        val underTest = createUnderTest(isEnabled = false)

        assertThat(underTest.getPickerScreenState())
            .isEqualTo(KeyguardQuickAffordanceConfig.PickerScreenState.UnavailableOnDevice)
    }

    @Test
    fun getPickerScreenState_lockscreenNoteTakingDisabled_shouldReturnUnavailableOnDevice() =
        runTest {
            val underTest = createUnderTest(isEnabled = true)
            whenever(lockscreenNoteTakingAvailability.shouldShowNotesInLockscreenShortcutPicker())
                .thenReturn(false)

            assertThat(underTest.getPickerScreenState())
                .isEqualTo(KeyguardQuickAffordanceConfig.PickerScreenState.UnavailableOnDevice)
        }

    @Test
    fun getPickerScreenState_noDefaultNoteAppSet_shouldReturnDisabled() = runTest {
        val underTest = createUnderTest(isEnabled = true)
        whenever(roleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_NOTES), any<UserHandle>()))
            .thenReturn(emptyList())

        val pickerScreenState = underTest.getPickerScreenState()
        assertThat(pickerScreenState is KeyguardQuickAffordanceConfig.PickerScreenState.Disabled)
            .isTrue()
        val disabled = pickerScreenState as KeyguardQuickAffordanceConfig.PickerScreenState.Disabled
        assertThat(disabled.enablementExplanation)
            .isEqualTo("Select a default notes app to use the notetaking shortcut")
        assertThat(disabled.enablementActionText).isEqualTo("Select app")
        assertThat(disabled.enablementActionIntent?.action)
            .isEqualTo(ACTION_MANAGE_NOTES_ROLE_FROM_QUICK_AFFORDANCE)
        assertThat(disabled.enablementActionIntent?.`package`).isEqualTo(context.packageName)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun getPickerScreenState_defaultNoteAppSet_consentFlowDisabled_shouldReturnDefault() = runTest {
        val underTest = createUnderTest(isEnabled = true)

        assertThat(underTest.getPickerScreenState())
            .isEqualTo(KeyguardQuickAffordanceConfig.PickerScreenState.Default())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun getPickerScreenState_defaultNoteAppSet_consentFlowEnabled_consentNotGranted_shouldReturnDisabled() =
        runTest {
            val underTest = createUnderTest(isEnabled = true)
            whenever(lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled())
                .thenReturn(false)

            val pickerScreenState = underTest.getPickerScreenState()

            assertThat(
                    pickerScreenState is KeyguardQuickAffordanceConfig.PickerScreenState.Disabled
                )
                .isTrue()
            val disabled =
                pickerScreenState as KeyguardQuickAffordanceConfig.PickerScreenState.Disabled
            assertThat(disabled.enablementExplanation)
                .isEqualTo(
                    context.getString(R.string.notes_lockscreen_shortcut_consent_description)
                )
            assertThat(disabled.enablementActionText)
                .isEqualTo(context.getString(R.string.notes_lockscreen_shortcut_consent_action))
            assertThat(disabled.enablementActionIntent?.component?.className)
                .isEqualTo(NoteTaskSetConsentActivity::class.java.name)
            assertThat(disabled.enablementActionIntent?.`package`).isEqualTo(context.packageName)
            assertThat(
                    disabled.enablementActionIntent?.getStringExtra(
                        NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT
                    )
                )
                .isEqualTo(NoteTaskSetConsentActivity.ConsentResult.ACCEPTED.name)
            assertThat(disabled.enablementCancelIntent?.component?.className)
                .isEqualTo(NoteTaskSetConsentActivity::class.java.name)
            assertThat(disabled.enablementCancelIntent?.`package`).isEqualTo(context.packageName)
            assertThat(
                    disabled.enablementCancelIntent?.getStringExtra(
                        NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT
                    )
                )
                .isEqualTo(NoteTaskSetConsentActivity.ConsentResult.CANCELED.name)
            assertThat(disabled.enablementTitle)
                .isEqualTo(context.getString(R.string.notes_lockscreen_shortcut_consent_title))
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun getPickerScreenState_defaultNoteAppSet_consentFlowEnabled_consentGranted_shouldReturnDefault() =
        runTest {
            val underTest = createUnderTest(isEnabled = true)
            whenever(lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled())
                .thenReturn(true)

            assertThat(underTest.getPickerScreenState())
                .isEqualTo(KeyguardQuickAffordanceConfig.PickerScreenState.Default())
        }

    // endregion

    @Test
    fun setupNoteShortcutAvailabilityRefresh_shouldNotifyAffordanceUpdate() = runTest {
        val user = UserHandle.of(0)
        val userContentResolver: ContentResolver = mock()
        val userContext: Context = mock {
            whenever(it.contentResolver).thenReturn(userContentResolver)
        }
        whenever(spiedContext.createContextAsUser(user, 0)).thenReturn(userContext)
        whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(user)
        whenever(userResolver.resolveParentUserIfManaged(user)).thenReturn(user)
        // Stub two flow.map passes:
        // 1 - onStart (noNotesSet - flowState:false)
        // 2 - user change event emission (noteSet - flowState:true)
        whenever(roleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_NOTES), any<UserHandle>()))
            .thenReturn(emptyList(), listOf("package"))
        val notesRoleChangedFlow = MutableSharedFlow<UserHandle>()
        whenever(notesRoleChangedRepository.notesRoleHolderChangedForUserFlow)
            .thenReturn(notesRoleChangedFlow)
        val underTest = createUnderTest()

        underTest.setupNoteShortcutAvailabilityRefresh()
        testScope.advanceUntilIdle()
        notesRoleChangedFlow.emit(user)
        testScope.advanceUntilIdle()

        // Called twice:
        // 1: initial StateFlow subscription through initial value (flowState:false)
        // onStart evaluates flowState:false again
        // 2: user event update (flowState:true)
        verify(userContentResolver, times(2))
            .notifyChange(
                Contract.LockScreenQuickAffordances.AffordanceTable.URI,
                /* observer= */ null,
            )
    }

    @Test
    fun setupNoteShortcutAvailabilityRefresh_managedProfile_shouldNotifyAffordanceUpdateChangeForParentUser() =
        runTest {
            val parentUser = UserHandle.of(0)
            val parentUserContentResolver: ContentResolver = mock()
            val parentUserContext: Context = mock {
                whenever(it.contentResolver).thenReturn(parentUserContentResolver)
            }
            whenever(spiedContext.createContextAsUser(parentUser, 0)).thenReturn(parentUserContext)
            val managedUser = UserHandle.of(10)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(managedUser)
            whenever(userResolver.resolveParentUserIfManaged(managedUser)).thenReturn(parentUser)
            // Stub two flow.map passes:
            // 1 - onStart (noNotesSet - flowState:false)
            // 2 - user change event emission (noteSet - flowState:true)
            whenever(
                    roleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_NOTES), any<UserHandle>())
                )
                .thenReturn(emptyList(), listOf("package"))
            val notesRoleChangedFlow = MutableSharedFlow<UserHandle>()
            whenever(notesRoleChangedRepository.notesRoleHolderChangedForUserFlow)
                .thenReturn(notesRoleChangedFlow)
            val underTest = createUnderTest()

            underTest.setupNoteShortcutAvailabilityRefresh()
            testScope.advanceUntilIdle()
            notesRoleChangedFlow.emit(managedUser)
            testScope.advanceUntilIdle()

            // Called twice:
            // 1: initial StateFlow subscription through initial value (flowState:false)
            // onStart evaluates flowState:false again
            // 2: user event update (flowState:true)
            verify(parentUserContentResolver, times(2))
                .notifyChange(
                    Contract.LockScreenQuickAffordances.AffordanceTable.URI,
                    /* observer= */ null,
                )
        }

    private inner class TestConfig {

        fun setStylusEverUsed(value: Boolean) = also {
            whenever(InputSettings.isStylusEverUsed(spiedContext)).thenReturn(value)
        }

        fun setUserUnlocked(value: Boolean) = also {
            whenever(userManager.isUserUnlocked).thenReturn(value)
        }

        fun setLockScreenCustomizationEnabled(value: Boolean) = also {
            whenever(spiedResources.getBoolean(R.bool.custom_lockscreen_shortcuts_enabled))
                .thenReturn(value)
        }

        fun setConfigSelections(vararg values: KeyguardQuickAffordanceConfig) = also {
            val slotKey = "bottom-right"
            val configSnapshots = values.toList()
            val map = mapOf(slotKey to configSnapshots)
            whenever(repository.selections).thenReturn(MutableStateFlow(map))
        }

        fun setLockScreenNoteTakingEnabled(value: Boolean) = also {
            runBlocking {
                whenever(lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled())
                    .thenReturn(value)
            }
        }
    }
}
