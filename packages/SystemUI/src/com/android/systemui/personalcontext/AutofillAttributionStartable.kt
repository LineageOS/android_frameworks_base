/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.app.personalcontext.insight.AugmentedAutofillInsight as AppAugmentedAutofillInsight
import android.app.personalcontext.insight.AugmentedAutofillOptionInsight as AppAugmentedAutofillOptionInsight
import android.app.personalcontext.insight.ContextInsightWrapper
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.personalcontext.PersonalContextManager
import android.service.personalcontext.RenderToken
import android.service.personalcontext.hint.HintConversionUtils
import android.service.personalcontext.insight.AugmentedAutofillInsight as ServiceAugmentedAutofillInsight
import android.service.personalcontext.insight.AugmentedAutofillOptionInsight as ServiceAugmentedAutofillOptionInsight
import android.service.personalcontext.insight.PublishedContextInsight
import android.service.personalcontext.insight.PublishedContextInsightWrapper
import android.service.personalcontext.insight.interaction.InsightEvent
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

@SysUISingleton
class AutofillAttributionStartable
@Inject
constructor(
    private val broadcastDispatcher: BroadcastDispatcher,
    private val personalContextManager: PersonalContextManager?,
) : CoreStartable, BroadcastReceiver() {
    override fun start() {
        if (personalContextManager == null) {
            return
        }
        broadcastDispatcher.registerReceiver(
            receiver = this,
            filter = IntentFilter(ACTION_ATTRIBUTION_TRIGGERED),
            // Not exported is okay since SysUI creates the PendingIntent as well.
            flags = Context.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ATTRIBUTION_TRIGGERED) {
            Log.e(TAG, "onReceive: invalid action ${intent.action}")
            return
        }

        if (personalContextManager == null) {
            Log.e(TAG, "onReceive: personalContextManager not present on device")
            return
        }

        if (intent.hasExtra(EXTRA_APP_AUTOFILL_INSIGHT)) {
            // Surface-based workflow.
            val appInsight =
                intent.getParcelableExtra(
                    EXTRA_APP_AUTOFILL_INSIGHT,
                    ContextInsightWrapper::class.java,
                )
            val parentInsight =
                intent.getParcelableExtra(EXTRA_PARENT_INSIGHT, ContextInsightWrapper::class.java)

            val serviceInsight =
                HintConversionUtils.toService(appInsight?.contextInsight)
                    as? ServiceAugmentedAutofillOptionInsight
            val serviceParentInsight =
                HintConversionUtils.toService(parentInsight?.contextInsight)
                    as? ServiceAugmentedAutofillInsight

            if (serviceInsight == null || serviceParentInsight == null) {
                Log.e(TAG, "onReceive: failed to unpack parent or child insight from intent")
                return
            }
            personalContextManager.reportInsightEvent(
                serviceParentInsight,
                serviceInsight,
                InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
            )
            return
        }

        // Legacy insight + render token workflow
        val insight =
            intent.getParcelableExtra(
                EXTRA_AUTOFILL_INSIGHT,
                PublishedContextInsightWrapper::class.java,
            )
        val renderToken = intent.getParcelableExtra(EXTRA_RENDER_TOKEN, RenderToken::class.java)
        val index = intent.getIntExtra(EXTRA_INSIGHT_INDEX, 0)
        if (insight == null || renderToken == null || !intent.hasExtra(EXTRA_INSIGHT_INDEX)) {
            Log.e(
                TAG,
                "onReceive: insight ($insight), render token ($renderToken), or index not found",
            )
            return
        }

        personalContextManager.reportInsightEvent(
            insight.publishedContextInsight,
            InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED.packValue(index),
            renderToken,
        )
    }

    /**
     * Packs the [value] parameter into the upper 16 bits of the receiver (`this`). The receiver's
     * existing lower 16 bits are preserved.
     */
    // TODO(b/493276395): use the utilities in frameworks/libs/systemui/ace/
    fun Int.packValue(value: Int): Int {
        val maskedLower = this and 0xFFFF
        val shiftedUpper = value shl 16
        return shiftedUpper or maskedLower
    }

    companion object {
        private const val TAG = "AutofillAttributionStar"

        const val ACTION_ATTRIBUTION_TRIGGERED = "action_attribution_triggered"
        const val EXTRA_PARENT_INSIGHT = "parent_insight"
        const val EXTRA_APP_AUTOFILL_INSIGHT = "app_autofill_insight"
        const val EXTRA_AUTOFILL_INSIGHT = "autofill_insight"
        const val EXTRA_RENDER_TOKEN = "render_token"
        const val EXTRA_INSIGHT_INDEX = "insight_index"

        /**
         * Creates an intent to broadcast back to SysUI containing the necessary info to trigger
         * attribution for an [AppAugmentedAutofillOptionInsight].
         *
         * @param parentInsight the parent container insight containing publisher information
         * @param insight the context insight to request attribution for
         */
        fun getAttributionIntent(
            context: Context,
            parentInsight: AppAugmentedAutofillInsight,
            insight: AppAugmentedAutofillOptionInsight,
        ): Intent {
            return Intent(ACTION_ATTRIBUTION_TRIGGERED)
                .setPackage(context.packageName)
                .putExtra(EXTRA_PARENT_INSIGHT, ContextInsightWrapper(parentInsight))
                .putExtra(EXTRA_APP_AUTOFILL_INSIGHT, ContextInsightWrapper(insight))
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
        }

        /**
         * Creates an intent to broadcast back to SysUI containing the necessary info to trigger
         * attribution for a [PublishedContextInsight].
         *
         * @param insight the published insight to request attribution for
         * @param renderToken the render token of the renderer
         * @param index the index of the insight inside the collection
         */
        fun getAttributionIntent(
            context: Context,
            insight: PublishedContextInsight,
            renderToken: RenderToken,
            index: Int,
        ): Intent {
            return Intent(ACTION_ATTRIBUTION_TRIGGERED)
                .setPackage(context.packageName)
                .putExtra(EXTRA_AUTOFILL_INSIGHT, PublishedContextInsightWrapper(insight))
                .putExtra(EXTRA_RENDER_TOKEN, renderToken)
                .putExtra(EXTRA_INSIGHT_INDEX, index)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
        }
    }
}
