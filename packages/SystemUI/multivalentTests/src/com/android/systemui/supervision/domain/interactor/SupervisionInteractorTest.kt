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

package com.android.systemui.supervision.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SupervisionInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.supervisionInteractor

    @Test
    fun defaultState_isNotRestricted() {
        assertThat(underTest.restrictionMode).isEqualTo(RestrictionMode.NONE)
        assertThat(underTest.lockMode).isEqualTo(LockMode.HARD_LOCK)
        assertThat(underTest.isRestricted).isFalse()
    }

    @Test
    fun setRestrictionMode_updatesIsRestricted() {
        underTest.restrictionMode = RestrictionMode.SCHOOL_TIME

        assertThat(underTest.restrictionMode).isEqualTo(RestrictionMode.SCHOOL_TIME)
        assertThat(underTest.isRestricted).isTrue()

        underTest.restrictionMode = RestrictionMode.NONE
        assertThat(underTest.isRestricted).isFalse()
    }

    @Test
    fun setLockMode_updatesLockMode() {
        underTest.lockMode = LockMode.SOFT_LOCK

        assertThat(underTest.lockMode).isEqualTo(LockMode.SOFT_LOCK)
    }
}
