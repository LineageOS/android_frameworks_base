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

package com.android.systemui.keyguard.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class ToAodFoldTransitionInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.toAodFoldTransitionInteractor

    @Test
    fun startFoldToAodAnimation_parentAnimatorNull_callsCancelAction() =
        kosmos.runTest {
            val startAction = mock(Runnable::class.java)
            val endAction = mock(Runnable::class.java)
            val cancelAction = mock(Runnable::class.java)

            underTest.foldAnimator.startFoldToAodAnimation(startAction, endAction, cancelAction)

            verify(cancelAction).run()
        }
}
