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

import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.notifications.intelligence.rules.shared.model.AppModel
import com.android.systemui.notifications.intelligence.rules.shared.model.RuleValue
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.RulesScreenViewState
import com.android.systemui.res.R

/** Renders a fullscreen page to select 1 or more apps matching a search string. */
@Composable
fun AppChoiceScreen(
    viewState: RulesScreenViewState.EditField.Apps,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel = viewState.viewModel

    val initialSelection: List<AppModel> =
        when (val apps = viewModel.rule.filter.includedApps) {
            is RuleValue.Specified -> apps.value.apps
            is RuleValue.Ambiguous -> emptyList()
            null -> emptyList()
        }

    // All apps installed for the current user on all profiles. Null while apps are being fetched.
    val allApps by
        produceState<List<SearchResultsPage<AppModel>>?>(initialValue = null, viewModel, context) {
            val installedApps = viewModel.fetchInstalledApps(context)
            value = buildList {
                if (installedApps.personalApps.isNotEmpty()) {
                    add(
                        SearchResultsPage(
                            title = R.string.notification_rules_personal_profile,
                            results = installedApps.personalApps,
                        )
                    )
                }
                if (installedApps.workApps.isNotEmpty()) {
                    add(
                        SearchResultsPage(
                            title = R.string.notification_rules_work_profile,
                            results = installedApps.workApps,
                        )
                    )
                }
            }
        }

    EditScreenWithSearch(
        selectedUserId = viewModel.selectedUserId,
        title = stringResource(R.string.notification_rules_field_app),
        initialSelection = initialSelection,
        onSelectionSaved = { viewState.onAppsSaved(it) },
        onDismissRequest = onDismissRequest,
        allSearchResults = allApps,
        fetchSearchResults = { query -> getSearchResults(allApps, query) },
        sortKey = { it.label },
        uniqueId = { it.uniqueId },
        icon = { AppIcon(it, viewModel::loadAppIcon) },
        itemTitle = { it.label },
        itemSubtitle = null,
        modifier = modifier,
    )
}

@Composable
fun AppIcon(
    appModel: AppModel,
    loadAppIcon: suspend (AppModel) -> Drawable?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val icon by
        produceState<Drawable?>(initialValue = null, appModel) { value = loadAppIcon(appModel) }
    Image(
        if (icon != null) {
            rememberDrawablePainter(icon!!)
        } else {
            rememberDrawablePainter(
                Icon.createWithResource(context, android.R.drawable.sym_def_app_icon)
                    .loadDrawable(context)
            )
        },
        contentDescription = null,
        modifier = modifier,
    )
}

/** Returns the subset of apps that match [query]. */
private fun getSearchResults(
    allAppsPerTab: List<SearchResultsPage<AppModel>>?,
    query: String,
): List<SearchResultsPage<AppModel>>? {
    return allAppsPerTab?.map { tab ->
        SearchResultsPage(
            title = tab.title,
            results =
                tab.results
                    .filter { it.label.contains(query, ignoreCase = true) }
                    .sortedBy { it.label },
        )
    }
}
