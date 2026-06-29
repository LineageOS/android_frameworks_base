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

package com.android.systemui.biometrics.prompt.ui

import android.hardware.face.FaceSensorPropertiesInternal
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import javax.inject.Provider
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule

@RunWith(AndroidJUnit4::class)
@SmallTest
class PhoneAuthControllerUiManagerTest : SysuiTestCase() {

    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()

    @Mock lateinit var promptViewModelProvider: Provider<PromptViewModel>
    @Mock lateinit var promptViewModel: PromptViewModel
    @Mock lateinit var authContainerViewFactory: AuthContainerView.Factory
    @Mock lateinit var authControllerUi: AuthContainerView
    @Mock lateinit var windowManager: WindowManager

    private lateinit var phoneAuthControllerUiManager: PhoneAuthControllerUiManager
    private val config = AuthControllerUi.Config()
    private val fpProps = listOf<FingerprintSensorPropertiesInternal>()
    private val faceProps = listOf<FaceSensorPropertiesInternal>()

    @Before
    fun setUp() {
        whenever(promptViewModelProvider.get()).thenReturn(promptViewModel)
        whenever(authContainerViewFactory.create(any(), any(), any(), any()))
            .thenReturn(authControllerUi)

        phoneAuthControllerUiManager =
            PhoneAuthControllerUiManager(promptViewModelProvider, authContainerViewFactory)
    }

    @Test
    fun testGetAuthControllerUi_initiallyNull() {
        assertNull(phoneAuthControllerUiManager.getAuthControllerUi())
    }

    @Test
    fun testCreateAuthControllerUi_createsAndStoresView() {
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)

        verify(promptViewModelProvider).get()
        verify(authContainerViewFactory).create(config, fpProps, faceProps, promptViewModel)
        assertSame(authControllerUi, phoneAuthControllerUiManager.getAuthControllerUi())
    }

    @Test
    fun testOnConfigurationChanged_recreatesView() {
        // First create it to set mPromptViewModel
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)

        // Now call configuration changed
        val newConfig = AuthControllerUi.Config()
        phoneAuthControllerUiManager.onConfigurationChanged(newConfig, fpProps, faceProps)

        // Should not call provider again if it was already set
        verify(promptViewModelProvider, times(1)).get()
        // But should call factory again with new config
        verify(authContainerViewFactory).create(newConfig, fpProps, faceProps, promptViewModel)
        assertSame(authControllerUi, phoneAuthControllerUiManager.getAuthControllerUi())
    }

    @Test
    fun testOnConfigurationChanged_recreatesView_whenPromptViewModelNull() {
        // Call configuration changed without calling create first (mPromptViewModel is null)
        phoneAuthControllerUiManager.onConfigurationChanged(config, fpProps, faceProps)

        // Should call provider to get it
        verify(promptViewModelProvider).get()
        verify(authContainerViewFactory).create(config, fpProps, faceProps, promptViewModel)
        assertSame(authControllerUi, phoneAuthControllerUiManager.getAuthControllerUi())
    }

    @Test
    fun testShow_delegatesToView() {
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)
        phoneAuthControllerUiManager.show(windowManager)

        verify(authControllerUi).show(windowManager)
    }

    @Test
    fun testShow_doesNotCrashIfViewNull() {
        // Do not call create
        phoneAuthControllerUiManager.show(windowManager)
        // Should not crash, just log error
    }

    @Test
    fun testDismiss_delegatesToView() {
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)
        phoneAuthControllerUiManager.dismiss(true)

        verify(authControllerUi).dismiss(true)
    }

    @Test
    fun testDismiss_doesNotCrashIfViewNull() {
        phoneAuthControllerUiManager.dismiss(true)
    }

    @Test
    fun testReset_clearsViewAndViewModel() {
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)
        phoneAuthControllerUiManager.reset()

        assertNull(phoneAuthControllerUiManager.getAuthControllerUi())

        // If we call onConfigurationChanged now, it should get viewModel from provider again
        // because it was reset
        phoneAuthControllerUiManager.onConfigurationChanged(config, fpProps, faceProps)
        verify(promptViewModelProvider, times(2)).get()
    }

    @Test
    fun testOnOrientationChanged_delegatesToView() {
        phoneAuthControllerUiManager.createAuthControllerUi(config, fpProps, faceProps)
        phoneAuthControllerUiManager.onOrientationChanged()

        verify(authControllerUi).onOrientationChanged()
    }

    @Test
    fun testOnOrientationChanged_doesNotCrashIfViewNull() {
        phoneAuthControllerUiManager.onOrientationChanged()
    }
}
