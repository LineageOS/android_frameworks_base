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

package com.android.systemui.screencapture

import android.testing.TestableLooper.RunWithLooper
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.ui.screenCaptureUiDialogFactory
import com.android.systemui.shade.domain.interactor.ShadeDialogDismissInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.phone.EdgeToEdgeDialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogFactory
import com.android.systemui.statusbar.phone.systemUIDialogManager
import com.android.systemui.testKosmosNew
import com.android.systemui.util.Assert
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class ScreenCaptureStabilityTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val testScope = kosmos.testScope
    private val shadeTestUtil = kosmos.shadeTestUtil
    private val dialogManager = kosmos.systemUIDialogManager
    private val screenCaptureFactory = kosmos.screenCaptureUiDialogFactory
    private val genericFactory = kosmos.systemUIDialogFactory

    private val dismissInteractor =
        ShadeDialogDismissInteractor(
            dialogManager,
            kosmos.shadeInteractor,
            kosmos.applicationCoroutineScope,
            kosmos.testDispatcher,
        )

    @Before
    fun setup() {
        allowTestableLooperAsMainThread()
        dismissInteractor.start()
    }

    @After
    fun teardown() {
        Assert.runWithCurrentThreadAsMainThread {
            dialogManager.dismissDialogsForDisplayId(Display.DEFAULT_DISPLAY)
        }
    }

    @Test
    fun screenCaptureDialog_staysOpenWhenShadeCollapses() =
        testScope.runTest {
            val display = context.display
            var dialog: SystemUIDialog? = null
            Assert.runWithCurrentThreadAsMainThread {
                dialog = screenCaptureFactory.create(display, ScreenCaptureType.RECORD)
                dialog?.show()
            }
            assertThat(dialog?.isShowing).isTrue()
            assertThat(dialog?.shouldDismissOnShadeCollapse()).isFalse()

            shadeTestUtil.setShadeExpansion(1f)
            shadeTestUtil.setShadeExpansion(0f)

            assertThat(dialog?.isShowing).isTrue()

            Assert.runWithCurrentThreadAsMainThread { dialog?.dismiss() }
        }

    @Test
    fun edgeToEdgeDialog_dismissesWhenShadeCollapsesByDefault() =
        testScope.runTest {
            var dialog: SystemUIDialog? = null
            Assert.runWithCurrentThreadAsMainThread {
                dialog = genericFactory.create(dialogDelegate = EdgeToEdgeDialogDelegate())
                dialog?.show()
            }
            assertThat(dialog?.isShowing).isTrue()
            assertThat(dialog?.shouldDismissOnShadeCollapse()).isTrue()

            shadeTestUtil.setShadeExpansion(1f)
            shadeTestUtil.setShadeExpansion(0f)

            assertThat(dialog?.isShowing).isFalse()
        }
}
