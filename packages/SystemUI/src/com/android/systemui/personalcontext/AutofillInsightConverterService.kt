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
import android.app.personalcontext.destination.AugmentedAutofillDestinationSpec
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.slice.Slice
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.IBinder
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.InlinePresentation
import android.service.personalcontext.builtin.InlineAutofillData
import android.service.personalcontext.insight.BundleInsight
import android.service.personalcontext.insight.ContextInsight
import android.service.personalcontext.insight.ContextInsightWrapper
import android.service.personalcontext.insight.ListInsight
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
                contextInsightWrapper: android.app.personalcontext.insight.ContextInsightWrapper,
                inlineAutofillData: InlineAutofillData,
            ) {
                mainExecutor.execute {
                    val serviceInsight =
                        android.service.personalcontext.hint.HintConversionUtils.toService(
                            contextInsightWrapper.contextInsight
                        )
                    if (serviceInsight != null) {
                        this@AutofillInsightConverterService.convert(
                            serviceInsight,
                            inlineAutofillData,
                        )
                    }
                }
            }
        }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    private fun convert(contextInsight: ContextInsight, inlineAutofillData: InlineAutofillData) {
        if (autofillManager == null) {
            return
        }

        // TODO(b/520519741): return early if there are no results.

        val inlineSuggestionDetails = mutableListOf<InlineSuggestionDetails>()
        val insights =
            if (contextInsight is ListInsight) {
                contextInsight.insights
            } else if (contextInsight is BundleInsight) {
                listOf(contextInsight)
            } else {
                emptyList()
            }

        insights.forEachIndexed { index, child ->
            if (child !is BundleInsight) {
                return@forEachIndexed
            }
            val data = child.dataBundle
            val displayDetails =
                data.getParcelable(
                    AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS,
                    InsightDisplayDetails::class.java,
                )
            if (displayDetails == null || TextUtils.isEmpty(displayDetails.title)) {
                return@forEachIndexed
            }
            inlineSuggestionDetails.add(
                InlineSuggestionDetails(
                    id =
                        data.getString(AugmentedAutofillDestinationSpec.KEY_DATASET_ID)
                            ?: child.insightId.toString(),
                    displayDetails = displayDetails,
                    authentication =
                        data
                            .getParcelable(
                                AugmentedAutofillDestinationSpec.KEY_AUTHENTICATION,
                                PendingIntent::class.java,
                            )
                            ?.intentSender,
                    focusedId = inlineAutofillData.focusedId,
                    inlineSuggestionHints =
                        data
                            .getStringArray(
                                AugmentedAutofillDestinationSpec.KEY_INLINE_SUGGESTIONS_HINTS
                            )
                            ?.toList() ?: emptyList(),
                    insight = contextInsight,
                    index = index,
                )
            )
        }

        val sessionId = inlineAutofillData.sessionId
        if (inlineSuggestionDetails.isEmpty()) {
            Log.d(TAG, "No autofill insights found, notifying empty suggestions")
            autofillManager.notifySystemInlineSuggestions(sessionId, emptyList<Dataset>())
            return
        }

        val inlineSuggestions = createInlineSuggestions(inlineSuggestionDetails, inlineAutofillData)
        autofillManager.notifySystemInlineSuggestions(sessionId, inlineSuggestions)
    }

    fun createInlineSuggestions(
        inlineSuggestionDetails: List<InlineSuggestionDetails>,
        inlineAutofillData: InlineAutofillData,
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

            val suggestionSlice: Slice = createInlineSuggestionSlice(suggestionDetails) ?: continue
            val inlinePresentation = InlinePresentation(suggestionSlice, spec, /* pinned= */ false)

            datasets.add(createDataset(suggestionDetails, inlinePresentation))
        }

        return datasets
    }

    /** Creates the UI [Slice] to be displayed in the inline autofill results. */
    fun createInlineSuggestionSlice(suggestionDetails: InlineSuggestionDetails): Slice? {
        // TODO(b/520152008): implement attribution when ready
        val attributionAction =
            PendingIntent.getBroadcast(
                context,
                // Use insight index as the requestCode so that each PendingIntent is unique to the
                // system, otherwise they will resolve to the same cached entry as extras are not
                // considered for uniqueness.
                suggestionDetails.index,
                Intent(),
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
        suggestionDetails.authentication?.let { builder.setAuthentication(it) }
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
        val authentication: IntentSender?,
        val focusedId: AutofillId,
        val inlineSuggestionHints: List<String>,

        // Used for attribution.
        val insight: ContextInsight,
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
