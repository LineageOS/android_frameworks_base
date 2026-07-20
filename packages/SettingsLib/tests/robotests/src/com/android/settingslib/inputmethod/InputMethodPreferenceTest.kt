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
import android.os.UserHandle
import android.view.LayoutInflater
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodSubtype
import android.widget.LinearLayout
import androidx.preference.PreferenceViewHolder
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.R
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameters
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.RobolectricTestParameterInjector
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestParameterInjector::class)
class InputMethodPreferenceTest {

    private lateinit var context: Context
    private lateinit var onSaveListener: InputMethodPreference.OnSavePreferenceListener
    private var originalUiModeType: Int = Configuration.UI_MODE_TYPE_UNDEFINED

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        onSaveListener = mock(InputMethodPreference.OnSavePreferenceListener::class.java)
        originalUiModeType = context.uiModeType
    }

    @After
    fun tearDown() {
        context.uiModeType = originalUiModeType
    }

    @Test
    fun onPreferenceChange_disablesWithoutWarns(
        @TestParameter isSystem: Boolean,
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        val imi = createInputMethodInfo(isSystem, isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = true

        assertThat(pref.onPreferenceChange(pref, false)).isFalse()

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesWithoutWarns(isDirectBootAware: Boolean, isTv: Boolean) {
        context.uiModeType = deriveUiModeType(isTv)
        val imi = createInputMethodInfo(isSystem = true, isDirectBootAware = isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnCancelled() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = true, isDirectBootAware = false)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterDirectBootWarnDismissed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = true, isDirectBootAware = false)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        dismiss(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verifyNoMoreInteractions(onSaveListener)
    }

    @Test
    fun onPreferenceChange_enablesAfterDirectBootWarnOkayed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = true, isDirectBootAware = false)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnCancelled(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickCancel(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnDismissed(
        @TestParameter isDirectBootAware: Boolean,
        @TestParameter isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        dismiss(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    @TestParameters("{isDirectBootAware: true, isTv: false}")
    @TestParameters("{isDirectBootAware: true, isTv: true}")
    @TestParameters("{isDirectBootAware: false, isTv: true}")
    fun onPreferenceChange_enablesAfterSecurityWarnOkayed(
        isDirectBootAware: Boolean,
        isTv: Boolean,
    ) {
        context.uiModeType = deriveUiModeType(isTv)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = isDirectBootAware)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnCancelled() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = false)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickCancel(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isFalse()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    @Test
    fun onPreferenceChange_remainsDisabledAfterSecurityWarnOkayedDirectBootWarnDismissed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = false)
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
    fun onPreferenceChange_enablesAfterSecurityAndDirectBootWarnsOkayed() {
        context.uiModeType = deriveUiModeType(isTv = false)
        val imi = createInputMethodInfo(isSystem = false, isDirectBootAware = false)
        val pref = createPref(imi, context, onSaveListener)
        pref.isChecked = false

        assertThat(pref.onPreferenceChange(pref, true)).isFalse()
        clickOk(assertSecurityWarnDialogShown(context))
        clickOk(assertDirectBootWarnDialogShown(context))

        assertNoDialogsShown()
        assertThat(pref.isChecked).isTrue()
        verify(onSaveListener).onSaveInputMethodPreference(pref)
    }

    companion object {
        private const val APP_PACKAGE_NAME = "com.android.test.ime"
        private const val SERVICE_PACKAGE_NAME = "com.android.test.ime.service"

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

        private fun createInputMethodInfo(
            isSystem: Boolean,
            isDirectBootAware: Boolean,
        ): InputMethodInfo {
            val resolveInfo =
                ResolveInfo().apply {
                    serviceInfo =
                        ServiceInfo().apply {
                            packageName = SERVICE_PACKAGE_NAME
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
                    "Test IME",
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
