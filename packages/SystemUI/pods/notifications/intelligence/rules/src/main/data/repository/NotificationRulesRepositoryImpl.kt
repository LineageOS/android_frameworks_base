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

package com.android.systemui.notifications.intelligence.rules.data.repository

import android.app.NotificationRule
import android.content.Context
import android.net.Uri
import androidx.annotation.MainThread
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.intelligence.rules.data.repository.NotificationRuleActionConversionHelper.toInternalModel
import com.android.systemui.notifications.intelligence.rules.data.repository.NotificationRuleActionConversionHelper.validPrimaryActionValues
import com.android.systemui.notifications.intelligence.rules.data.repository.NotificationRuleTimeConditionConversionHelper.toInternalModel
import com.android.systemui.notifications.intelligence.rules.data.repository.NotificationRuleToExternalHelpers.toExternalRuleFormat
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesLog
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.model.ActionModel
import com.android.systemui.notifications.intelligence.rules.shared.model.AppsListModel
import com.android.systemui.notifications.intelligence.rules.shared.model.DraftRuleModel
import com.android.systemui.notifications.intelligence.rules.shared.model.DraftRuleModel.Companion.toFullRule
import com.android.systemui.notifications.intelligence.rules.shared.model.FilterModel
import com.android.systemui.notifications.intelligence.rules.shared.model.KeywordsModel
import com.android.systemui.notifications.intelligence.rules.shared.model.PeopleModel
import com.android.systemui.notifications.intelligence.rules.shared.model.ResponseModel
import com.android.systemui.notifications.intelligence.rules.shared.model.RuleModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A note on flagging:
 * - [NmContextualDisplayLaunch] guards code that's needed for system rules.
 * - [NotificationRulesUi] guards code that's only used for user-created custom rules.
 */
@SysUISingleton
class NotificationRulesRepositoryImpl
@Inject
constructor(
    private val freeformRuleRepository: FreeformRuleRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val contactsRepository: ContactsRepository,
    private val conversationPartnersRepository: ConversationPartnersRepository,
    private val perUserServicesRepository: PerUserServicesRepository,
    @Application private val applicationContext: Context,
    @Application private val applicationScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Background private val backgroundScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @NotificationRulesLog logBuffer: LogBuffer,
) : NotificationRulesRepository, CoreStartable {
    private val logger = Logger(logBuffer, "RulesRepository")

    override var rules = mutableStateListOf<RuleModel>()
        private set

    private val availableRuleIds = mutableStateListOf<Int>()

    override fun start() {
        if (!NmContextualDisplayLaunch.isEnabled) {
            return
        }

        backgroundScope.launch {
            snapshotFlow { perUserServicesRepository.notificationManager }
                .collect {
                    // Re-fetch the rules any time NotificationManager changes
                    fetchCurrentRules()
                }
        }
    }

    override fun fetchCurrentRules() {
        if (!NmContextualDisplayLaunch.isEnabled) {
            return
        }

        applicationScope.launch {
            val currentRules =
                withContext(backgroundDispatcher) { fetchCurrentRulesFromNotificationManager() }
            val currentRuleIds = currentRules.map { it.id }

            // Modify `rules` & `availableRuleIds` on the main thread so order is guaranteed.
            rules.clear()
            rules.addAll(currentRules)

            // `availableRuleIds` are only used for custom rules, which is guarded behind the
            // `NotificationRulesUi` flag.
            if (NotificationRulesUi.isEnabled) {
                val currentAvailableRuleIds: List<Int> =
                    mutableListOf<Int>().apply {
                        addAll(RULE_ID_RANGE)
                        removeAll(currentRuleIds)
                    }
                availableRuleIds.clear()
                availableRuleIds.addAll(currentAvailableRuleIds)
            }
        }
    }

    private suspend fun fetchCurrentRulesFromNotificationManager(): List<RuleModel> {
        NmContextualDisplayLaunch.expectInNewMode()

        val currentNotificationManager = perUserServicesRepository.notificationManager
        if (currentNotificationManager == null) {
            logger.e({ "Null NotificationManager when trying to fetch rules" }) {}
            return emptyList()
        }

        return currentNotificationManager.notificationRules
            .filter {
                val isValidAction = validPrimaryActionValues.contains(it.action.primaryAction)
                if (!isValidAction) {
                    logger.w({ "Filtering out invalid action $int1" }) {
                        int1 = it.action.primaryAction
                    }
                }
                isValidAction
            }
            .map { it.toInternalModel() }
            .filter {
                if (NotificationRulesUi.isEnabled) {
                    true
                } else {
                    // If the custom rules flag is disabled, just return system rules
                    it.isSystemRule
                }
            }
    }

    override suspend fun createDraftRuleFromFreeformText(
        action: ActionModel,
        text: String,
    ): ResponseModel<DraftRuleModel> {
        NotificationRulesUi.expectInNewMode()

        return freeformRuleRepository.createDraftRuleFromFreeformText(action, text)
    }

    override suspend fun saveRule(rule: DraftRuleModel): Boolean {
        return when (rule) {
            is DraftRuleModel.New -> createNewRule(rule)
            is DraftRuleModel.PreExisting -> updateExistingRule(rule)
        }
    }

    private suspend fun createNewRule(newRule: DraftRuleModel.New): Boolean {
        if (NotificationRulesUi.isUnexpectedlyInLegacyMode()) {
            return false
        }

        val currentNotificationManager = perUserServicesRepository.notificationManager
        if (currentNotificationManager == null) {
            logger.e({ "Null NotificationManager when trying to create rule" }) {}
            return false
        }

        val position = 0
        val formedRule = newRule.toFullRule(id = generateIdForNewRule())
        val externalRule = formedRule.toExternalRuleFormat()
        val savedRule =
            withContext(backgroundDispatcher) {
                val createdRule =
                    currentNotificationManager.addNotificationRule(externalRule, position)
                createdRule?.toInternalModel()
            }

        if (savedRule != null) {
            withContext(mainDispatcher) {
                // Always modify rules list & IDs list on main thread
                rules.add(position, savedRule)
                availableRuleIds.remove(savedRule.id)
            }
        }
        return savedRule != null
    }

    private suspend fun updateExistingRule(updatedRule: DraftRuleModel.PreExisting): Boolean {
        val currentNotificationManager = perUserServicesRepository.notificationManager
        if (currentNotificationManager == null) {
            logger.e({ "Null NotificationManager when trying to update rule" }) {}
            return false
        }

        val formedRule = updatedRule.toFullRule()
        val externalRule = formedRule.toExternalRuleFormat()
        val savedRule =
            withContext(backgroundDispatcher) {
                val updatedRule = currentNotificationManager.updateNotificationRule(externalRule)
                updatedRule?.toInternalModel()
            }

        if (savedRule != null) {
            withContext(mainDispatcher) {
                // Always modify rules list on main thread
                val existingRuleIndex = rules.indexOfFirst { it.id == savedRule.id }
                rules[existingRuleIndex] = savedRule
            }
        }
        return savedRule != null
    }

    override suspend fun deleteRule(ruleId: Int): Boolean {
        NotificationRulesUi.expectInNewMode()

        val currentNotificationManager = perUserServicesRepository.notificationManager
        if (currentNotificationManager == null) {
            logger.e({ "Null NotificationManager when trying to delete rule" }) {}
            return false
        }

        val wasDeletedSuccessfully =
            withContext(backgroundDispatcher) {
                currentNotificationManager.removeNotificationRule(ruleId)
            }
        if (wasDeletedSuccessfully) {
            withContext(mainDispatcher) {
                val deletedInternally = rules.removeIf { it.id == ruleId }
                if (deletedInternally) {
                    logger.i({ "Successfully deleted rule with id=$int1" }) { int1 = ruleId }
                } else {
                    logger.w({
                        "Rule with id=$int1 successfully deleted in NotificationManager " +
                            "but was not present internally"
                    }) {
                        int1 = ruleId
                    }
                }
            }
        } else {
            logger.e({ "Unable to delete rule with id=$int1" }) { int1 = ruleId }
        }
        return wasDeletedSuccessfully
    }

    @MainThread // Keep on the main thread so that two rules can't take the same ID
    private fun generateIdForNewRule(): Int {
        NotificationRulesUi.expectInNewMode()

        if (availableRuleIds.isEmpty()) {
            // TODO: b/478225883 - In the UI, don't allow a user to start creating a rule if they're
            //  already maxed out.
            throw IllegalStateException("All rule slots are already taken")
        }
        return availableRuleIds[0]
    }

    private suspend fun NotificationRule.toInternalModel(): RuleModel {
        return RuleModel(
            id = this.id,
            action = this.action.toInternalModel(),
            filter =
                if (this.filters.isNotEmpty()) {
                    // TODO: b/478225883 - Parse all the filters, not just the first one.
                    this.filters[0].toInternalModel()
                } else {
                    null
                },
            conditions = this.conditions.toInternalModel(),
            isSystemRule = NotificationRule.isSystemRule(this.id),
        )
    }

    private suspend fun NotificationRule.Filter.toInternalModel(): FilterModel? {
        val filterModel =
            FilterModel(
                people =
                    createPeopleModel(
                        contacts = this.contacts,
                        conversationPartnerIds = this.shortcutIds,
                    ),
                includedApps = this.includedPackageUids.toAppsListModel(),
                excludedApps = this.excludedPackageUids.toAppsListModel(),
                keywords = this.keywords.toKeywordsModel(),
            )
        return if (filterModel.hasContent) {
            filterModel
        } else {
            null
        }
    }

    private suspend fun createPeopleModel(
        contacts: List<Uri>,
        conversationPartnerIds: List<NotificationRule.PerUserPackageIdentifier>,
    ): PeopleModel? {
        val contacts = contacts.mapNotNull { contactsRepository.lookupContact(it) }
        val conversationPartners =
            conversationPartnerIds.mapNotNull {
                conversationPartnersRepository.lookupConversationPartner(it)
            }
        if (contacts.isEmpty() && conversationPartners.isEmpty()) {
            return null
        }
        return PeopleModel(contacts + conversationPartners)
    }

    private suspend fun List<Int>.toAppsListModel(): AppsListModel? {
        val apps = this.flatMap { installedAppsRepository.lookupApp(it, applicationContext) }
        if (apps.isEmpty()) {
            return null
        }
        return AppsListModel(apps)
    }

    private fun List<String>.toKeywordsModel(): KeywordsModel? {
        return if (this.isNotEmpty()) {
            KeywordsModel(this)
        } else {
            null
        }
    }

    companion object {
        private val RULE_ID_RANGE = 100..125
    }
}
