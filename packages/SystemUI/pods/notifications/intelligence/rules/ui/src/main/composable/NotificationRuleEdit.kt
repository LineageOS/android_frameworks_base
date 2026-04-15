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

package com.android.systemui.notifications.intelligence.rules.ui.composable

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.android.systemui.notifications.intelligence.rules.shared.model.DraftRuleModel
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.NotificationRuleEditViewModel
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RuleDisplayModel
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RulesScreenViewState
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.TextStyles
import com.android.systemui.res.R

/**
 * A composable rendering a page to edit a specific notification rule.
 *
 * This is still a work-in-progress.
 *
 * @param onDismissRuleEditScreen invoked when the user dismisses this current screen.
 * @param onEnterEditField invoked when the user starts editing a particular field of the rule.
 * @param onExitEditField invoked when the user finishes editing a particular field of the rule.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationRuleEdit(
    viewModel: NotificationRuleEditViewModel,
    onDismissRuleEditScreen: () -> Unit,
    onEnterEditField: (RulesScreenViewState.EditField) -> Unit,
    onExitEditField: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(viewModel) { onDispose { viewModel.cleanUp() } }
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]

    val addFieldOptions: List<RulesScreenViewState.EditField> =
        buildAddFieldOptions(viewModel, onExitEditField = onExitEditField)
    var isAddFieldDialogShowing by remember { mutableStateOf(false) }
    var addFieldDialogYOffset by remember { mutableStateOf<Float?>(null) }

    val textStyles = rememberTextStyles()
    val textSize = textStyles.defaultStyle.fontSize
    val ruleDisplay: RuleDisplayModel =
        remember(viewModel, viewModel.rule, onEnterEditField, onExitEditField, resources, locale) {
            viewModel.buildRuleText(
                onEnterEditField = onEnterEditField,
                onExitEditField = onExitEditField,
                resources = resources,
                locale = locale,
            )
        }
    val text =
        remember(ruleDisplay.textChunks, textStyles) {
            buildAnnotatedString(ruleDisplay.textChunks, textStyles)
        }
    val inlineTextContent =
        remember(ruleDisplay.textChunks, textStyles) {
            buildInlineContentMap(
                ruleDisplay.textChunks,
                appIcon = { AppIcon(it, viewModel::loadAppIcon) },
                personIcon = {
                    val iconSizeDp = with(LocalDensity.current) { textSize.toDp() }
                    PersonIcon(
                        it,
                        iconSizeDp,
                        viewModel::loadContactBitmapFromUri,
                        viewModel::loadAppIcon,
                    )
                },
                textSize = textSize,
            )
        }

    BackHandler(enabled = true, onBack = onDismissRuleEditScreen)

    Box(modifier = modifier.padding(contentPadding)) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    // Don't apply the horizontal padding on the full `Box` so that the add field
                    // dialog & scrim reach the edges
                    .padding(horizontal = NotificationRules.Dimensions.PageHorizontalPadding)
        ) {
            Header(
                title =
                    if (viewModel.rule is DraftRuleModel.New) {
                        stringResource(R.string.notification_rules_create_new_title)
                    } else {
                        stringResource(R.string.notification_rules_edit)
                    },
                onDismissRequest = onDismissRuleEditScreen,
            )

            Row(modifier = Modifier.fillMaxWidth()) {
                EditableAction(
                    action = viewModel.rule.action,
                    onEnterEditField = onEnterEditField,
                    onActionSaved = { newAction ->
                        viewModel.rule = viewModel.rule.copyDraft(action = newAction)
                    },
                )

                if (addFieldOptions.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                    AddButton(
                        addFieldOptions = addFieldOptions,
                        onClick = { isAddFieldDialogShowing = true },
                        modifier =
                            Modifier.onGloballyPositioned { coordinates ->
                                // Position the dialog just below the add button
                                addFieldDialogYOffset =
                                    coordinates.positionInRoot().y + coordinates.size.height
                            },
                    )
                }
            }

            Text(
                text = text,
                inlineContent = inlineTextContent,
                color = MaterialTheme.colorScheme.onSurface,
                style = textStyles.defaultStyle,
            )

            if (viewModel.isErrorVisible) {
                ErrorMessage(
                    modifier = Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally)
                )
            }

            SaveRuleButton(
                // Only let the user save the rule once all ambiguous values have been fixed.
                isEnabled = !viewModel.rule.hasAmbiguousValues,
                isRuleNew = viewModel.rule is DraftRuleModel.New,
                onClick = { viewModel.saveRule() },
                modifier = Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally),
            )
        }

        if (isAddFieldDialogShowing) {
            // Dim the rest of the rules page with a scrim
            AddFieldDialogScrim(dismissAddFieldDialog = { isAddFieldDialogShowing = false })

            AddFieldDialog(
                options = addFieldOptions,
                onDismissRequest = { isAddFieldDialogShowing = false },
                onOptionSelected = { editField -> onEnterEditField(editField) },
                modifier =
                    Modifier.align(Alignment.TopEnd).offset {
                        IntOffset(
                            x = -24.dp.toPx().toInt(),
                            y = addFieldDialogYOffset?.toInt() ?: 0,
                        )
                    },
            )
        }
    }
}

@Composable
private fun AddFieldDialogScrim(dismissAddFieldDialog: () -> Unit) {
    Box(
        modifier =
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)).clickable {
                dismissAddFieldDialog()
            }
    )
}

/** Renders a '+' button letting users add additional fields to the rule. */
@Composable
private fun AddButton(
    addFieldOptions: List<RulesScreenViewState.EditField>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    check(addFieldOptions.isNotEmpty())
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clickable(onClickLabel = stringResource(R.string.add), onClick = onClick)
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * Builds a list of filter and condition fields that can be added to the rule. Only includes types
 * that *aren't* present in the rule yet. (Types that *are* present can be edited by clicking their
 * text.)
 */
private fun buildAddFieldOptions(
    viewModel: NotificationRuleEditViewModel,
    onExitEditField: () -> Unit,
): List<RulesScreenViewState.EditField> {
    return mutableListOf<RulesScreenViewState.EditField>().apply {
        if (viewModel.rule.filter.people == null) {
            add(
                RulesScreenViewState.EditField.People(
                    onPeopleSaved = { newPeople ->
                        viewModel.onPeopleSaved(newPeople, onExitEditField)
                    },
                    viewModel = viewModel,
                )
            )
        }
        if (viewModel.rule.filter.includedApps == null) {
            add(
                RulesScreenViewState.EditField.Apps(
                    viewModel = viewModel,
                    onAppsSaved = { newApps -> viewModel.onAppsSaved(newApps, onExitEditField) },
                )
            )
        }
        if (viewModel.rule.filter.keywords == null) {
            add(
                RulesScreenViewState.EditField.Keywords(
                    viewModel = viewModel,
                    onKeywordsSaved = { newKeywords ->
                        viewModel.onKeywordsSaved(newKeywords, onExitEditField)
                    },
                )
            )
        }
        if (viewModel.rule.conditions.times.isEmpty()) {
            add(
                RulesScreenViewState.EditField.Time(
                    viewModel = viewModel,
                    onTimesSaved = { newTimes -> viewModel.onTimesSaved(newTimes, onExitEditField) },
                )
            )
        }
    }
}

@Composable
private fun SaveRuleButton(
    isEnabled: Boolean,
    isRuleNew: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, enabled = isEnabled, modifier = modifier) {
        Text(
            if (isRuleNew) {
                stringResource(R.string.notification_rules_create_new_rule)
            } else {
                stringResource(R.string.notification_rules_confirm_changes)
            }
        )
    }
}

@Composable
private fun ErrorMessage(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.notification_rules_save_error),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onErrorContainer,
        modifier =
            modifier
                .background(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                )
                .padding(8.dp),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberTextStyles(): TextStyles {
    val defaultStyle = MaterialTheme.typography.titleLargeEmphasized
    val baseValueSpanStyle =
        SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Bold)
    val specified = baseValueSpanStyle.copy(color = MaterialTheme.colorScheme.primary)
    val ambiguous = baseValueSpanStyle.copy(color = MaterialTheme.colorScheme.error)

    return remember(defaultStyle, specified, ambiguous) {
        TextStyles(
            defaultStyle = defaultStyle,
            specifiedValueSpanStyle = specified,
            ambiguousValueSpanStyle = ambiguous,
        )
    }
}
