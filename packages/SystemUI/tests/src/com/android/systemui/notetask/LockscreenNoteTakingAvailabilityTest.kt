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

package com.android.systemui.notetask

import android.content.ContentResolver
import android.content.Context
import android.content.res.Resources
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.notetask.LockscreenNoteTakingAvailability.Companion.CONSENT_GRANTED
import com.android.systemui.notetask.LockscreenNoteTakingAvailability.Companion.CONSENT_NOT_GRANTED
import com.android.systemui.res.R
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract as Contract
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.SecureSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

/** atest SystemUITests:LockscreenNoteTakingAvailabilityTest */
@SmallTest
@RunWith(AndroidJUnit4::class)
class LockscreenNoteTakingAvailabilityTest : SysuiTestCase() {

    @get:Rule val mockito: MockitoRule = MockitoJUnit.rule()
    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var userResolver: NoteTaskUserResolver
    @Mock private lateinit var secureSettings: SecureSettings
    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var contentResolver: ContentResolver
    @Mock private lateinit var mockResources: Resources

    private val kosmos = testKosmos()
    private lateinit var underTest: LockscreenNoteTakingAvailability

    @Before
    fun setUp() {
        whenever(mockContext.createContextAsUser(any(), any())).thenReturn(mockContext)
        whenever(mockContext.contentResolver).thenReturn(contentResolver)
        whenever(mockContext.resources).thenReturn(mockResources)

        underTest =
            LockscreenNoteTakingAvailability(
                mockContext,
                kosmos.testDispatcher,
                secureSettings,
                userResolver,
            )
    }

    private fun setLegacyUnconsentedLockscreenNoteTakingConfig(supported: Boolean) {
        whenever(
                mockResources.getBoolean(R.bool.config_supportLegacyUnconsentedLockScreenNoteTaking)
            )
            .thenReturn(supported)
    }

    private suspend fun setConsent(
        accepted: Boolean,
        resolvedUser: UserHandle,
        noteTakingUser: UserHandle = resolvedUser,
    ) {
        whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(noteTakingUser)
        whenever(userResolver.resolveParentUserIfManaged(noteTakingUser)).thenReturn(resolvedUser)
        Settings.Secure.putIntForUser(
            contentResolver,
            Settings.Secure.LOCK_SCREEN_NOTE_TAKING_CONSENT,
            if (accepted) {
                CONSENT_GRANTED
            } else {
                CONSENT_NOT_GRANTED
            },
            resolvedUser.identifier,
        )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagDisabled_configTrue_returnsTrue() =
        kosmos.runTest {
            setLegacyUnconsentedLockscreenNoteTakingConfig(true)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isTrue()
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagDisabled_configFalse_returnsFalse() =
        kosmos.runTest {
            setLegacyUnconsentedLockscreenNoteTakingConfig(false)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isFalse()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagEnabled_consentTrue_returnsTrue() =
        kosmos.runTest {
            setConsent(accepted = true, resolvedUser = TEST_USER)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagEnabled_consentFalse_returnsFalse() =
        kosmos.runTest {
            setConsent(accepted = false, resolvedUser = TEST_USER)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isFalse()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagEnabled_managedUser_consentTrueInParent_returnsTrue() =
        kosmos.runTest {
            val managedUser = UserHandle.of(10)
            val parentUser = UserHandle.of(0)
            setConsent(accepted = true, resolvedUser = parentUser, noteTakingUser = managedUser)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun isLockscreenNoteTakingEnabled_flagEnabled_managedUser_noParent_returnsFalse() =
        kosmos.runTest {
            val managedUser = UserHandle.of(10)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(managedUser)
            whenever(userResolver.resolveParentUserIfManaged(managedUser)).thenReturn(null)

            assertThat(underTest.isLockscreenNoteTakingEnabled()).isFalse()
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun shouldShowNotesInLockscreenShortcutPicker_flagDisabled_configTrue_returnsTrue() =
        kosmos.runTest {
            setLegacyUnconsentedLockscreenNoteTakingConfig(true)

            assertThat(underTest.shouldShowNotesInLockscreenShortcutPicker()).isTrue()
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun shouldShowNotesInLockscreenShortcutPicker_flagDisabled_configFalse_returnsFalse() =
        kosmos.runTest {
            setLegacyUnconsentedLockscreenNoteTakingConfig(false)

            assertThat(underTest.shouldShowNotesInLockscreenShortcutPicker()).isFalse()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLED_NOTES_LOCKSCREEN_CONSENT_FLOW)
    fun shouldShowNotesInLockscreenShortcutPicker_flagEnabled_configFalse_returnsTrue() =
        kosmos.runTest {
            setLegacyUnconsentedLockscreenNoteTakingConfig(false)

            assertThat(underTest.shouldShowNotesInLockscreenShortcutPicker()).isTrue()
        }

    @Test
    fun setLockscreenNoteTakingAccepted_true_shouldUpdateSettingsAndNotifyChange() =
        kosmos.runTest {
            val user = UserHandle.of(10)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(user)
            whenever(userResolver.resolveParentUserIfManaged(user)).thenReturn(user)

            underTest.setLockscreenNoteTakingAccepted(true)

            verify(secureSettings)
                .putIntForUser(
                    eq(Settings.Secure.LOCK_SCREEN_NOTE_TAKING_CONSENT),
                    eq(CONSENT_GRANTED),
                    eq(user.identifier),
                )
            verify(contentResolver)
                .notifyChange(eq(Contract.LockScreenQuickAffordances.AffordanceTable.URI), eq(null))
        }

    @Test
    fun setLockscreenNoteTakingAccepted_false_shouldUpdateSettingsAndNotifyChange() =
        kosmos.runTest {
            val user = UserHandle.of(10)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(user)
            whenever(userResolver.resolveParentUserIfManaged(user)).thenReturn(user)

            underTest.setLockscreenNoteTakingAccepted(false)

            verify(secureSettings)
                .putIntForUser(
                    eq(Settings.Secure.LOCK_SCREEN_NOTE_TAKING_CONSENT),
                    eq(CONSENT_NOT_GRANTED),
                    eq(user.identifier),
                )
            verify(contentResolver)
                .notifyChange(eq(Contract.LockScreenQuickAffordances.AffordanceTable.URI), eq(null))
        }

    @Test
    fun setLockscreenNoteTakingAccepted_true_managedUser_shouldUpdateSettingsInParentAndNotifyChange() =
        kosmos.runTest {
            val managedUser = UserHandle.of(10)
            val parentUser = UserHandle.of(0)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(managedUser)
            whenever(userResolver.resolveParentUserIfManaged(managedUser)).thenReturn(parentUser)
            val parentContext = mock<Context>()
            val parentContentResolver = mock<ContentResolver>()
            whenever(mockContext.createContextAsUser(eq(parentUser), any()))
                .thenReturn(parentContext)
            whenever(parentContext.contentResolver).thenReturn(parentContentResolver)

            underTest.setLockscreenNoteTakingAccepted(true)

            verify(secureSettings)
                .putIntForUser(
                    eq(Settings.Secure.LOCK_SCREEN_NOTE_TAKING_CONSENT),
                    eq(CONSENT_GRANTED),
                    eq(parentUser.identifier),
                )
            verify(parentContentResolver)
                .notifyChange(eq(Contract.LockScreenQuickAffordances.AffordanceTable.URI), eq(null))
        }

    @Test
    fun setLockscreenNoteTakingAccepted_true_managedUser_noParent_shouldNotUpdateSettingsOrNotifyChange() =
        kosmos.runTest {
            val managedUser = UserHandle.of(10)
            whenever(userResolver.getUserForHandlingNoteTaking(any())).thenReturn(managedUser)
            whenever(userResolver.resolveParentUserIfManaged(managedUser)).thenReturn(null)
            val parentContext = mock<Context>()
            val parentContentResolver = mock<ContentResolver>()
            whenever(mockContext.createContextAsUser(any(), any())).thenReturn(parentContext)
            whenever(parentContext.contentResolver).thenReturn(parentContentResolver)

            underTest.setLockscreenNoteTakingAccepted(true)

            verifyNoInteractions(secureSettings)
            verify(mockContext, never()).createContextAsUser(any(), any())
            verify(parentContentResolver, never()).notifyChange(any(), any())
        }

    private companion object {
        val TEST_USER = UserHandle.of(100)
    }
}
