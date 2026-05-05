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

package com.android.systemui.notifications.intelligence.rules.domain.interactor

import android.annotation.UserIdInt
import android.os.UserHandle
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.notifications.intelligence.rules.data.repository.NotificationRulesRepository
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.shared.model.ActionModel
import com.android.systemui.notifications.intelligence.rules.shared.model.DraftRuleModel
import com.android.systemui.notifications.intelligence.rules.shared.model.ResponseModel
import com.android.systemui.notifications.intelligence.rules.shared.model.RuleModel
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLockedInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@SysUISingleton
class NotificationRulesInteractorImpl
@Inject
constructor(
    private val repository: NotificationRulesRepository,
    selectedUserInteractor: SelectedUserInteractor,
    private val userLockedInteractor: UserLockedInteractor,
    @Background private val backgroundScope: CoroutineScope,
) :
    NotificationRulesInteractor,
    CoreStartable,
    HydratedActivatable(traceName = "NotificationRulesInteractorImpl") {
    @get:UserIdInt
    override val selectedUserId by
        selectedUserInteractor.selectedUser.hydratedStateOf(initialValue = 0)

    override val customRules: List<RuleModel>
        get() {
            return if (NotificationRulesUi.isEnabled) {
                repository.rules.filter { !it.isSystemRule }
            } else {
                emptyList()
            }
        }

    override val bundleRules: List<RuleModel>
        get() {
            return if (NotificationRulesUi.isEnabled) {
                customRules.filter { it.action is ActionModel.Bundle }
            } else {
                emptyList()
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun start() {
        if (!NmContextualDisplayLaunch.isEnabled) {
            return
        }

        backgroundScope.launch { activate() }

        backgroundScope.launch {
            // Some information (like contact information) is only available after first unlock, so
            // the repository must fetch the rules once unlock happens.
            // Using UserHandle.CURRENT also ensures that we re-fetch the rules each time the user
            // changes.
            userLockedInteractor
                .isUserUnlocked(UserHandle.CURRENT)
                .distinctUntilChanged()
                .collect { isUserUnlocked ->
                    if (isUserUnlocked) {
                        repository.fetchCurrentRules()
                    }
                }
        }
    }

    override fun findRule(ruleId: Int): RuleModel? {
        return repository.rules.find { it.id == ruleId }
    }

    override suspend fun createDraftRuleFromFreeformText(
        action: ActionModel,
        text: String,
    ): ResponseModel<DraftRuleModel> {
        return repository.createDraftRuleFromFreeformText(action, text)
    }

    override suspend fun saveRule(rule: DraftRuleModel): Boolean {
        return repository.saveRule(rule)
    }

    override suspend fun deleteRule(ruleId: Int): Boolean {
        return repository.deleteRule(ruleId)
    }
}
