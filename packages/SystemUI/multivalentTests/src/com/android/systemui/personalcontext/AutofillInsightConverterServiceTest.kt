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

import android.app.slice.SliceItem
import android.content.ComponentName
import android.content.applicationContext
import android.os.Binder
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.personalcontext.builtin.IAutofillInsightConverterService
import android.service.personalcontext.builtin.InlineAutofillData
import android.service.personalcontext.hint.AutofillInlineRequestHint
import android.service.personalcontext.hint.PublishedContextHint
import android.service.personalcontext.insight.BundleInsight
import android.service.personalcontext.insight.ContextInsightWrapper
import android.service.personalcontext.insight.InsightDisplayDetails
import android.service.personalcontext.insight.ListInsight
import android.service.personalcontext.insight.destination.AugmentedAutofillDestinationSpec
import android.testing.AndroidTestingRunner
import android.util.Size
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.autofill.autofillManager
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.VersionUtils.writeSupportedVersions
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.util.Random
import java.util.concurrent.Executor
import javax.crypto.spec.SecretKeySpec
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidTestingRunner::class)
class AutofillInsightConverterServiceTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val underTest: AutofillInsightConverterService by lazy {
        with(kosmos) {
            AutofillInsightConverterService(
                context = applicationContext,
                autofillManager = autofillManager,
                mainExecutor = Executor { it.run() },
            )
        }
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        with(kosmos) {
            // Fake the attach call so that the service ContextWrapper is initialized with the
            // context.
            underTest.attach(
                applicationContext,
                null,
                AutofillInsightConverterService::class.java.name,
                null,
                mock(),
                null,
            )
        }
    }

    @Test
    fun testConvert_bundleInsight() =
        kosmos.runTest {
            val title = "test title"
            val subtitle = "test subtitle"
            val contentDescription = "test content description"
            val icon =
                android.graphics.drawable.Icon.createWithResource(
                    applicationContext,
                    android.R.drawable.ic_menu_add,
                )
            val displayDetails =
                InsightDisplayDetails.Builder(title, icon)
                    .setSubtitle(subtitle)
                    .setContentDescription(contentDescription)
                    .build()
            val dataBundle =
                Bundle().apply {
                    putParcelable(
                        AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS,
                        displayDetails,
                    )
                }
            val bundleInsight =
                BundleInsight.Builder()
                    .setDataBundle(dataBundle)
                    .addOriginHint(
                        PublishedContextHint.Builder(
                                AUTOFILL_INLINE_REQUEST_HINT,
                                generateSignedHintKey(),
                            )
                            .build()
                    )
                    .build()
            val contextInsight = ListInsight.Builder().addInsight(bundleInsight).build()
            val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
            binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

            val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
            verify(autofillManager)
                .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
            val datasets = datasetCaptor.firstValue
            assertThat(datasets).hasSize(1)

            // Title and subtitle are included in the generated dataset.
            val sliceItems = datasets.first().getFieldInlinePresentation(0)!!.slice.items
            assertThat(
                    sliceItems
                        .stream()
                        .filter { it.format == SliceItem.FORMAT_TEXT }
                        .anyMatch { it.text.toString() == title }
                )
                .isTrue()
            assertThat(
                    sliceItems
                        .stream()
                        .filter { it.format == SliceItem.FORMAT_TEXT }
                        .anyMatch { it.text.toString() == subtitle }
                )
                .isTrue()
            // Icon is included (as an image item).
            assertThat(sliceItems.stream().anyMatch { it.format == SliceItem.FORMAT_IMAGE })
                .isTrue()

            // TODO(b/520152008): update test when attribution is fully implemented
            // Attribution intent is attached.
            val actionItems =
                sliceItems.stream().filter { it.format == SliceItem.FORMAT_ACTION }.toList()
            assertThat(actionItems).hasSize(1)
            val actionItem = actionItems.first().action
            assertThat(actionItem).isNotNull()
            assertThat(actionItem.isBroadcast).isTrue()
        }

    @Test
    fun testConvert_bundleInsight_noTitle_returnsEmptyDatasets() =
        kosmos.runTest {
            val icon =
                android.graphics.drawable.Icon.createWithResource(
                    applicationContext,
                    android.R.drawable.ic_menu_add,
                )
            val displayDetails = InsightDisplayDetails.Builder(icon).build()
            val dataBundle =
                Bundle().apply {
                    putParcelable(
                        AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS,
                        displayDetails,
                    )
                }
            val bundleInsight =
                BundleInsight.Builder()
                    .setDataBundle(dataBundle)
                    .addOriginHint(
                        PublishedContextHint.Builder(
                                AUTOFILL_INLINE_REQUEST_HINT,
                                generateSignedHintKey(),
                            )
                            .build()
                    )
                    .build()
            val contextInsight = ListInsight.Builder().addInsight(bundleInsight).build()

            val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
            binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

            val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
            verify(autofillManager)
                .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
            assertThat(datasetCaptor.firstValue).hasSize(0)
        }

    @Test
    fun testConvert_bundleInsight_withInlineSuggestionHints() =
        kosmos.runTest {
            val inlineSuggestionHints = arrayOf("inline_hint1", "inline_hint2")
            val displayDetails = InsightDisplayDetails.Builder("title").build()
            val dataBundle =
                Bundle().apply {
                    putParcelable(
                        AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS,
                        displayDetails,
                    )
                    putStringArray(
                        AugmentedAutofillDestinationSpec.KEY_INLINE_SUGGESTIONS_HINTS,
                        inlineSuggestionHints,
                    )
                }
            val bundleInsight =
                BundleInsight.Builder()
                    .setDataBundle(dataBundle)
                    .addOriginHint(
                        PublishedContextHint.Builder(
                                AUTOFILL_INLINE_REQUEST_HINT,
                                generateSignedHintKey(),
                            )
                            .build()
                    )
                    .build()
            val contextInsight = ListInsight.Builder().addInsight(bundleInsight).build()

            val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
            binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

            val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
            verify(autofillManager)
                .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
            assertThat(datasetCaptor.firstValue).hasSize(1)
            assertThat(datasetCaptor.firstValue.first().getFieldInlinePresentation(0)!!.slice.hints)
                .containsExactly(*inlineSuggestionHints)
        }

    @Test
    fun testConvert_bundleInsight_withDatasetIds() =
        kosmos.runTest {
            val expectedDatasetId = "test dataset ID"
            val displayDetails = InsightDisplayDetails.Builder("title").build()
            val dataBundle =
                Bundle().apply {
                    putParcelable(
                        AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS,
                        displayDetails,
                    )
                    putString(AugmentedAutofillDestinationSpec.KEY_DATASET_ID, expectedDatasetId)
                }
            val bundleInsight =
                BundleInsight.Builder()
                    .setDataBundle(dataBundle)
                    .addOriginHint(
                        PublishedContextHint.Builder(
                                AUTOFILL_INLINE_REQUEST_HINT,
                                generateSignedHintKey(),
                            )
                            .build()
                    )
                    .build()
            val contextInsight = ListInsight.Builder().addInsight(bundleInsight).build()

            val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
            binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

            val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
            verify(autofillManager)
                .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
            assertThat(datasetCaptor.firstValue).hasSize(1)
            assertThat(datasetCaptor.firstValue.first().id).isEqualTo(expectedDatasetId)
        }

    private companion object {
        const val SESSION_ID = 42
        val FOCUSED_ID = AutofillId(0)

        val AUTOFILL_INLINE_PRESENTATION_SPEC: InlinePresentationSpec =
            InlinePresentationSpec.Builder(Size(100, 100), Size(100, 100))
                .setStyle(Bundle().also { writeSupportedVersions(it) })
                .build()

        val INLINE_SUGGESTIONS_REQUEST =
            InlineSuggestionsRequest.Builder(
                    listOf<InlinePresentationSpec?>(AUTOFILL_INLINE_PRESENTATION_SPEC)
                )
                .build()

        val AUTOFILL_INLINE_REQUEST_HINT =
            AutofillInlineRequestHint.Builder(
                    SESSION_ID,
                    0,
                    Instant.now(),
                    ComponentName("test_package", "test_component"),
                    FOCUSED_ID,
                    AutofillValue.forText("test"),
                    INLINE_SUGGESTIONS_REQUEST,
                    Binder(),
                )
                .build()

        val INLINE_AUTOFILL_DATA =
            InlineAutofillData(INLINE_SUGGESTIONS_REQUEST, SESSION_ID, FOCUSED_ID)

        /** Generates a key to use when signing hints. */
        fun generateSignedHintKey(): SecretKeySpec {
            val key = ByteArray(64)
            Random().nextBytes(key)
            return SecretKeySpec(key, PublishedContextHint.HMAC_ALGORITHM)
        }
    }
}
