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

package com.android.settingslib.spaprivileged.template.preference

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.android.settingslib.spa.widget.preference.ListPreferenceModel
import com.android.settingslib.spaprivileged.model.enterprise.BlockedByAdmin
import com.android.settingslib.spaprivileged.model.enterprise.BlockedByEcm
import com.android.settingslib.spaprivileged.model.enterprise.RestrictedMode
import com.android.settingslib.spaprivileged.model.enterprise.Restrictions
import com.android.settingslib.spaprivileged.model.enterprise.RestrictionsProviderFactory
import com.android.settingslib.spaprivileged.model.enterprise.rememberRestrictedMode

internal class RestrictedRadioPreferenceModel(
    model: ListPreferenceModel,
    private val restrictedMode: RestrictedMode?,
    private val ifBlockedByAdminOverrideSelectedIdTo: Int?,
) : ListPreferenceModel {
    override val title = model.title
    override val options = model.options
    override val selectedId =
        if (restrictedMode is BlockedByAdmin && ifBlockedByAdminOverrideSelectedIdTo != null) {
            mutableIntStateOf(ifBlockedByAdminOverrideSelectedIdTo)
        } else {
            model.selectedId
        }
    override val onIdSelected = model.onIdSelected

    // Instead of overriding onIdSelected with a restricted mode, we rely on the parent Box wrapper
    // intercepting the click events entirely because we set enabled to false if restricted.
    override val enabled = restrictedMode.restrictEnabled(model.enabled)

    @Composable
    fun RestrictionWrapper(content: @Composable () -> Unit) {
        when (restrictedMode) {
            is BlockedByAdmin -> {
                Box {
                    content()
                    Box(
                        Modifier
                            .matchParentSize()
                            .clickable(
                                role = Role.Button,
                                onClick = { restrictedMode.sendShowAdminSupportDetailsIntent() },
                            )
                    )
                }
            }

            is BlockedByEcm -> {
                Box {
                    content()
                    Box(
                        Modifier
                            .matchParentSize()
                            .clickable(
                                role = Role.Button,
                                onClick = { restrictedMode.showRestrictedSettingsDetails() },
                            )
                    )
                }
            }

            else -> {
                content()
            }
        }
    }

    companion object {
        @Composable
        fun RestrictedRadioWrapper(
            model: ListPreferenceModel,
            restrictedMode: RestrictedMode?,
            ifBlockedByAdminOverrideSelectedIdTo: Int? = null,
            content: @Composable (ListPreferenceModel) -> Unit,
        ) {
            val restrictedRadioPreferenceModel =
                remember(restrictedMode, model, ifBlockedByAdminOverrideSelectedIdTo) {
                    RestrictedRadioPreferenceModel(
                        model = model,
                        restrictedMode = restrictedMode,
                        ifBlockedByAdminOverrideSelectedIdTo = ifBlockedByAdminOverrideSelectedIdTo,
                    )
                }
            restrictedRadioPreferenceModel.RestrictionWrapper {
                content(restrictedRadioPreferenceModel)
            }
        }

        @Composable
        fun RestrictionsProviderFactory.RestrictedRadioWrapper(
            model: ListPreferenceModel,
            restrictions: Restrictions,
            ifBlockedByAdminOverrideSelectedIdTo: Int? = null,
            content: @Composable (ListPreferenceModel) -> Unit,
        ) {
            RestrictedRadioWrapper(
                model = model,
                restrictedMode = rememberRestrictedMode(restrictions).value,
                ifBlockedByAdminOverrideSelectedIdTo = ifBlockedByAdminOverrideSelectedIdTo,
                content = content,
            )
        }
    }
}
