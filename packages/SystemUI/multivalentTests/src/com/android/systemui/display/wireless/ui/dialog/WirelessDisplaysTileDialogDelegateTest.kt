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

package com.android.systemui.display.wireless.ui.dialog

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.jank.Cuj
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.dialogTransitionAnimator
import com.android.systemui.animation.mockDialogTransitionAnimator
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.testKosmosNew
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class WirelessDisplaysTileDialogDelegateTest : SysuiTestCase() {

    private val kosmos = testKosmosNew().also { it.systemUIDialogFactory = mock() }

    private val Kosmos.underTest by Kosmos.Fixture { wirelessDisplaysTileDialogDelegate }

    private val systemUIDialogFactory = kosmos.systemUIDialogFactory
    private val dialog1 = mock<SystemUIDialog>()
    private val dialog2 = mock<SystemUIDialog>()

    @Before
    fun setUp() {
        whenever(systemUIDialogFactory.applicationContext).thenReturn(mContext)
        whenever(systemUIDialogFactory.create(any(), any(), any(), any(), any(), any()))
            .thenReturn(dialog1, dialog2)
    }

    @Test
    fun showDialog_expandableIsNull_showsDialogDirectly() =
        kosmos.runTest {
            dialogTransitionAnimator = mockDialogTransitionAnimator

            underTest.showDialog()

            verify(dialog1).show()
            verify(mockDialogTransitionAnimator, never()).show(any(), any(), anyBoolean())
            verify(mockDialogTransitionAnimator, never())
                .show(any(), anyOrNull(), anyOrNull(), anyBoolean())
        }

    @Test
    fun showDialog_expandableIsNot_transitionControllerNull_showsDialogDirectly() =
        kosmos.runTest {
            dialogTransitionAnimator = mockDialogTransitionAnimator
            val expandable = mock<Expandable>()
            val expectedCuj =
                DialogCuj(
                    Cuj.CUJ_SHADE_DIALOG_OPEN,
                    WirelessDisplaysTileDialogDelegate.INTERACTION_JANK_TAG,
                )
            whenever(expandable.dialogTransitionController(expectedCuj)).thenReturn(null)

            underTest.showDialog(expandable)

            verify(dialog1).show()
            verify(mockDialogTransitionAnimator, never()).show(any(), any(), anyBoolean())
            verify(mockDialogTransitionAnimator, never())
                .show(any(), anyOrNull(), anyOrNull(), anyBoolean())
            verify(expandable).dialogTransitionController(expectedCuj)
        }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun showDialog_expandableNotNull_flagEnabled_showsDialogViaNewDialogTransitionAnimatorApi() =
        kosmos.runTest {
            dialogTransitionAnimator = mockDialogTransitionAnimator
            val expandable = mock<Expandable>()
            val controller = mock<DialogTransitionAnimator.Controller>()
            val expectedCuj =
                DialogCuj(
                    Cuj.CUJ_SHADE_DIALOG_OPEN,
                    WirelessDisplaysTileDialogDelegate.INTERACTION_JANK_TAG,
                )
            whenever(expandable.dialogTransitionController(expectedCuj)).thenReturn(controller)

            underTest.showDialog(expandable)

            verify(mockDialogTransitionAnimator).show(any(), anyOrNull(), anyOrNull(), anyBoolean())
            verify(expandable).dialogTransitionController(expectedCuj)
        }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun showDialog_expandableNotNull_flagDisabled_showsDialogViaOldDialogTransitionAnimatorApi() =
        kosmos.runTest {
            dialogTransitionAnimator = mockDialogTransitionAnimator
            val expandable = mock<Expandable>()
            val controller = mock<DialogTransitionAnimator.Controller>()
            val expectedCuj =
                DialogCuj(
                    Cuj.CUJ_SHADE_DIALOG_OPEN,
                    WirelessDisplaysTileDialogDelegate.INTERACTION_JANK_TAG,
                )
            whenever(expandable.dialogTransitionController(expectedCuj)).thenReturn(controller)

            underTest.showDialog(expandable)

            verify(mockDialogTransitionAnimator).show(any(), any(), anyBoolean())
            verify(expandable).dialogTransitionController(expectedCuj)
        }

    @Test
    fun showDialog_calledTwice_previousDialogIsDismissed() =
        kosmos.runTest {
            underTest.showDialog()
            verify(dialog1, never()).dismiss()

            underTest.showDialog()
            verify(dialog1).dismiss()
        }

    @Test
    fun showDialog_calledTwice_newDialogIsCreatedAndShown() =
        kosmos.runTest {
            underTest.showDialog()
            verify(dialog1).show()

            underTest.showDialog()
            verify(dialog2).show()
        }
}
