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

package com.android.settingslib.metadata.preferencesapi.preconditions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.IntroducedVersion.API_BAKLAVA
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.ApiPreferenceConfigBuilder
import com.android.settingslib.metadata.preferencesapi.multiusers.ManagementScope.OWN_USER
import com.android.settingslib.metadata.preferencesapi.multiusers.PreferenceTarget.USER
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.test.R
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@RunWith(AndroidJUnit4::class)
class PreconditionCompositionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val apiContext = mock<ApiContext>()
    private val apiOperationContext = ApiOperationContext(
        context = context,
        apiContext = apiContext,
        parameters = ValidatedKeyParameters.EMPTY
    )

    private val allowedPrecondition = FakePrecondition("Allowed", Allowed)
    private val disallowedPrecondition =
        FakePrecondition("Disallowed", Custom("Failed", PreconditionStability.UNSTABLE))

    @Test
    fun description_isCombinedCorrectly() {
        val compositeAnd = allowedPrecondition and disallowedPrecondition
        assertThat(compositeAnd.getDescription(context)).isEqualTo("(Allowed) and (Disallowed)")

        val compositeOr = allowedPrecondition or disallowedPrecondition
        assertThat(compositeOr.getDescription(context)).isEqualTo("(Allowed) or (Disallowed)")
    }

    @Test
    fun evaluate_allowedAndAllowed_returnsAllowed() = runTest {
        val p1 = FakePrecondition("P1", Allowed)
        val p2 = FakePrecondition("P2", Allowed)
        val composite = p1 and p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun evaluate_disallowedAndAllowed_returnsLeftDisallowed_andShortCircuits() = runTest {
        val p1 = FakePrecondition("Left", Custom("LeftFailed", PreconditionStability.UNSTABLE))
        val p2 = FakePrecondition("Right", Allowed)
        val composite = p1 and p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(p1.result)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(0)
    }

    @Test
    fun evaluate_allowedAndDisallowed_returnsRightDisallowed() = runTest {
        val p1 = FakePrecondition("Left", Allowed)
        val p2 = FakePrecondition("Right", Custom("RightFailed", PreconditionStability.UNSTABLE))
        val composite = p1 and p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(p2.result)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun evaluate_allowedOrAllowed_returnsAllowed_andShortCircuits() = runTest {
        val p1 = FakePrecondition("P1", Allowed)
        val p2 = FakePrecondition("P2", Allowed)
        val composite = p1 or p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(0)
    }

    @Test
    fun evaluate_disallowedOrAllowed_returnsAllowed() = runTest {
        val p1 = FakePrecondition("Left", Custom("LeftFailed", PreconditionStability.UNSTABLE))
        val p2 = FakePrecondition("Right", Allowed)
        val composite = p1 or p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun evaluate_allowedOrDisallowed_returnsAllowed_andShortCircuits() = runTest {
        val p1 = FakePrecondition("Left", Allowed)
        val p2 = FakePrecondition("Right", Custom("RightFailed", PreconditionStability.UNSTABLE))
        val composite = p1 or p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(0)
    }

    @Test
    fun evaluate_disallowedOrDisallowed_returnsLeftDisallowed() = runTest {
        val p1 = FakePrecondition("Left", Custom("LeftFailed", PreconditionStability.UNSTABLE))
        val p2 = FakePrecondition("Right", Custom("RightFailed", PreconditionStability.UNSTABLE))
        val composite = p1 or p2

        val result = composite.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(p1.result)
        assertThat(p1.evaluateCalled).isEqualTo(1)
        assertThat(p2.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun not_description_isNegated() {
        val negated = !allowedPrecondition
        assertThat(negated.getDescription(context)).isEqualTo("Not (Allowed)")
    }

    @Test
    fun not_evaluate_allowed_returnsDisallowed() = runTest {
        val p = FakePrecondition("P", Allowed)
        val negated = !p

        val result = negated.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Disallowed::class.java)
        assertThat((result as Disallowed).getReason(context)).isEqualTo("Precondition was met: (P)")
        assertThat(p.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun not_evaluate_disallowed_returnsAllowed() = runTest {
        val p = FakePrecondition("P", Custom("Failed", PreconditionStability.UNSTABLE))
        val negated = !p

        val result = negated.evaluate(apiOperationContext)

        assertThat(result).isEqualTo(Allowed)
        assertThat(p.evaluateCalled).isEqualTo(1)
    }

    @Test
    fun dsl_acceptsCompositeAndPrecondition() = runTest {
        val p1 = FakePrecondition("P1", Allowed)
        val p2 = FakePrecondition("P2", Allowed)

        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null },
        ).apply {
            precondition(p1 and p2)
            get { execute { true } }
        }.build()

        assertThat(preference.preconditions.size).isEqualTo(1)
        val composite = preference.preconditions.first()
        assertThat(composite.getDescription(context)).isEqualTo("(P1) and (P2)")

        val result = composite.evaluate(apiOperationContext)
        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun dsl_acceptsCompositeOrPrecondition() = runTest {
        val p1 = FakePrecondition("P1", Allowed)
        val p2 = FakePrecondition("P2", Allowed)

        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            precondition(p1 or p2)
            get { execute { true } }
        }.build()

        assertThat(preference.preconditions.size).isEqualTo(1)
        val composite = preference.preconditions.first()
        assertThat(composite.getDescription(context)).isEqualTo("(P1) or (P2)")

        val result = composite.evaluate(apiOperationContext)
        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun dsl_acceptsNegatedPrecondition() = runTest {
        val p = FakePrecondition("P", Custom("Failed", PreconditionStability.UNSTABLE))

        val preference = ApiPreferenceConfigBuilder(
            "key",
            R.string.preference_purpose1,
            AnyBoolean,
            API_BAKLAVA,
            USER(canManage = OWN_USER),
            null,
            emptyList(),
            { null },
            { null }
        ).apply {
            precondition(!p)
            get { execute { true } }
        }.build()

        assertThat(preference.preconditions.size).isEqualTo(1)
        val negated = preference.preconditions.first()
        assertThat(negated.getDescription(context)).isEqualTo("Not (P)")

        val result = negated.evaluate(apiOperationContext)
        assertThat(result).isEqualTo(Allowed)
    }

    @Test
    fun Not_withReasonString_description_isCustomReason() {
        val negated = Not(allowedPrecondition, reasonString = "Custom Reason")
        assertThat(negated.getDescription(context)).isEqualTo("Custom Reason")
    }

    @Test
    fun Not_withReasonRes_description_isResolvedCustomReason() {
        val mockContext = mock<Context>()
        val customReasonRes = R.string.preconditions_description1
        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason Resolved"
        }

        val negated = Not(allowedPrecondition, reasonRes = customReasonRes)
        assertThat(negated.getDescription(mockContext)).isEqualTo("Custom Reason Resolved")
    }

    @Test
    fun Not_withReasonString_evaluate_allowed_returnsDisallowedWithCustomReason() = runTest {
        val p = FakePrecondition("P", Allowed)
        val negated = Not(p, reasonString = "Custom Reason")

        val result = negated.evaluate(apiOperationContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(context)).isEqualTo("Custom Reason")
    }

    @Test
    fun Not_withReasonRes_evaluate_allowed_returnsDisallowedWithCustomReason() = runTest {
        val p = FakePrecondition("P", Allowed)
        val customReasonRes = R.string.preconditions_description1
        val negated = Not(p, reasonRes = customReasonRes)

        val mockContext = mock<Context>()
        mockContext.stub {
            on { getString(customReasonRes) } doReturn "Custom Reason Resolved"
        }
        val apiOpContext = ApiOperationContext(
            context = mockContext,
            apiContext = apiContext,
            parameters = ValidatedKeyParameters.EMPTY
        )

        val result = negated.evaluate(apiOpContext)

        assertThat(result).isInstanceOf(Custom::class.java)
        assertThat((result as Custom).getReason(mockContext)).isEqualTo("Custom Reason Resolved")
    }

    private class FakePrecondition(
        private val desc: String,
        val result: ApiPreconditions
    ) : Precondition {
        var evaluateCalled = 0
            private set

        override fun getDescription(context: Context): String = desc

        override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
            evaluateCalled++
            return result
        }
    }
}
