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

package com.android.server.inputmethod

import android.content.ComponentName
import android.os.RemoteException
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.util.ArrayMap
import android.view.Display.DEFAULT_DISPLAY
import android.view.inputmethod.Flags.FLAG_IME_SWITCHER_BUTTON_IN_NAVBAR_SETTING
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.verify
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

/**
 * Test class for [InputMethodManagerService] to verify System UI interactions.
 */
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_IME_SWITCHER_BUTTON_IN_NAVBAR_SETTING)
class InputMethodManagerServiceSystemUiTest : InputMethodManagerServiceTestBase() {

    @Rule
    @JvmField
    val setFlagsRule = SetFlagsRule()
    private lateinit var mInitialSettings: InputMethodSettings

    @Before
    @Throws(RemoteException::class)
    override fun setUp() {
        SecureSettingsWrapper.startTestMode()
        super.setUp()

        mInitialSettings = InputMethodSettingsRepository.get(mUserId)

        synchronized(ImfLock::class.java) {
            whenever(mMockInputMethodBindingController.curToken).thenReturn(mWindowToken)
            whenever(mMockInputMethodBindingController.curImeId).thenReturn(TEST_SELECTED_IME_ID)
        }
    }

    @After
    override fun tearDown() {
        super.tearDown()
        SecureSettingsWrapper.endTestMode()
        InputMethodSettingsRepository.put(mUserId, mInitialSettings)
    }

    /**
     * Prepares the mock [InputMethodSettings] with the given IME configurations.
     *
     * @param subtypeConfigs a list of subtype configurations, where each element is a list of
     *                       booleans representing whether each subtype is auxiliary.
     * @param switcherButtonInNavBarEnabled whether the IME switcher button is enabled in the navbar.
     */
    private fun prepareInputMethodSettingsWithSubtypes(
        subtypeConfigs: List<List<Boolean>>, switcherButtonInNavBarEnabled: Boolean = true
    ) {
        val map = ArrayMap<String, InputMethodInfo>()
        for ((index, subtypesConfig) in subtypeConfigs.withIndex()) {
            val cn = ComponentName("com.android.test.ime$index", ".InputMethod")
            val subtypes = subtypesConfig.map { isAux ->
                InputMethodSubtype.InputMethodSubtypeBuilder()
                    .setIsAuxiliary(isAux)
                    .setSubtypeId(map.size * 10 + index)
                    .build()
            }
            val imi = TestUtils.createFakeInputMethodInfo(cn, ArrayList(subtypes))
            map[cn.flattenToShortString()] = imi
        }

        val inputMethodMap = InputMethodMap.of(map)
        val settings = spy(InputMethodSettings.create(inputMethodMap, mUserId))

        doReturn(ArrayList(map.values)).whenever(settings)
            .getEnabledInputMethodListWithFilter(anyOrNull())
        doReturn(switcherButtonInNavBarEnabled).whenever(settings).isImeSwitcherButtonInNavBarEnabled

        for (imi in map.values) {
            val subtypes = (0 until imi.subtypeCount).map { imi.getSubtypeAt(it) }
            doReturn(subtypes).whenever(settings)
                .getEnabledInputMethodSubtypeList(eq(imi), anyBoolean())
        }

        InputMethodSettingsRepository.put(mUserId, settings)
    }

    private fun verifyStatusBarManagerCall(imeSwitcherButtonVisible: Boolean) {
        // Since updateImeWindowStatus is asynchronous and posts to the service thread,
        // we wrap the verification in runWithScissors to ensure it executes after the update.
        mServiceThread.threadHandler.runWithScissors({
            synchronized(ImfLock::class.java) {
                verify(mMockStatusBarManagerInternal).setImeWindowStatus(
                    eq(DEFAULT_DISPLAY), anyInt(), anyInt(), eq(imeSwitcherButtonVisible)
                )
            }
        }, 0)
    }

    @Test
    fun testImeSwitcherButtonInNavbarOneImeAvailable() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false))
        )

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = false)
    }

    @Test
    fun testImeSwitcherButtonInNavbarMultipleSubtypesOneIme() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false, false))
        )

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = true)
    }

    @Test
    fun testImeSwitcherButtonInNavbarMultipleImesEachOneSubtype() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false), listOf(false))
        )

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = true)
    }

    @Test
    fun testImeSwitcherButtonInNavbarDisabled() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false, false), listOf(false)),
            switcherButtonInNavBarEnabled = false
        )

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = false)
    }

    @Test
    fun testImeSwitcherButtonHiddenWhenMenuIsShowing() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false), listOf(false), listOf(false))
        )

        mInputMethodManagerService.getUserData(mUserId).mImeSwitcherMenuVisible = true

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = false)
    }

    @Test
    fun testImeSwitcherButtonHiddenWhenSwitchingIme() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false), listOf(false), listOf(false))
        )

        synchronized(ImfLock::class.java) {
            whenever(mMockInputMethodBindingController.curImeId).thenReturn("other.ime.id")
        }

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = false)
    }

    @Test
    fun testImeSwitcherButtonHiddenWhenKeyguardIsSecure() {
        prepareInputMethodSettingsWithSubtypes(
            subtypeConfigs = listOf(listOf(false), listOf(false), listOf(false))
        )

        whenever(mMockWindowManagerInternal.isKeyguardShowingAndNotOccluded).thenReturn(true)
        whenever(mMockWindowManagerInternal.isKeyguardSecure(mUserId)).thenReturn(true)

        InputMethodManagerInternal.get()
            .updateImeWindowStatus(/* disableImeIcon= */ false, DEFAULT_DISPLAY)

        verifyStatusBarManagerCall(imeSwitcherButtonVisible = false)
    }
}
