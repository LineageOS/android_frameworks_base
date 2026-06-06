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

package com.android.systemui.notifications.intelligence.rules.ui.viewmodel

import android.annotation.Px
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.content.icon.AppIconProvider
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ContactsInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ConversationPartnersInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.InstalledAppsInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.NotificationRulesInteractor
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesLog
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.model.AppModel
import com.android.systemui.notifications.intelligence.rules.shared.model.AppsListModel
import com.android.systemui.notifications.intelligence.rules.shared.model.DraftRuleModel
import com.android.systemui.notifications.intelligence.rules.shared.model.InstalledAppsModel
import com.android.systemui.notifications.intelligence.rules.shared.model.KeywordsModel
import com.android.systemui.notifications.intelligence.rules.shared.model.PeopleModel
import com.android.systemui.notifications.intelligence.rules.shared.model.PersonModel
import com.android.systemui.notifications.intelligence.rules.shared.model.RuleValue
import com.android.systemui.notifications.intelligence.rules.shared.model.TimeModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationRuleEditViewModelImpl
@AssistedInject
constructor(
    @Assisted startingRule: DraftRuleModel,
    @Assisted private val onNavigateToCurrentRulesScreen: () -> Unit,
    private val rulesInteractor: NotificationRulesInteractor,
    private val contactsInteractor: ContactsInteractor,
    private val conversationPartnersInteractor: ConversationPartnersInteractor,
    private val installedAppsInteractor: InstalledAppsInteractor,
    private val appIconProvider: AppIconProvider,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Application private val applicationScope: CoroutineScope,
    @NotificationRulesLog logBuffer: LogBuffer,
) : NotificationRuleEditViewModel {
    private val logger = Logger(logBuffer, "EditViewModel")

    override val selectedUserId: Int
        get() = rulesInteractor.selectedUserId

    override var rule: DraftRuleModel by mutableStateOf(startingRule)

    override var isErrorVisible: Boolean by mutableStateOf(false)
        private set

    override fun buildRuleText(
        onEnterEditField: (RulesScreenViewState.EditField) -> Unit,
        onExitEditField: () -> Unit,
        resources: Resources,
        locale: Locale,
    ): RuleDisplayModel {
        return buildEditableRuleText(
            this,
            onEnterEditField,
            onAppsSaved = { onAppsSaved(it, onExitEditField) },
            onPeopleSaved = { onPeopleSaved(it, onExitEditField) },
            onKeywordsSaved = { onKeywordsSaved(it, onExitEditField) },
            onTimesSaved = { onTimesSaved(it, onExitEditField) },
            resources = resources,
            locale = locale,
            logger = logger,
        )
    }

    // TODO: b/509545059 - support excluded apps as well
    override fun onAppsSaved(newApps: List<AppModel>, onExitEditField: () -> Unit) {
        val newFilter =
            rule.filter.copy(
                includedApps =
                    if (newApps.isNotEmpty()) {
                        RuleValue.Specified(AppsListModel(newApps))
                    } else {
                        // Saving with no selected apps is effectively removing apps from the
                        // filter.
                        null
                    }
            )
        rule = rule.copyDraft(filter = newFilter)
        onExitEditField()
    }

    override fun onPeopleSaved(newPeople: List<PersonModel>, onExitEditField: () -> Unit) {
        val newFilter =
            rule.filter.copy(
                people =
                    if (newPeople.isNotEmpty()) {
                        RuleValue.Specified(PeopleModel(newPeople))
                    } else {
                        // Saving with no selected contacts is effectively removing contacts from
                        // the filter.
                        null
                    }
            )
        rule = rule.copyDraft(filter = newFilter)
        onExitEditField()
    }

    override fun onKeywordsSaved(newKeywords: List<String>, onExitEditField: () -> Unit) {
        val newFilter =
            rule.filter.copy(
                keywords =
                    if (newKeywords.isNotEmpty()) {
                        KeywordsModel(newKeywords)
                    } else {
                        null
                    }
            )
        rule = rule.copyDraft(filter = newFilter)
        onExitEditField()
    }

    override fun onTimesSaved(newTimes: List<TimeModel>, onExitEditField: () -> Unit) {
        val newConditions = rule.conditions.copy(times = newTimes)
        rule = rule.copyDraft(conditions = newConditions)
        onExitEditField()
    }

    override suspend fun fetchPeople(searchQuery: String): List<PersonModel> {
        if (!NotificationRulesUi.isEnabled) {
            return emptyList()
        }
        val contacts: Deferred<List<PersonModel.Contact>> =
            withContext(backgroundDispatcher) {
                async { contactsInteractor.fetchContacts(searchQuery) }
            }
        val conversationPartners: Deferred<List<PersonModel.ConversationPartner>> =
            withContext(backgroundDispatcher) {
                async {
                    conversationPartnersInteractor.fetchRecentConversationPartners(searchQuery)
                }
            }
        return buildList {
            addAll(contacts.await())
            addAll(conversationPartners.await())
        }
    }

    override suspend fun loadContactBitmapFromUri(uri: Uri, @Px sizePx: Int): Bitmap? {
        return contactsInteractor.loadBitmapFromUri(uri, sizePx)
    }

    override suspend fun loadAppIcon(app: AppModel): Drawable? {
        return withContext(backgroundDispatcher) {
            try {
                appIconProvider.getOrFetchAppIcon(
                    app.packageName,
                    UserHandle.of(UserHandle.getUserId(app.uid)),
                    instanceKey = "notificationRule:edit",
                )
            } catch (_: PackageManager.NameNotFoundException) {
                logger.w({ "Unable to fetch app icon for package $str1" }) {
                    str1 = app.packageName
                }
                null
            }
        }
    }

    override suspend fun fetchInstalledApps(context: Context): InstalledAppsModel {
        return installedAppsInteractor.fetchInstalledApps(context)
    }

    override fun saveRule() {
        // Use application scope so it's never cancelled
        applicationScope.launch {
            val wasSavedSuccessfully = rulesInteractor.saveRule(rule)
            if (wasSavedSuccessfully) {
                onNavigateToCurrentRulesScreen()
            }
            isErrorVisible = !wasSavedSuccessfully
        }
    }

    override fun cleanUp() {
        // Stop showing the error whenever the user leaves the page.
        isErrorVisible = false
    }

    @AssistedFactory
    interface Factory : NotificationRuleEditViewModel.Factory {
        override fun create(
            rule: DraftRuleModel,
            onNavigateToCurrentRulesScreen: () -> Unit,
        ): NotificationRuleEditViewModelImpl
    }
}
