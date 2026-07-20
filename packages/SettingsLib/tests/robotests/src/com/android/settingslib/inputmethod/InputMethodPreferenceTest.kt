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

package com.android.settingslib.inputmethod

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.LayoutInflater
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodSubtype
import android.widget.LinearLayout
import androidx.preference.PreferenceViewHolder
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.R
import com.android.settingslib.flags.Flags
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameters
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.RobolectricTestParameterInjector
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestParameterInjector::class)
class InputMethodPreferenceTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var context: Context
    private lateinit var spyResources: Resources
    private lateinit var onSaveListener: InputMethodPreference.OnSavePreferenceListener
    private var originalUiModeType: Int = Configuration.UI_MODE_TYPE_UNDEFINED

    @Before
    fun setUp() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        spyResources = spy(appContext.resources)
        doReturn(arrayOf(SUPPORTED_SERVICE_PACKAGE_NAME))
            .`when`(spyResources)
            .getStringArray(R.array.config_supportedImePackageNames)

        context = spy(appContext)
        doReturn(spyResources).`when`(context).resources

        onSaveListener = mock(InputMethodPreference.OnSavePreferenceListener::class.java)
        originalUiModeType = context.uiModeType
    }

    @After
    fun tearDown() {
        context.uiModeType = originalUiModeType
        reset(context, spyResources)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_disablesWithoutWarns_whenFlagEnabled(
        @TestParameter isSystem: Boolean,
        @TestParameter isUnsupportedWarnEnabled: Boolean,
        @TestParameter isConfiguredAsSupported: Boolean,
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_disablesWithoutWarns(
            isSystem,
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
            isDirectBootAware,
            isTv,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_disablesWithoutWarns_whenFlagDisabled(
        @TestParameter isSystem: Boolean,
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_disablesWithoutWarns(
            isSystem = isSystem,
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
            isDirectBootAware = isDirectBootAware,
            isTv = isTv,
        )

    private fun onPreferenceChange_disablesWithoutWarns(
        isSystem: Boolean,
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi = createInputMethodInfo(isSystem, isConfiguredAsSupported, isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = true

        assertThat(pref.onPreferenceChange(pref, false)).isFalse()

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    // 3 x 3 parameter combinations for:
    // (isUnsupportedWarnEnabled, isConfiguredAsSupported) =
    //         (true, true), (false, true), (false, false)}
    // x {(isDirectBootAware, isTv) =
    //         (true, false), (true, true), (false, true)}
    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: false, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: false, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: false, isTv: true}"
    )
    fun onPreferenceChange_enablesWithoutWarns_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) =
        onPreferenceChange_enablesWithoutWarns(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
            isDirectBootAware,
            isTv,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesWithoutWarns_whenFlagDisabled(
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) =
        onPreferenceChange_enablesWithoutWarns(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
            isDirectBootAware = isDirectBootAware,
            isTv = isTv,
        )

    private fun onPreferenceChange_enablesWithoutWarns(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled_whenFlagDisabled() =
        onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed_whenFlagDisabled() =
        onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        dismiss(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_enablesAfterDirectBootWarnOkayed_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_enablesAfterDirectBootWarnOkayed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_enablesAfterDirectBootWarnOkayed_whenFlagDisabled() =
        onPreferenceChange_enablesAfterDirectBootWarnOkayed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_enablesAfterDirectBootWarnOkayed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled_whenFlagEnabled(
        @TestParameter isUnsupportedWarnEnabled: Boolean,
        @TestParameter isConfiguredAsSupported: Boolean,
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
            isDirectBootAware,
            isTv,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled_whenFlagDisabled(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
            isDirectBootAware,
            isTv,
        )

    private fun onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(isSystem = false, isConfiguredAsSupported, isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickCancel(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed_whenFlagEnabled(
        @TestParameter isUnsupportedWarnEnabled: Boolean,
        @TestParameter isConfiguredAsSupported: Boolean,
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
            isDirectBootAware,
            isTv,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed_whenFlagDisabled(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
            isDirectBootAware,
            isTv,
        )

    private fun onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(isSystem = false, isConfiguredAsSupported, isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        dismiss(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    // 3 x 3 parameter combinations for:
    // (isUnsupportedWarnEnabled, isConfiguredAsSupported) =
    //         (true, true), (false, true), (false, false)}
    // x {(isDirectBootAware, isTv) =
    //         (true, false), (true, true), (false, true)}
    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: true, isTv: false}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: true, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true, isDirectBootAware: false, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true, isDirectBootAware: false, isTv: true}"
    )
    @TestParameters(
        "{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false, isDirectBootAware: false, isTv: true}"
    )
    fun onPreferenceChange_enablesAfterSecurityWarnOkayed_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) =
        onPreferenceChange_enablesAfterSecurityWarnOkayed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
            isDirectBootAware,
            isTv,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesAfterSecurityWarnOkayed_whenFlagDisabled(
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) =
        onPreferenceChange_enablesAfterSecurityWarnOkayed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
            isDirectBootAware,
            isTv,
        )

    private fun onPreferenceChange_enablesAfterSecurityWarnOkayed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled_whenFlagDisabled() =
        onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed_whenFlagDisabled() =
        onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        dismiss(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: false}")
    @TestParameters("{isUnsupportedWarnEnabled: false, isConfiguredAsSupported: true}")
    @TestParameters("{isUnsupportedWarnEnabled: true, isConfiguredAsSupported: true}")
    fun onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed_whenFlagEnabled(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) =
        onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed(
            isUnsupportedWarnEnabled,
            isConfiguredAsSupported,
        )

    @Test
    @DisableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed_whenFlagDisabled() =
        onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed(
            isUnsupportedWarnEnabled = false,
            isConfiguredAsSupported = true,
        )

    private fun onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed(
        isUnsupportedWarnEnabled: Boolean,
        isConfiguredAsSupported: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(isUnsupportedWarnEnabled)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = isConfiguredAsSupported,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterUnsupportedWarnCancelled(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickCancel(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterUnsupportedWarnDismissed(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        dismiss(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesAfterUnsupportedWarnOkayed(
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterUnsupportedWarnOkayedDirectBootWarnCancelled() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertUnsupportedWarnDialogShown(context))
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterUnsupportedWarnOkayedDirectBootWarnDismissed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertUnsupportedWarnDialogShown(context))
        dismiss(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_enablesAfterUnsupportedAndDirectBootWarnsOkayed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = true,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertUnsupportedWarnDialogShown(context))
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedUnsupportedWarnCancelled(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickCancel(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedUnsupportedWarnDismissed(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        dismiss(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesAfterSecurityAndUnsupportedWarnsOkayed(
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = isDirectBootAware,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertUnsupportedWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityAndUnsupportedWarnsOkayedDirectBootWarnCancelled() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertUnsupportedWarnDialogShown(context))
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_remainsDisabledAfterSecurityAndUnsupportedWarnsOkayedDirectBootWarnDismissed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertUnsupportedWarnDialogShown(context))
        dismiss(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_WARN_DIALOGS_FOR_UNSUPPORTED_IMES)
    fun onPreferenceChange_enablesAfterSecurityAndUnsupportedAndDirectBootWarnsOkayed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        context.resources.setUnsupportedImeWarnDialogEnabled(true)
        val imi =
            createInputMethodInfo(
                isSystem = false,
                isConfiguredAsSupported = false,
                isDirectBootAware = false,
            )
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertUnsupportedWarnDialogShown(context))
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    companion object {
        private const val TITLE = "Test IME"
        private const val APP_PACKAGE_NAME = "com.android.test.ime"
        private const val UNSUPPORTED_SERVICE_PACKAGE_NAME = "com.android.test.ime.unsupported"
        private const val SUPPORTED_SERVICE_PACKAGE_NAME = "com.android.test.ime.supported"

        private var Context.uiModeType: Int
            get() = this.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
            set(value) {
                val config = this.resources.configuration
                config.uiMode =
                    (config.uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or value
            }

        private fun deriveUiModeType(isTv: Boolean): Int {
            return if (isTv) Configuration.UI_MODE_TYPE_TELEVISION
            else Configuration.UI_MODE_TYPE_NORMAL
        }

        private fun Resources.setUnsupportedImeWarnDialogEnabled(enabled: Boolean = true) {
            doReturn(enabled).`when`(this).getBoolean(R.bool.config_enableUnsupportedImeWarnDialog)
        }

        private fun createInputMethodInfo(
            isSystem: Boolean,
            isConfiguredAsSupported: Boolean,
            isDirectBootAware: Boolean,
        ): InputMethodInfo {
            val resolveInfo =
                ResolveInfo().apply {
                    serviceInfo =
                        ServiceInfo().apply {
                            packageName =
                                if (isConfiguredAsSupported) SUPPORTED_SERVICE_PACKAGE_NAME
                                else UNSUPPORTED_SERVICE_PACKAGE_NAME
                            name = "TestIme"
                            directBootAware = isDirectBootAware
                            applicationInfo =
                                ApplicationInfo().apply {
                                    packageName = APP_PACKAGE_NAME
                                    enabled = true
                                    flags = flags.let {
                                        if (isSystem) it or ApplicationInfo.FLAG_SYSTEM
                                        else it and ApplicationInfo.FLAG_SYSTEM.inv()
                                    }
                                }
                        }
                }

            return InputMethodInfo(
                resolveInfo,
                /* isAuxIme= */ false,
                "SettingsActivity",
                listOf(
                    InputMethodSubtype.InputMethodSubtypeBuilder()
                        .setIsAsciiCapable(true)
                        .setSubtypeLocale("en_US")
                        .build()
                ),
                /* isDefaultResId= */ 0,
                /* forceDefault= */ true,
            )
        }

        private fun createPref(
            inputMethodInfo: InputMethodInfo,
            context: Context,
            onSaveListener: InputMethodPreference.OnSavePreferenceListener,
        ): InputMethodPreference {
            val pref =
                InputMethodPreference(
                    context,
                    inputMethodInfo,
                    TITLE,
                    /* isAllowedByOrganization= */ true,
                    onSaveListener,
                    UserHandle.myUserId(),
                )
            bindPreferenceViewHolder(pref)
            return pref
        }

        private fun bindPreferenceViewHolder(pref: InputMethodPreference) {
            val inflater = LayoutInflater.from(pref.context)
            val holder =
                PreferenceViewHolder.createInstanceForTests(
                    inflater.inflate(
                        com.android.settingslib.widget.preference.twotarget.R.layout
                            .preference_two_target,
                        null,
                    )
                )
            val widgetView = holder.itemView.findViewById<LinearLayout>(android.R.id.widget_frame)
            inflater.inflate(
                androidx.preference.R.layout.preference_widget_switch_compat,
                widgetView,
                true,
            )
            pref.onBindViewHolder(holder)
        }

        private fun clickOk(dialog: AlertDialog) {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            ShadowLooper.idleMainLooper()
        }

        private fun clickCancel(dialog: AlertDialog) {
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            ShadowLooper.idleMainLooper()
        }

        private fun dismiss(dialog: AlertDialog) {
            dialog.cancel()
            ShadowLooper.idleMainLooper()
        }

        private fun assertNoDialogsShown() {
            val latestDialog = ShadowAlertDialog.getLatestAlertDialog()
            assertWithMessage("Expected no dialogs to be shown")
                .that(latestDialog == null || !latestDialog.isShowing)
                .isTrue()
        }

        private fun assertSecurityWarnDialogShown(context: Context): AlertDialog {
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertThat(dialog).isNotNull()
            assertThat(dialog.isShowing).isTrue()

            val shadowDialog = Shadows.shadowOf(dialog)
            assertThat(shadowDialog.title.toString())
                .isEqualTo(context.getString(android.R.string.dialog_alert_title))
            assertThat(shadowDialog.message.toString())
                .isEqualTo(context.getString(R.string.ime_security_warning, APP_PACKAGE_NAME))
            assertThat(dialog.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
                .isEqualTo(context.getString(android.R.string.ok))
            assertThat(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString())
                .isEqualTo(context.getString(android.R.string.cancel))

            return dialog
        }

        private fun assertUnsupportedWarnDialogShown(context: Context): AlertDialog {
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertThat(dialog).isNotNull()
            assertThat(dialog.isShowing).isTrue()

            val shadowDialog = Shadows.shadowOf(dialog)
            assertThat(shadowDialog.title.toString())
                .isEqualTo(context.getString(R.string.ime_unsupported_warning_dialog_title, TITLE))
            assertThat(shadowDialog.message.toString())
                .isEqualTo(context.getString(R.string.ime_unsupported_warning_dialog_message))
            assertThat(dialog.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
                .isEqualTo(
                    context.getString(
                        R.string.ime_unsupported_warning_dialog_turn_on_anyway_button_label
                    )
                )
            assertThat(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString())
                .isEqualTo(context.getString(android.R.string.cancel))

            return dialog
        }

        private fun assertDirectBootWarnDialogShown(context: Context): AlertDialog {
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertThat(dialog).isNotNull()
            assertThat(dialog.isShowing).isTrue()

            val shadowDialog = Shadows.shadowOf(dialog)
            assertThat(shadowDialog.message.toString())
                .isEqualTo(context.getString(R.string.direct_boot_unaware_dialog_message))
            assertThat(dialog.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
                .isEqualTo(context.getString(android.R.string.ok))
            assertThat(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString())
                .isEqualTo(context.getString(android.R.string.cancel))

            return dialog
        }
    }
}
