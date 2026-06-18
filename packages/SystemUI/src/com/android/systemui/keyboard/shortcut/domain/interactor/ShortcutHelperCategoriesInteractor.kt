/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyboard.shortcut.domain.interactor

import android.content.Context
import com.android.systemui.Flags.extendedAppsShortcutCategory
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyboard.shortcut.data.repository.ShortcutCategoriesRepository
import com.android.systemui.keyboard.shortcut.extensions.toContentDescription
import com.android.systemui.keyboard.shortcut.qualifiers.AppsShortcutCategories
import com.android.systemui.keyboard.shortcut.qualifiers.CustomShortcutCategories
import com.android.systemui.keyboard.shortcut.qualifiers.DefaultShortcutCategories
import com.android.systemui.keyboard.shortcut.shared.model.Shortcut
import com.android.systemui.keyboard.shortcut.shared.model.ShortcutCategory
import com.android.systemui.keyboard.shortcut.shared.model.ShortcutCommand
import com.android.systemui.keyboard.shortcut.shared.model.ShortcutSubCategory
import com.android.systemui.res.R
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

@SysUISingleton
class ShortcutHelperCategoriesInteractor
@Inject
constructor(
    @Application private val context: Context,
    @DefaultShortcutCategories defaultCategoriesRepository: ShortcutCategoriesRepository,
    @CustomShortcutCategories customCategoriesRepository: ShortcutCategoriesRepository,
    @AppsShortcutCategories appsShortcutCategoryRepositoryLazy: Lazy<ShortcutCategoriesRepository>,
    customizationModeInteractor: ShortcutHelperCustomizationModeInteractor,
) {
    private val appsShortcutCategories =
        if (extendedAppsShortcutCategory()) {
            appsShortcutCategoryRepositoryLazy.get().categories
        } else {
            flowOf(emptyList())
        }

    val shortcutCategories: Flow<List<ShortcutCategory>> =
        combine(
            defaultCategoriesRepository.categories,
            customCategoriesRepository.categories,
            appsShortcutCategories,
            customizationModeInteractor.isCustomizationModeEnabled,
        ) {
            defaultShortcutCategories,
            customShortcutCategories,
            appsShortcutCategories,
            isCustomizationModeEnabled ->
            val isReady =
                defaultShortcutCategories != null &&
                    customShortcutCategories != null &&
                    (!isCustomizationModeEnabled || appsShortcutCategories != null)
            if (!isReady) {
                // If any of the required repositories are null (loading/not ready), we return an
                // empty list. This blocks the Shortcut Helper dialog from showing (which requires a
                // non-empty list of categories) until all sources are fully loaded. This is
                // intentional to avoid a race condition where the dialog shows and steals focus
                // before the slow WMS query for the foreground app's shortcuts finishes.
                emptyList()
            } else {
                groupCategories(
                    defaultShortcutCategories +
                        customShortcutCategories +
                        if (isCustomizationModeEnabled) appsShortcutCategories!! else emptyList()
                )
            }
        }

    private fun groupCategories(
        shortcutCategories: List<ShortcutCategory>
    ): List<ShortcutCategory> {
        return shortcutCategories
            .groupBy { it.type }
            .entries
            .map { (categoryType, groupedCategories) ->
                ShortcutCategory(
                    type = categoryType,
                    subCategories =
                        groupSubCategories(groupedCategories.flatMap { it.subCategories }),
                )
            }
    }

    private fun groupSubCategories(
        subCategories: List<ShortcutSubCategory>
    ): List<ShortcutSubCategory> {
        return subCategories
            .groupBy { it.label }
            .entries
            .map { (label, groupedSubcategories) ->
                ShortcutSubCategory(
                    label = label,
                    shortcuts =
                        groupShortcutsInSubcategory(groupedSubcategories.flatMap { it.shortcuts }),
                )
            }
    }

    private fun groupShortcutsInSubcategory(shortcuts: List<Shortcut>) =
        shortcuts
            .groupBy { it.label }
            .entries
            .map { (commonLabel, groupedShortcuts) ->
                groupedShortcuts[0].copy(
                    commands = groupedShortcuts.flatMap { it.commands }.sortedBy { it.keys.size },
                    contentDescription =
                        toContentDescription(commonLabel, groupedShortcuts.flatMap { it.commands }),
                )
            }

    private fun toContentDescription(label: String, commands: List<ShortcutCommand>): String {
        val pressKey = context.getString(R.string.shortcut_helper_add_shortcut_dialog_placeholder)
        val andConjunction =
            context.getString(R.string.shortcut_helper_key_combinations_and_conjunction)
        val orConjunction =
            context.getString(R.string.shortcut_helper_key_combinations_or_separator)
        return buildString {
            append("$label, $pressKey")
            commands.forEachIndexed { i, shortcutCommand ->
                if (i > 0) {
                    append(", $orConjunction")
                }
                shortcutCommand.keys.forEachIndexed { j, shortcutKey ->
                    if (j > 0) {
                        append(" $andConjunction")
                    }
                    shortcutKey.toContentDescription(context)?.let { append(" $it") }
                }
            }
        }
    }
}
