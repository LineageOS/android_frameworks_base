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
import androidx.annotation.StringRes
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.Stability

/**
 * Returns a composite precondition that evaluates to [Allowed] if both this and [other] evaluate to [Allowed].
 */
infix fun Precondition.and(other: Precondition): Precondition = AndPrecondition(this, other)

/**
 * Returns a composite precondition that evaluates to [Allowed] if either this or [other] evaluate to [Allowed].
 */
infix fun Precondition.or(other: Precondition): Precondition = OrPrecondition(this, other)

/**
 * Returns a negated precondition that evaluates to [Allowed] if the receiver evaluates to [Disallowed].
 */
operator fun Precondition.not(): Precondition = NotPrecondition(this)

/**
 * Returns a negated precondition.
 */
fun Not(precondition: Precondition): Precondition = NotPrecondition(precondition)

/**
 * Returns a negated precondition with a custom localized reason.
 */
fun Not(precondition: Precondition, @StringRes reasonRes: Int): Precondition =
    NotPrecondition(precondition, reasonRes = reasonRes)

/**
 * Returns a negated precondition with a custom static reason string.
 */
fun Not(precondition: Precondition, reasonString: String): Precondition =
    NotPrecondition(precondition, reasonString = reasonString)

private class AndPrecondition(val left: Precondition, val right: Precondition) : Precondition {
    override fun getDescription(context: Context): String =
        "(${left.getDescription(context)}) and (${right.getDescription(context)})"

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val leftResult = left.evaluate(apiContext)
        if (leftResult != Allowed) return leftResult
        return right.evaluate(apiContext)
    }
}

private class OrPrecondition(val left: Precondition, val right: Precondition) : Precondition {
    override fun getDescription(context: Context): String =
        "(${left.getDescription(context)}) or (${right.getDescription(context)})"

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val leftResult = left.evaluate(apiContext)
        if (leftResult == Allowed) return Allowed

        val rightResult = right.evaluate(apiContext)
        if (rightResult == Allowed) return Allowed

        return leftResult
    }
}

private class NotPrecondition(
    val precondition: Precondition,
    @StringRes val reasonRes: Int? = null,
    val reasonString: String? = null
) : Precondition {
    override fun getDescription(context: Context): String =
        if (reasonRes != null) {
            context.getString(reasonRes)
        } else {
            reasonString ?: "Not (${precondition.getDescription(context)})"
        }

    override suspend fun evaluate(apiContext: ApiOperationContext): ApiPreconditions {
        val result = precondition.evaluate(apiContext)
        return if (result is Disallowed) {
            Allowed
        } else {
            if (reasonRes != null) {
                Custom(reasonRes, Stability.UNSTABLE)
            } else {
                Custom(
                    reasonString
                        ?: "Precondition was met: (${precondition.getDescription(apiContext.context)})",
                    Stability.UNSTABLE,
                )
            }
        }
    }
}
