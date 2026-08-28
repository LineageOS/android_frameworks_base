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

import android.app.personalcontext.builtin.IAutofillInsightConverterService
import android.app.personalcontext.hint.AutofillInlineRequestHint
import android.app.personalcontext.insight.AugmentedAutofillInsight
import android.app.personalcontext.insight.AugmentedAutofillOptionInsight
import android.app.personalcontext.insight.ContextInsightWrapper
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.slice.SliceItem
import android.content.ComponentName
import android.content.Context
import android.content.applicationContext
import android.os.Binder
import android.os.Bundle
import android.os.UserHandle
import android.service.autofill.Dataset
import android.service.personalcontext.builtin.InlineAutofillData
import android.testing.AndroidTestingRunner
import android.util.Size
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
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
import java.util.UUID
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.spy
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class AutofillInsightConverterServiceTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val underTest: AutofillInsightConverterService by lazy {
        with(kosmos) {
            AutofillInsightConverterService(
                context = applicationContext,
                autofillManager = autofillManager,
                mainExecutor = { it.run() },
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
    fun testConvert_augmentedAutofillInsight() = kosmos.runTest {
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
        val inlineSuggestionHints = listOf("inline_hint1", "inline_hint2")
        val optionBuilder = AugmentedAutofillOptionInsight.Builder(displayDetails)
        inlineSuggestionHints.forEach { optionBuilder.addInlineSuggestionHint(it) }
        val optionInsight = optionBuilder.build()
        val publisherId = UUID.randomUUID()
        val contextInsight =
            AugmentedAutofillInsight(listOf(optionInsight)).attachPublisherInfo(publisherId)
        val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
        binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

        val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
        verify(autofillManager)
            .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
        val datasets = datasetCaptor.firstValue
        assertThat(datasets).hasSize(1)

        val dataset = datasets.first()
        // Dataset ID is assigned from option insight ID.
        assertThat(dataset.id).isEqualTo(optionInsight.insightId.toString())

        val presentation = dataset.getFieldInlinePresentation(0)!!
        val slice = presentation.slice

        // Inline suggestion hints are attached to the slice.
        assertThat(slice.hints).containsExactly(*inlineSuggestionHints.toTypedArray())

        val sliceItems = slice.items
        // Title and subtitle are included in the generated dataset.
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
        assertThat(sliceItems.stream().anyMatch { it.format == SliceItem.FORMAT_IMAGE }).isTrue()

        // Attribution intent is attached.
        val actionItems =
            sliceItems.stream().filter { it.format == SliceItem.FORMAT_ACTION }.toList()
        assertThat(actionItems).hasSize(1)
        val actionItem = actionItems.first().action
        assertThat(actionItem).isNotNull()
        assertThat(actionItem.isBroadcast).isTrue()
    }

    @Test
    fun testConvert_augmentedAutofillInsight_noTitle_returnsEmptyDatasets() = kosmos.runTest {
        val icon =
            android.graphics.drawable.Icon.createWithResource(
                applicationContext,
                android.R.drawable.ic_menu_add,
            )
        val displayDetails = InsightDisplayDetails.Builder(icon).build()
        val optionInsight = AugmentedAutofillOptionInsight.Builder(displayDetails).build()
        val contextInsight = AugmentedAutofillInsight(listOf(optionInsight))

        val binder = IAutofillInsightConverterService.Stub.asInterface(underTest.onBind(null))
        binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)

        val datasetCaptor = argumentCaptor<MutableList<Dataset>>()
        verify(autofillManager)
            .notifySystemInlineSuggestions(eq(SESSION_ID), datasetCaptor.capture())
        assertThat(datasetCaptor.firstValue).hasSize(0)
    }

    @Test
    fun testConvert_secondaryUser_usesUserScopedAutofillManager() = kosmos.runTest {
        val secondaryUser = UserHandle.of(10)
        val mockUserContext: Context = spy(applicationContext)
        val mockUserAutofillManager: AutofillManager = mock()
        doReturn(mockUserAutofillManager)
            .`when`(mockUserContext)
            .getSystemService(AutofillManager::class.java)

        val spyContext = spy(applicationContext)
        doReturn(mockUserContext)
            .`when`(spyContext)
            .createContextAsUser(eq(secondaryUser), anyInt())

        val service =
            AutofillInsightConverterService(
                context = spyContext,
                autofillManager = autofillManager,
                mainExecutor = { it.run() },
            )
        service.attach(
            spyContext,
            null,
            AutofillInsightConverterService::class.java.name,
            null,
            mock(),
            null,
        )

        val title = "test title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val optionInsight = AugmentedAutofillOptionInsight.Builder(displayDetails).build()
        val contextInsight = AugmentedAutofillInsight(listOf(optionInsight))

        val inlineAutofillData =
            InlineAutofillData(INLINE_SUGGESTIONS_REQUEST, SESSION_ID, FOCUSED_ID, secondaryUser)

        val binder = IAutofillInsightConverterService.Stub.asInterface(service.onBind(null))
        binder.convert(ContextInsightWrapper(contextInsight), inlineAutofillData)

        verify(mockUserAutofillManager).notifySystemInlineSuggestions(eq(SESSION_ID), any())
    }

    @Test
    fun testConvert_nullAutofillManager_returnsSafely() = kosmos.runTest {
        val service =
            AutofillInsightConverterService(
                context = applicationContext,
                autofillManager = null,
                mainExecutor = { it.run() },
            )
        service.attach(
            applicationContext,
            null,
            AutofillInsightConverterService::class.java.name,
            null,
            mock(),
            null,
        )

        val title = "test title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val optionInsight = AugmentedAutofillOptionInsight.Builder(displayDetails).build()
        val contextInsight = AugmentedAutofillInsight(listOf(optionInsight))

        val binder = IAutofillInsightConverterService.Stub.asInterface(service.onBind(null))
        binder.convert(ContextInsightWrapper(contextInsight), INLINE_AUTOFILL_DATA)
    }

    @Test
    fun testConvert_secondaryUser_nullAutofillManager_returnsSafely() = kosmos.runTest {
        val secondaryUser = UserHandle.of(10)
        val mockUserContext: Context = mock()
        whenever(mockUserContext.getSystemService(AutofillManager::class.java)).thenReturn(null)

        val spyContext = spy(applicationContext)
        doReturn(mockUserContext)
            .`when`(spyContext)
            .createContextAsUser(eq(secondaryUser), anyInt())

        val service =
            AutofillInsightConverterService(
                context = spyContext,
                autofillManager = autofillManager,
                mainExecutor = { it.run() },
            )
        service.attach(
            spyContext,
            null,
            AutofillInsightConverterService::class.java.name,
            null,
            mock(),
            null,
        )

        val title = "test title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val optionInsight = AugmentedAutofillOptionInsight.Builder(displayDetails).build()
        val contextInsight = AugmentedAutofillInsight(listOf(optionInsight))

        val inlineAutofillData =
            InlineAutofillData(INLINE_SUGGESTIONS_REQUEST, SESSION_ID, FOCUSED_ID, secondaryUser)

        val binder = IAutofillInsightConverterService.Stub.asInterface(service.onBind(null))
        binder.convert(ContextInsightWrapper(contextInsight), inlineAutofillData)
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
                    Instant.now().toEpochMilli(),
                    ComponentName("test_package", "test_component"),
                    FOCUSED_ID,
                    AutofillValue.forText("test"),
                    INLINE_SUGGESTIONS_REQUEST,
                    Binder(),
                )
                .build()

        val INLINE_AUTOFILL_DATA =
            InlineAutofillData(
                INLINE_SUGGESTIONS_REQUEST,
                SESSION_ID,
                FOCUSED_ID,
                android.os.Process.myUserHandle(),
            )
    }
}
