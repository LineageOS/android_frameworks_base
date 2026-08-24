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

package com.android.server.autofill.ui

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.os.UserHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.server.autofill.ui.AutofillUiPresenter.PresenterCallback
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions

/**
 * Unit tests for the [RemoteAutofillUiPresenter] wiring.
 *
 * These cover the behavior that exists before the remote rendering protocol lands: construction,
 * context access, callback registration, and default state. Coverage of the render methods
 * (showFillDropdown / showFillDialog / ...) is added alongside their implementation.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class RemoteAutofillUiPresenterTest {

    private val componentName = ComponentName("com.example.autofill", "com.example.autofill.Ui")

    private lateinit var context: FakeUserContext
    private lateinit var presenter: RemoteAutofillUiPresenter

    @Before
    fun setUp() {
        context = FakeUserContext(ApplicationProvider.getApplicationContext())
        presenter = RemoteAutofillUiPresenter(context, componentName, SESSION_ID, USER_ID)
    }

    @Test
    fun getContext_returnsContextProvidedAtConstruction() {
        assertThat(presenter.context).isSameInstanceAs(context)
    }

    @Test
    fun isFillDialogShowing_byDefault_isFalse() {
        assertThat(presenter.isFillDialogShowing).isFalse()
    }

    @Test
    fun setThenClearCallback_isPureWiring_andNeverInvokesCallback() {
        val callback = mock<PresenterCallback>()

        presenter.setCallback(callback)
        presenter.clearCallback(callback)

        // The skeleton only stores the active callback; it must never route back into the session
        // until the remote rendering protocol lands.
        verifyNoInteractions(callback)
    }

    @Test
    fun clearCallback_withDifferentCallback_isNoOp() {
        val active = mock<PresenterCallback>()
        val other = mock<PresenterCallback>()

        presenter.setCallback(active)
        // Clearing a callback that is not the active one must be a safe no-op.
        presenter.clearCallback(other)

        verifyNoInteractions(active, other)
    }

    /**
     * A [ContextWrapper] whose [createContextAsUser] returns itself.
     *
     * [RemoteAutofillUiPresenter] builds a `ServiceConnector.Impl`, whose constructor calls
     * [Context.createContextAsUser]; the test process lacks INTERACT_ACROSS_USERS, so we short
     * circuit it here.
     */
    private class FakeUserContext(base: Context) : ContextWrapper(base) {
        override fun createContextAsUser(user: UserHandle, flags: Int): Context = this
    }

    private companion object {
        const val SESSION_ID = 2
        const val USER_ID = 3
    }
}
