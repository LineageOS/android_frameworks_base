/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.hardware.input.test.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.android.hardware.input.test.app.R
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.AppActionConfig
import com.android.hardware.input.test.app.ui.theme.AppDimensions
import com.android.hardware.input.test.app.ui.theme.AppStyles
import com.android.hardware.input.test.app.ui.theme.AppStyles.inputField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppInfo(val label: String, val packageName: String, val activityName: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionScreen(
    supportedActions: List<ActionOption>,
    onSave: (ActionOption, AppActionConfig?) -> Unit,
    onBack: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedAction by remember { mutableStateOf<ActionOption?>(null) }
    var packageName by remember { mutableStateOf("") }
    var activityName by remember { mutableStateOf("") }
    var intentAction by remember { mutableStateOf("Default") }
    var intentActionExpanded by remember { mutableStateOf(false) }
    var intentData by remember { mutableStateOf("") }

    val context = LocalContext.current
    var installedApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val launcherApps =
                pm.queryIntentActivities(intent, 0).mapNotNull { resolveInfo ->
                    val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                    val label = resolveInfo.loadLabel(pm).toString()
                    AppInfo(label, activityInfo.packageName, activityInfo.name)
                }
            val launcherPkgNames = launcherApps.map { it.packageName }.toSet()
            val allPackages =
                pm.getInstalledPackages(0).mapNotNull { packageInfo ->
                    val pkgName = packageInfo.packageName ?: return@mapNotNull null
                    if (launcherPkgNames.contains(pkgName)) return@mapNotNull null
                    val appInfo = packageInfo.applicationInfo ?: return@mapNotNull null
                    val label = pm.getApplicationLabel(appInfo).toString()
                    AppInfo(label, pkgName, "")
                }
            installedApps = (launcherApps + allPackages).sortedBy { it.label.lowercase() }
            isLoadingApps = false
        }
    }

    var appSearchText by remember { mutableStateOf("") }
    var appExpanded by remember { mutableStateOf(false) }

    val filteredApps =
        remember(appSearchText, installedApps) {
            if (appSearchText.isEmpty()) installedApps
            else
                installedApps.filter {
                    it.label.contains(appSearchText, ignoreCase = true) ||
                        it.packageName.contains(appSearchText, ignoreCase = true)
                }
        }

    var activityExpanded by remember { mutableStateOf(false) }

    var packageActivities by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoadingActivities by remember { mutableStateOf(false) }

    LaunchedEffect(packageName) {
        if (packageName.isEmpty()) {
            packageActivities = emptyList()
        } else {
            isLoadingActivities = true
            withContext(Dispatchers.IO) {
                packageActivities =
                    try {
                        val pm = context.packageManager
                        val info =
                            pm.getPackageInfo(
                                packageName,
                                android.content.pm.PackageManager.GET_ACTIVITIES,
                            )
                        info.activities?.map { it.name }?.sorted() ?: emptyList()
                    } catch (e: Exception) {
                        emptyList()
                    }
                isLoadingActivities = false
            }
        }
    }

    val filteredActivities =
        remember(activityName, packageActivities) {
            if (activityName.isEmpty()) packageActivities
            else packageActivities.filter { it.contains(activityName, ignoreCase = true) }
        }

    Column(modifier = Modifier.fillMaxSize().background(AppStyles.BackgroundColor())) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(AppStyles.SurfaceColor())
                    .padding(AppDimensions.Spacing()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                )
            }
            Text(
                text = stringResource(R.string.select_action),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = AppDimensions.AppNameFont(),
            )
        }

        val scrollState = rememberScrollState()
        val showActionMenu = expanded && supportedActions.isNotEmpty()
        Column(
            modifier = Modifier.padding(AppDimensions.RowPadding()).verticalScroll(scrollState)
        ) {
            ExposedDropdownMenuBox(
                expanded = showActionMenu,
                onExpandedChange = { expanded = it && supportedActions.isNotEmpty() },
            ) {
                TextField(
                    value =
                        selectedAction?.label ?: stringResource(R.string.choose_action_placeholder),
                    onValueChange = {},
                    readOnly = true,
                    modifier =
                        Modifier.fillMaxWidth()
                            .menuAnchor(
                                type = ExposedDropdownMenuAnchorType.PrimaryEditable,
                                enabled = supportedActions.isNotEmpty(),
                            )
                            .inputField(),
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(showActionMenu) },
                    colors =
                        TextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                )
                ExposedDropdownMenu(
                    expanded = showActionMenu,
                    onDismissRequest = { expanded = false },
                    modifier =
                        Modifier.heightIn(max = dimensionResource(R.dimen.dropdown_max_height))
                            .background(colorResource(R.color.card_border)),
                ) {
                    supportedActions.forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            onClick = {
                                selectedAction = action
                                expanded = false
                            },
                        )
                    }
                }
            }

            if (selectedAction is ActionOption.CustomApp) {
                val showAppMenu = appExpanded && filteredApps.isNotEmpty()
                Spacer(modifier = Modifier.height(AppDimensions.Spacing()))
                ExposedDropdownMenuBox(
                    expanded = showAppMenu,
                    onExpandedChange = { appExpanded = it && filteredApps.isNotEmpty() },
                ) {
                    TextField(
                        value = appSearchText,
                        onValueChange = {
                            appSearchText = it
                            appExpanded = it.isNotEmpty()
                            packageName = it
                        },
                        label = { Text("Search installed apps or enter package") },
                        modifier =
                            Modifier.fillMaxWidth()
                                .menuAnchor(
                                    type = ExposedDropdownMenuAnchorType.PrimaryEditable,
                                    enabled = true,
                                )
                                .inputField(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(showAppMenu) },
                        colors =
                            TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                    )
                    ExposedDropdownMenu(
                        expanded = showAppMenu,
                        onDismissRequest = { appExpanded = false },
                        modifier =
                            Modifier.heightIn(max = dimensionResource(R.dimen.dropdown_max_height))
                                .background(colorResource(R.color.card_border)),
                    ) {
                        filteredApps.forEach { app ->
                            DropdownMenuItem(
                                text = { Text("${app.label} (${app.packageName})") },
                                onClick = {
                                    packageName = app.packageName
                                    activityName = app.activityName
                                    appSearchText = app.label
                                    appExpanded = false
                                },
                            )
                        }
                    }
                }
                val showActivityMenu = activityExpanded && filteredActivities.isNotEmpty()
                Spacer(modifier = Modifier.height(AppDimensions.Spacing()))
                ExposedDropdownMenuBox(
                    expanded = showActivityMenu,
                    onExpandedChange = { activityExpanded = it && filteredActivities.isNotEmpty() },
                ) {
                    TextField(
                        value = activityName,
                        onValueChange = {
                            activityName = it
                            activityExpanded = it.isNotEmpty()
                        },
                        label = { Text("Search or enter activity class name") },
                        modifier =
                            Modifier.fillMaxWidth()
                                .menuAnchor(
                                    type = ExposedDropdownMenuAnchorType.PrimaryEditable,
                                    enabled = true,
                                )
                                .inputField(),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(showActivityMenu)
                        },
                        colors =
                            TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                    )
                    ExposedDropdownMenu(
                        expanded = showActivityMenu,
                        onDismissRequest = { activityExpanded = false },
                        modifier =
                            Modifier.heightIn(max = dimensionResource(R.dimen.dropdown_max_height))
                                .background(colorResource(R.color.card_border)),
                    ) {
                        filteredActivities.forEach { activity ->
                            DropdownMenuItem(
                                text = { Text(activity) },
                                onClick = {
                                    activityName = activity
                                    activityExpanded = false
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(AppDimensions.Spacing()))
                val intentActions = listOf("Default", Intent.ACTION_MAIN, Intent.ACTION_VIEW)
                val showIntentMenu = intentActionExpanded
                ExposedDropdownMenuBox(
                    expanded = showIntentMenu,
                    onExpandedChange = { intentActionExpanded = it },
                ) {
                    TextField(
                        value = intentAction,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Intent Action") },
                        modifier =
                            Modifier.fillMaxWidth()
                                .menuAnchor(
                                    type = ExposedDropdownMenuAnchorType.PrimaryEditable,
                                    enabled = true,
                                )
                                .inputField(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(showIntentMenu) },
                        colors =
                            TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                    )
                    ExposedDropdownMenu(
                        expanded = showIntentMenu,
                        onDismissRequest = { intentActionExpanded = false },
                        modifier =
                            Modifier.heightIn(max = dimensionResource(R.dimen.dropdown_max_height))
                                .background(colorResource(R.color.card_border)),
                    ) {
                        intentActions.forEach { action ->
                            DropdownMenuItem(
                                text = { Text(action) },
                                onClick = {
                                    intentAction = action
                                    intentActionExpanded = false
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(AppDimensions.Spacing()))
                TextField(
                    value = intentData,
                    onValueChange = { intentData = it },
                    label = { Text(stringResource(R.string.intent_data_placeholder)) },
                    modifier = Modifier.fillMaxWidth().inputField(),
                    colors =
                        TextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                )
            }

            Spacer(modifier = Modifier.height(AppDimensions.Spacing()))

            val action = selectedAction
            val isSaveEnabled =
                action != null &&
                    (action is ActionOption.System ||
                        (action is ActionOption.CustomApp &&
                            packageName.isNotEmpty() &&
                            activityName.isNotEmpty()))

            Button(
                onClick = {
                    selectedAction?.let { action ->
                        val config =
                            if (action is ActionOption.CustomApp) {
                                val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
                                val formattedData =
                                    intentData
                                        .takeIf { it.isNotEmpty() }
                                        ?.let {
                                            if (
                                                !it.contains("://") &&
                                                    !schemeRegex.containsMatchIn(it)
                                            ) {
                                                "https://$it"
                                            } else {
                                                it
                                            }
                                        }
                                AppActionConfig(
                                    packageName,
                                    activityName,
                                    intentAction.takeIf { it.isNotEmpty() && it != "Default" },
                                    formattedData,
                                )
                            } else {
                                null
                            }
                        onSave(action, config)
                    }
                },
                modifier =
                    Modifier.fillMaxWidth()
                        .height(AppDimensions.ButtonHeight())
                        .padding(bottom = AppDimensions.RowPadding()),
                enabled = isSaveEnabled,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = AppStyles.PrimaryBlue(),
                        disabledContainerColor =
                            AppStyles.PrimaryBlue().copy(alpha = AppStyles.DisabledAlpha),
                    ),
            ) {
                Text(
                    text = stringResource(R.string.save_customization_button),
                    color = colorResource(R.color.text_on_accent),
                    fontWeight = FontWeight.Bold,
                    fontSize = AppDimensions.TextFont(),
                )
            }
        }
    }
}
