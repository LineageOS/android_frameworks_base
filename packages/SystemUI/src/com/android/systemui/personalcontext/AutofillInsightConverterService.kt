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

import android.app.PendingIntent
import android.app.Service
import android.app.personalcontext.builtin.IAutofillInsightConverterService
import android.app.personalcontext.insight.AugmentedAutofillInsight
import android.app.personalcontext.insight.AugmentedAutofillOptionInsight
import android.app.personalcontext.insight.ContextInsight
import android.app.personalcontext.insight.ContextInsightWrapper
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.slice.Slice
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.InlinePresentation
import android.service.personalcontext.builtin.InlineAutofillData
import android.text.TextUtils
import android.util.Log
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.view.inputmethod.InlineSuggestionsRequest
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.android.systemui.dagger.qualifiers.Main
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Service used to receive personal context insights for autofill, convert them to a displayable
 * format using [InlineSuggestionUi], then forward them to the autofill framework to be displayed.
 */
class AutofillInsightConverterService
@Inject
constructor(
    private val context: Context,
    private val autofillManager: AutofillManager?,
    @Main private val mainExecutor: Executor,
) : Service() {

    private val binder =
        object : IAutofillInsightConverterService.Stub() {
            override fun convert(
                contextInsightWrapper: ContextInsightWrapper,
                inlineAutofillData: InlineAutofillData,
            ) {
                mainExecutor.execute {
                    this@AutofillInsightConverterService.convert(
                        contextInsightWrapper.contextInsight,
                        inlineAutofillData,
                    )
                }
            }
        }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    private fun convert(contextInsight: ContextInsight, inlineAutofillData: InlineAutofillData) {
        val targetUser = inlineAutofillData.userHandle
        val (targetContext, targetAutofillManager) =
            if (targetUser != context.user) {
                val userContext = context.createContextAsUser(targetUser, 0)
                userContext to userContext.getSystemService(AutofillManager::class.java)
            } else {
                context to autofillManager
            }
        if (targetAutofillManager == null) {
            return
        }

        val inlineSuggestionDetails = mutableListOf<InlineSuggestionDetails>()
        val insights =
            if (contextInsight is AugmentedAutofillInsight) {
                contextInsight.childInsights
            } else {
                emptyList()
            }

        insights.forEachIndexed { index, insight ->
            val displayDetails = insight.details
            if (TextUtils.isEmpty(displayDetails.title)) {
                return@forEachIndexed
            }
            inlineSuggestionDetails.add(
                InlineSuggestionDetails(
                    id = insight.insightId.toString(),
                    displayDetails = displayDetails,
                    focusedId = inlineAutofillData.focusedId,
                    inlineSuggestionHints = insight.inlineSuggestionHints,
                    parentInsight = contextInsight as AugmentedAutofillInsight,
                    insight = insight,
                    index = index,
                )
            )
        }

        val sessionId = inlineAutofillData.sessionId
        if (inlineSuggestionDetails.isEmpty()) {
            Log.d(TAG, "No autofill insights found, notifying empty suggestions")
            targetAutofillManager.notifySystemInlineSuggestions(sessionId, emptyList<Dataset>())
            return
        }

        val inlineSuggestions =
            createInlineSuggestions(inlineSuggestionDetails, inlineAutofillData, targetContext)
        targetAutofillManager.notifySystemInlineSuggestions(sessionId, inlineSuggestions)
    }

    fun createInlineSuggestions(
        inlineSuggestionDetails: List<InlineSuggestionDetails>,
        inlineAutofillData: InlineAutofillData,
        context: Context = this.context,
    ): List<Dataset> {
        val datasets = mutableListOf<Dataset>()
        val inlineSuggestionsRequest: InlineSuggestionsRequest =
            inlineAutofillData.inlineSuggestionsRequest
        if (inlineSuggestionsRequest.inlinePresentationSpecs.isEmpty()) {
            return datasets
        }

        // We can only return as many suggestions as there are specs OR insights. zip does this
        // implicitly as it always produces a list that's the length of the smaller list, dropping
        // elements of the longer list.
        for ((spec, suggestionDetails) in
            inlineSuggestionsRequest.inlinePresentationSpecs.zip(inlineSuggestionDetails)) {
            // Personal context inline autofill only supports V1 suggestion UI template.
            if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) {
                Log.w(TAG, "createInlineSuggestions: spec version wrong")
                continue
            }

            val suggestionSlice: Slice =
                createInlineSuggestionSlice(suggestionDetails, context) ?: continue
            val inlinePresentation = InlinePresentation(suggestionSlice, spec, /* pinned= */ false)

            datasets.add(createDataset(suggestionDetails, inlinePresentation))
        }

        return datasets
    }

    /** Creates the UI [Slice] to be displayed in the inline autofill results. */
    fun createInlineSuggestionSlice(
        suggestionDetails: InlineSuggestionDetails,
        context: Context = this.context,
    ): Slice? {
        val attributionAction =
            PendingIntent.getBroadcast(
                context,
                // Use insight index as the requestCode so that each PendingIntent is unique to the
                // system, otherwise they will resolve to the same cached entry as extras are not
                // considered for uniqueness.
                suggestionDetails.index,
                AutofillAttributionStartable.getAttributionIntent(
                    context,
                    suggestionDetails.parentInsight,
                    suggestionDetails.insight,
                ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val inlineSuggestionUiBuilder =
            InlineSuggestionUi.newContentBuilder(attributionAction)
                .setHints(suggestionDetails.inlineSuggestionHints)
                .setTitle(suggestionDetails.displayDetails.title!!)

        suggestionDetails.displayDetails.subtitle?.let { inlineSuggestionUiBuilder.setSubtitle(it) }
        suggestionDetails.displayDetails.contentDescription?.let {
            inlineSuggestionUiBuilder.setContentDescription(it)
        }
        suggestionDetails.displayDetails.icon?.let { inlineSuggestionUiBuilder.setStartIcon(it) }

        return inlineSuggestionUiBuilder.build().slice
    }

    fun createDataset(
        suggestionDetails: InlineSuggestionDetails,
        presentation: InlinePresentation,
    ): Dataset {
        val builder = Dataset.Builder(presentation).setId(suggestionDetails.id)
        builder.setField(
            suggestionDetails.focusedId,
            Field.Builder()
                .setValue(
                    AutofillValue.forText(suggestionDetails.displayDetails.title!!.toString())
                )
                .build(),
        )
        return builder.build()
    }

    /** Data class that holds the information necessary to create an inline suggestion result. */
    data class InlineSuggestionDetails(
        val id: String,
        val displayDetails: InsightDisplayDetails,
        val focusedId: AutofillId,
        val inlineSuggestionHints: List<String>,

        // Used for attribution.
        val parentInsight: AugmentedAutofillInsight,
        val insight: AugmentedAutofillOptionInsight,
        /**
         * Index of the insight inside the InsightCollection
         *
         * @see InsightVisitor
         */
        val index: Int,
    )

    companion object {
        private const val TAG = "AutofillInsightConverterService"
    }
}
