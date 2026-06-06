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
package com.android.systemui.statusbar.notification.row

import android.annotation.UserIdInt
import android.app.NotificationRule
import android.content.Context
import android.os.RemoteException
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.android.systemui.res.R
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * The guts of a notification that matches a system rule (notifications that are highlighted, or
 * silenced and bundled, by the notification assistant). Contains controls to allow the user to
 * disable the specific rule for the app that posted the notification.
 */
class NotifMatchingSystemRuleInfo(context: Context?, attrs: AttributeSet?) :
    NotificationInfo(context, attrs) {

    private lateinit var mRule: NotificationRule
    private var mRuleOwner: Int = 0

    // Must be called *before* super.bindNotification, as the user (parent of profile) owning the
    // rule may be different from the user on the notification.
    fun bindRuleInfo(rule: NotificationRule, @UserIdInt ruleOwner: Int) {
        mRule = rule
        mRuleOwner = ruleOwner
    }

    override fun bindInlineControls() {
        // The rule is allowed for this app if the rule is enabled and the excluded package UIDs
        // does *not* contain the package's UID.
        // Note that it shouldn't be possible for a notification to have matched a notification
        // and not have this enabled value be true, but if for whatever reason it was (perhaps a
        // delay in re-adjustment when settings change), display the state as recognized by the
        // backend.
        val enabled =
            mRule.isEnabled &&
                !(mRule.filters.firstOrNull()?.excludedPackageUids?.contains(mSbn.uid) ?: false)

        val done = findViewById<TextView>(R.id.done)
        val toggle = findViewById<MaterialSwitch>(R.id.feature_toggle)
        toggle.isChecked = enabled
        toggle.setOnCheckedChangeListener { buttonView, isChecked ->
            val isAChange = isChecked != enabled
            done.setText(if (isAChange) R.string.inline_ok_button else R.string.inline_done_button)
        }

        done.setOnClickListener {
            // If nothing has changed, just close the guts & don't make any other changes
            if (toggle.isChecked == enabled) {
                mOnDismissSettings.onClick(done)
                return@setOnClickListener
            }

            // Modify the rule to reflect the current state of the toggle. In practice, this switch
            // should only be for *disabling* the rule for this app, but we handle the "turn on"
            // state correctly too just in case.
            if (!toggle.isChecked) {
                if (mRule.filters.isEmpty()) {
                    mRule.filters.add(NotificationRule.Filter.Builder().build())
                }
                mRule.filters.first().excludedPackageUids.add(mSbn.uid)
            } else {
                // unexpected case, but enable rule & for this specific app
                mRule.isEnabled = true
                mRule.filters.firstOrNull()?.excludedPackageUids?.remove(mSbn.uid)
            }

            // TODO: b/491797576 - allow movement of the notification if anything has changed, so
            //                     it can go to the correct position in the shade

            try {
                mINotificationManager.updateNotificationRule(mRuleOwner, mRule)
                mOnDismissSettings.onClick(done)
            } catch (e: RemoteException) {
                Log.wtf(TAG, "Error updating rule ${mRule.id}", e)
            }
        }
        // initial state of the "done" button should always be "nothing has changed yet" state
        done.setText(R.string.inline_done_button)
        done.setAccessibilityDelegate(mGutsContainer.accessibilityDelegate)
        val toggleWrapper = findViewById<ViewGroup>(R.id.notification_rule_toggle)
        toggleWrapper.setOnClickListener { toggle.performClick() }

        findViewById<TextView>(R.id.feature_label).text = ruleDescription(mRule.id)

        // "Turn Off" and "Dismiss" buttons set up like a regular notification
        val turnOffButton = findViewById<View>(R.id.turn_off_notifications)
        turnOffButton.setOnClickListener(
            getTurnOffNotificationsClickListener(mSingleNotificationChannel)
        )
        turnOffButton.visibility =
            if (turnOffButton.hasOnClickListeners() && !mIsNonblockable) VISIBLE else GONE

        val dismissButton = findViewById<View>(R.id.inline_dismiss)
        dismissButton.setOnClickListener(mOnCloseClickListener)
        dismissButton.visibility =
            if (dismissButton.hasOnClickListeners() && mIsDismissable) VISIBLE else GONE
    }

    // Returns the description used in guts for each of the system rules.
    private fun ruleDescription(ruleId: Int): String {
        return when (ruleId) {
            NotificationRule.RESERVED_ID_IMPORTANT_NOTIFICATIONS ->
                resources.getString(
                    R.string.notification_system_highlight_rule_app_summary,
                    mAppName,
                )
            // TODO: b/491797576 - handle bundles here too
            else -> ""
        }
    }

    companion object {
        private const val TAG = "NotifMatchingSystemRuleInfo"
    }
}
