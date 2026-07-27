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

package com.android.systemui.shared.customization.data.content

import android.content.Intent
import android.database.MatrixCursor
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableContentResolver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.shared.Flags.FLAG_APP_LAUNCH_QUICK_AFFORDANCES
import com.android.systemui.shared.Flags.FLAG_ENABLE_LOCKSCREEN_SHORTCUT_ENABLEMENT_DIALOG_CUSTOMIZATION
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract as Contract
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class CustomizationProviderClientImplTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var contentResolver: TestableContentResolver

    private lateinit var underTest: CustomizationProviderClientImpl

    private val ALL_COLUMNS =
        arrayOf(
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ID,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.NAME,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ICON,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.IS_ENABLED,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ENABLEMENT_EXPLANATION,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ENABLEMENT_ACTION_TEXT,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ENABLEMENT_ACTION_INTENT,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns
                .ENABLEMENT_ACTION_CANCEL_INTENT,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.CONFIGURE_INTENT,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ENABLEMENT_TITLE,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.ICON_PACKAGE_NAME,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.DELETE_TITLE,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns.DELETE_DESCRIPTION,
            Contract.LockScreenQuickAffordances.AffordanceTable.Columns
                .DELETE_CONFIRMATION_ACTION_INTENT,
        )

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        val spyContext = spy(mContext)
        whenever(spyContext.contentResolver).thenReturn(contentResolver)
        underTest =
            CustomizationProviderClientImpl(
                context = spyContext,
                backgroundDispatcher = UnconfinedTestDispatcher(),
            )
    }

    @Test
    fun refreshAffordances_notifiesChange() {
        underTest.refreshAffordances()

        verify(contentResolver)
            .notifyChange(Contract.LockScreenQuickAffordances.AffordanceTable.URI, null)
    }

    @Test
    @DisableFlags(
        FLAG_ENABLE_LOCKSCREEN_SHORTCUT_ENABLEMENT_DIALOG_CUSTOMIZATION,
        FLAG_APP_LAUNCH_QUICK_AFFORDANCES,
    )
    fun queryAffordances_flagOff_enablementDialogCustomizationsNull() = runTest {
        val cursor = MatrixCursor(ALL_COLUMNS)
        cursor.addRow(
            arrayOf<Any?>(
                "id",
                "name",
                1,
                0,
                "Explanation",
                "Action",
                null,
                "intent:#Intent;action=cancel;end",
                null,
                "Title",
                "iconPackageName",
                null,
                null,
                null,
            )
        )
        whenever(contentResolver.query(any(), anyOrNull(), anyOrNull(), anyOrNull(), anyOrNull()))
            .thenReturn(cursor)

        val affordances = underTest.queryAffordances()

        assertThat(affordances)
            .containsExactly(
                CustomizationProviderClient.Affordance(
                    id = "id",
                    name = "name",
                    iconResourceId = 1,
                    iconPackageName = null,
                    isEnabled = false,
                    enablementTitle = null, // customization
                    enablementExplanation = "Explanation",
                    enablementActionText = "Action",
                    enablementActionIntent = null,
                    enablementCancelIntent = null, // customization
                    configureIntent = null,
                )
            )
    }

    @Test
    @EnableFlags(FLAG_ENABLE_LOCKSCREEN_SHORTCUT_ENABLEMENT_DIALOG_CUSTOMIZATION)
    fun queryAffordances_flagOn_enablementDialogCustomizationsParsed() = runTest {
        val cursor = MatrixCursor(ALL_COLUMNS)
        cursor.addRow(
            arrayOf<Any?>(
                "id",
                "name",
                1,
                0,
                "Explanation",
                "Action",
                null,
                "intent:#Intent;action=cancel;end",
                null,
                "Title",
                "iconPackageName",
                null,
                null,
                null,
            )
        )
        whenever(contentResolver.query(any(), anyOrNull(), anyOrNull(), anyOrNull(), anyOrNull()))
            .thenReturn(cursor)

        val affordances = underTest.queryAffordances()

        assertThat(affordances).hasSize(1)
        val affordance = affordances[0]
        assertThat(affordance.enablementTitle).isEqualTo("Title")
        assertThat(affordance.enablementCancelIntent?.toUri(Intent.URI_INTENT_SCHEME))
            .isEqualTo("intent:#Intent;action=cancel;end")
    }

    @Test
    @EnableFlags(FLAG_APP_LAUNCH_QUICK_AFFORDANCES)
    fun queryAffordances_deletionCustomizationsParsed() = runTest {
        val cursor = MatrixCursor(ALL_COLUMNS)
        cursor.addRow(
            arrayOf<Any?>(
                "id_1",
                "name 1",
                1,
                1,
                "Explanation 1",
                "Action 1",
                null,
                null,
                null,
                null,
                null,
                "Delete title 1",
                "Delete description 1",
                "intent:#Intent;action=delete;S.extra_key=key_1;end",
            )
        )
        cursor.addRow(
            arrayOf<Any?>(
                "id_2",
                "name 2",
                2,
                1,
                "Explanation 2",
                "Action 2",
                null,
                null,
                null,
                null,
                null,
                "Delete title 2",
                "Delete description 2",
                "intent:#Intent;action=delete;S.extra_key=key_2;end",
            )
        )
        whenever(contentResolver.query(any(), anyOrNull(), anyOrNull(), anyOrNull(), anyOrNull()))
            .thenReturn(cursor)

        val affordances = underTest.queryAffordances()

        assertThat(affordances).hasSize(2)
        val affordance1 = affordances[0]
        val affordance2 = affordances[1]
        assertThat(affordance1.deleteTitle).isEqualTo("Delete title 1")
        assertThat(affordance1.deleteDescription).isEqualTo("Delete description 1")
        assertThat(affordance1.deleteConfirmationActionIntent).isNotNull()

        assertThat(affordance2.deleteTitle).isEqualTo("Delete title 2")
        assertThat(affordance2.deleteDescription).isEqualTo("Delete description 2")
        assertThat(affordance2.deleteConfirmationActionIntent).isNotNull()
    }
}
