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

package com.android.systemui.notifications.stack.emptyshade.ui.composable

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.notifications.stack.emptyshade.ui.model.IconMessageModel
import com.android.systemui.notifications.stack.emptyshade.ui.viewmodel.EmptyShadeViewModel
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class EmptyShadeContentTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val defaultIcon =
        Icon.Resource(resId = android.R.drawable.ic_delete, contentDescription = null)

    @Test
    fun emptyShadeContent_onClick_triggersCallback() {
        val message = "No notifications"

        val viewModel =
            FakeEmptyShadeViewModel(
                uiState = IconMessageModel(icon = defaultIcon, message = Text.Loaded(message))
            )
        val viewModelFactory =
            object : EmptyShadeViewModel.Factory {
                override fun create(): EmptyShadeViewModel = viewModel
            }

        composeTestRule.setContent {
            EmptyShadeContentImpl()
                .Content(viewModelFactory = viewModelFactory, modifier = Modifier)
        }

        composeTestRule.onNodeWithText(message).assertIsDisplayed().performClick()

        assertThat(viewModel.clickedTarget).isNotNull()
    }

    @Test
    fun emptyShadeContentImpl_updatesWithConfiguration() {
        var localeConfiguration by mutableStateOf(createLocaleConfig(Locale.US))

        val usText = "No notifications"
        val frText = "Pas de notifications"
        val deText = "Keine Benachrichtigungen"

        val localizedMessage =
            Text.Resolvable(data = Unit) { ctx, _ ->
                when (ctx.resources.configuration.locales[0]) {
                    Locale.FRANCE -> frText
                    Locale.GERMANY -> deText
                    else -> usText
                }
            }

        val viewModel =
            FakeEmptyShadeViewModel(
                uiState = IconMessageModel(icon = defaultIcon, message = localizedMessage)
            )

        val viewModelFactory =
            object : EmptyShadeViewModel.Factory {
                override fun create(): EmptyShadeViewModel = viewModel
            }

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalConfiguration provides localeConfiguration,
                LocalContext provides context,
            ) {
                EmptyShadeContentImpl()
                    .Content(viewModelFactory = viewModelFactory, modifier = Modifier)
            }
        }

        // Initially in US locale
        composeTestRule.onNodeWithText(usText).assertIsDisplayed()

        // WHEN locale configuration changes to France
        localeConfiguration =
            createLocaleConfig(Locale.FRANCE).also {
                context.resources.configuration.updateFrom(it)
            }

        // THEN the localized text updates to French
        composeTestRule.onNodeWithText(frText).assertIsDisplayed()

        // WHEN locale configuration changes to German
        localeConfiguration =
            createLocaleConfig(Locale.GERMANY).also {
                context.resources.configuration.updateFrom(it)
            }

        // THEN the localized text updates to German
        composeTestRule.onNodeWithText(deText).assertIsDisplayed()
    }

    private fun createLocaleConfig(locale: Locale) =
        Configuration(context.resources.configuration).apply { setLocale(locale) }

    private class FakeEmptyShadeViewModel(
        override val uiState: IconMessageModel,
        private val onClicked: (Expandable) -> Unit = {},
    ) : EmptyShadeViewModel {
        var clickedTarget: Expandable? = null
            private set

        override fun onEmptyShadeClicked(target: Expandable) {
            clickedTarget = target
            onClicked(target)
        }
    }
}
