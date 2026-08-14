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

package com.android.extensions.safetyevaluator;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link SafetyEvaluationResult}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluationResultTest {

    @Test
    public void testBuilderAndGetters_defaults() {
        SafetyEvaluationResult result =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW).build();
        assertThat(result.getDecisionCode()).isEqualTo(SafetyEvaluationResult.DECISION_ALLOW);
        assertThat(result.getReason()).isEmpty();
    }

    @Test
    public void testBuilderAndGetters_withReason() {
        SafetyEvaluationResult result =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_DENY)
                        .setReason("Policy violation: sensitive operation")
                        .build();
        assertThat(result.getDecisionCode()).isEqualTo(SafetyEvaluationResult.DECISION_DENY);
        assertThat(result.getReason()).isEqualTo("Policy violation: sensitive operation");
    }

    @Test
    public void testBuilderAndGetters_decisionCodes() {
        assertThat(
                        new SafetyEvaluationResult.Builder(
                                        SafetyEvaluationResult.DECISION_UNSPECIFIED)
                                .build()
                                .getDecisionCode())
                .isEqualTo(SafetyEvaluationResult.DECISION_UNSPECIFIED);

        assertThat(
                        new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW)
                                .build()
                                .getDecisionCode())
                .isEqualTo(SafetyEvaluationResult.DECISION_ALLOW);

        assertThat(
                        new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_DENY)
                                .build()
                                .getDecisionCode())
                .isEqualTo(SafetyEvaluationResult.DECISION_DENY);

        assertThat(
                        new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ASK_USER)
                                .build()
                                .getDecisionCode())
                .isEqualTo(SafetyEvaluationResult.DECISION_ASK_USER);
    }

    @Test
    public void testBuilder_setReasonNull_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW)
                                .setReason(null));
    }

    @Test
    public void testParcelAndUnparcel_withReason() {
        SafetyEvaluationResult original =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ASK_USER)
                        .setReason("Confirmation required")
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            SafetyEvaluationResult unparceled =
                    SafetyEvaluationResult.CREATOR.createFromParcel(parcel);
            assertThat(unparceled.getDecisionCode())
                    .isEqualTo(SafetyEvaluationResult.DECISION_ASK_USER);
            assertThat(unparceled.getReason()).isEqualTo("Confirmation required");
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testParcelAndUnparcel_defaultReason() {
        SafetyEvaluationResult original =
                new SafetyEvaluationResult.Builder(SafetyEvaluationResult.DECISION_ALLOW).build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            SafetyEvaluationResult unparceled =
                    SafetyEvaluationResult.CREATOR.createFromParcel(parcel);
            assertThat(unparceled.getDecisionCode())
                    .isEqualTo(SafetyEvaluationResult.DECISION_ALLOW);
            assertThat(unparceled.getReason()).isEmpty();
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }
}
