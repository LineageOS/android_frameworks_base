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

package com.android.systemui.personalcontext

import android.app.assist.ActivityId
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.platform.test.annotations.EnableFlags
import android.service.personalcontext.hint.BundleHint
import android.service.personalcontext.hint.PublishedContextHint
import android.service.personalcontext.insight.BundleInsight
import android.testing.AndroidTestingRunner
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.test.filters.SmallTest
import com.android.internal.app.IVoiceInteractionManagerService
import com.android.systemui.Flags.FLAG_ENABLE_ACE_AUTOFILL_REMOTE_APP_RENDERER
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import java.util.Random
import javax.crypto.spec.SecretKeySpec
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidTestingRunner::class)
@EnableFlags(FLAG_ENABLE_ACE_AUTOFILL_REMOTE_APP_RENDERER)
class AutofillRemoteAppRendererTest : SysuiTestCase() {

    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var autofillManager: AutofillManager
    @Mock private lateinit var voiceInteractionService: IVoiceInteractionManagerService

    private lateinit var underTest: AutofillRemoteAppRenderer

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        mContext.orCreateTestableResources.addOverride(
            R.string.config_autofillRemoteAppOriginPackage,
            PACKAGE_NAME_ANDROID,
        )
        `when`(voiceInteractionService.isSessionRunning).thenReturn(true)
        underTest =
            AutofillRemoteAppRenderer(
                mContext,
                packageManager,
                autofillManager,
                voiceInteractionService,
            )
    }

    @Test
    fun onRender_validOriginHintSignedWithPlatformKey_performsAutofillRemoteApp() {
        // Given an origin hint signed by the platform with valid remote autofill payload
        `when`(packageManager.checkSignatures(PACKAGE_NAME_ANDROID, PACKAGE_NAME_ANDROID))
            .thenReturn(PackageManager.SIGNATURE_MATCH)
        val targetToken = Binder()
        val activityIdentifier = ActivityId(TASK_ID, targetToken)
        val autofillIdentifier = AutofillId(VIEW_ID)
        val hintBundle =
            Bundle().apply {
                putBundle(EXTRA_PAYLOAD, Bundle().apply { putString(KEY_TEXT, TEXT_TO_PASTE) })
                putParcelable(EXTRA_AUTOFILL_ID, autofillIdentifier)
                putParcelable(EXTRA_ACTIVITY_ID, activityIdentifier)
            }
        val bundleHint =
            BundleHint.Builder()
                .setHintTypeName(AutofillRemoteAppRenderer.HINT_TYPE_AUTOFILL_REMOTE_APP)
                .setDataBundle(hintBundle)
                .build()
        val publishedHint =
            PublishedContextHint.Builder(bundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_ANDROID)
                .build()
        val insight =
            BundleInsight.Builder()
                .setInsightTypeName(AutofillRemoteAppRenderer.TYPE_AUTOFILL_REMOTE_APP)
                .addOriginHint(publishedHint)
                .build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then autofillRemoteApp is invoked with the expected parameters
        assertThat(result).isTrue()
        verify(autofillManager)
            .autofillRemoteApp(autofillIdentifier, TEXT_TO_PASTE, targetToken, TASK_ID)
    }

    @Test
    fun onRender_unrelatedHintTypeName_doesNotPerformAutofill() {
        // Given an origin hint with an unrelated hint type name
        val targetToken = Binder()
        val activityIdentifier = ActivityId(TASK_ID, targetToken)
        val autofillIdentifier = AutofillId(VIEW_ID)
        val hintBundle =
            Bundle().apply {
                putBundle(EXTRA_PAYLOAD, Bundle().apply { putString(KEY_TEXT, TEXT_TO_PASTE) })
                putParcelable(EXTRA_AUTOFILL_ID, autofillIdentifier)
                putParcelable(EXTRA_ACTIVITY_ID, activityIdentifier)
            }
        val bundleHint =
            BundleHint.Builder()
                .setHintTypeName(UNRELATED_HINT_TYPE)
                .setDataBundle(hintBundle)
                .build()
        val publishedHint =
            PublishedContextHint.Builder(bundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_ANDROID)
                .build()
        val insight =
            BundleInsight.Builder()
                .setInsightTypeName(AutofillRemoteAppRenderer.TYPE_AUTOFILL_REMOTE_APP)
                .addOriginHint(publishedHint)
                .build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then the insight is consumed, signature checking is short-circuited, and no autofill
        // operation is performed
        assertThat(result).isTrue()
        verify(packageManager, never()).checkSignatures(anyString(), anyString())
        verifyNoMoreInteractions(autofillManager)
    }

    @Test
    fun onRender_multipleOriginHints_findsAutofillRemoteAppHintAndPerformsAutofill() {
        // Given multiple origin hints where one is unrelated and one is valid remote autofill hint
        `when`(packageManager.checkSignatures(PACKAGE_NAME_ANDROID, PACKAGE_NAME_ANDROID))
            .thenReturn(PackageManager.SIGNATURE_MATCH)
        val targetToken = Binder()
        val activityIdentifier = ActivityId(TASK_ID, targetToken)
        val autofillIdentifier = AutofillId(VIEW_ID)
        val unrelatedBundleHint =
            BundleHint.Builder()
                .setHintTypeName(UNRELATED_HINT_TYPE)
                .setDataBundle(Bundle())
                .build()
        val unrelatedPublishedHint =
            PublishedContextHint.Builder(unrelatedBundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_ANDROID)
                .build()
        val validHintBundle =
            Bundle().apply {
                putBundle(EXTRA_PAYLOAD, Bundle().apply { putString(KEY_TEXT, TEXT_TO_PASTE) })
                putParcelable(EXTRA_AUTOFILL_ID, autofillIdentifier)
                putParcelable(EXTRA_ACTIVITY_ID, activityIdentifier)
            }
        val validBundleHint =
            BundleHint.Builder()
                .setHintTypeName(AutofillRemoteAppRenderer.HINT_TYPE_AUTOFILL_REMOTE_APP)
                .setDataBundle(validHintBundle)
                .build()
        val validPublishedHint =
            PublishedContextHint.Builder(validBundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_ANDROID)
                .build()
        val insight =
            BundleInsight.Builder()
                .setInsightTypeName(AutofillRemoteAppRenderer.TYPE_AUTOFILL_REMOTE_APP)
                .addOriginHint(unrelatedPublishedHint)
                .addOriginHint(validPublishedHint)
                .build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then autofillRemoteApp is invoked with the expected parameters
        assertThat(result).isTrue()
        verify(autofillManager)
            .autofillRemoteApp(autofillIdentifier, TEXT_TO_PASTE, targetToken, TASK_ID)
    }

    @Test
    fun onRender_nonMatchingSignature_doesNotPerformAutofill() {
        // Given an origin hint with non-matching platform signature
        `when`(packageManager.checkSignatures(PACKAGE_NAME_THIRD_PARTY, PACKAGE_NAME_ANDROID))
            .thenReturn(PackageManager.SIGNATURE_NO_MATCH)
        val targetToken = Binder()
        val activityIdentifier = ActivityId(TASK_ID, targetToken)
        val autofillIdentifier = AutofillId(VIEW_ID)
        val hintBundle =
            Bundle().apply {
                putBundle(EXTRA_PAYLOAD, Bundle().apply { putString(KEY_TEXT, TEXT_TO_PASTE) })
                putParcelable(EXTRA_AUTOFILL_ID, autofillIdentifier)
                putParcelable(EXTRA_ACTIVITY_ID, activityIdentifier)
            }
        val bundleHint =
            BundleHint.Builder()
                .setHintTypeName(AutofillRemoteAppRenderer.HINT_TYPE_AUTOFILL_REMOTE_APP)
                .setDataBundle(hintBundle)
                .build()
        val publishedHint =
            PublishedContextHint.Builder(bundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_THIRD_PARTY)
                .build()
        val insight =
            BundleInsight.Builder()
                .setInsightTypeName(AutofillRemoteAppRenderer.TYPE_AUTOFILL_REMOTE_APP)
                .addOriginHint(publishedHint)
                .build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then the insight is consumed but no autofill operation is performed
        assertThat(result).isTrue()
        verifyNoMoreInteractions(autofillManager)
    }

    @Test
    fun onRender_voiceSessionNotRunning_doesNotPerformAutofill() {
        // Given a voice interaction session is not actively running
        `when`(voiceInteractionService.isSessionRunning).thenReturn(false)
        val targetToken = Binder()
        val activityIdentifier = ActivityId(TASK_ID, targetToken)
        val autofillIdentifier = AutofillId(VIEW_ID)
        val hintBundle =
            Bundle().apply {
                putBundle(EXTRA_PAYLOAD, Bundle().apply { putString(KEY_TEXT, TEXT_TO_PASTE) })
                putParcelable(EXTRA_AUTOFILL_ID, autofillIdentifier)
                putParcelable(EXTRA_ACTIVITY_ID, activityIdentifier)
            }
        val bundleHint =
            BundleHint.Builder()
                .setHintTypeName(AutofillRemoteAppRenderer.HINT_TYPE_AUTOFILL_REMOTE_APP)
                .setDataBundle(hintBundle)
                .build()
        val publishedHint =
            PublishedContextHint.Builder(bundleHint, generateSignedHintKey())
                .setOriginatingPackage(PACKAGE_NAME_ANDROID)
                .build()
        val insight =
            BundleInsight.Builder()
                .setInsightTypeName(AutofillRemoteAppRenderer.TYPE_AUTOFILL_REMOTE_APP)
                .addOriginHint(publishedHint)
                .build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then the insight is consumed but no autofill operation is performed
        assertThat(result).isTrue()
        verifyNoMoreInteractions(autofillManager)
    }

    @Test
    fun onRender_differentInsightType_returnsFalse() {
        // Given an insight with an unrelated type name
        val insight = BundleInsight.Builder().setInsightTypeName(UNRELATED_TYPE).build()

        // When onRender is invoked
        val result = underTest.onRender(insight)

        // Then onRender returns false without performing autofill
        assertThat(result).isFalse()
        verifyNoMoreInteractions(autofillManager)
    }

    private companion object {
        const val TASK_ID = 101
        const val VIEW_ID = 202
        const val TEXT_TO_PASTE = "Hello from ACE"
        const val PACKAGE_NAME_ANDROID = "android"
        const val PACKAGE_NAME_THIRD_PARTY = "com.example.thirdparty"
        const val UNRELATED_TYPE = "UnrelatedInsightType"
        const val UNRELATED_HINT_TYPE = "UnrelatedHintType"
        const val EXTRA_PAYLOAD = "message_payload"
        const val EXTRA_AUTOFILL_ID = "autofill_id"
        const val EXTRA_ACTIVITY_ID = "activity_id"
        const val KEY_TEXT = "text"

        /** Generates a cryptographic secret key for signing hints in tests. */
        fun generateSignedHintKey(): SecretKeySpec {
            val key = ByteArray(64)
            Random().nextBytes(key)
            return SecretKeySpec(key, PublishedContextHint.HMAC_ALGORITHM)
        }
    }
}
