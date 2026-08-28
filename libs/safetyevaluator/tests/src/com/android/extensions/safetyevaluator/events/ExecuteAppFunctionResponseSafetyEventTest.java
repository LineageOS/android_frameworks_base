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

package com.android.extensions.safetyevaluator.events;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ExecuteAppFunctionResponseSafetyEvent}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ExecuteAppFunctionResponseSafetyEventTest {

    private static ExecuteAppFunctionResponse createTestResponse() {
        GenericDocument resultDoc =
                new GenericDocument.Builder<>("namespace", "id", "schemaType").build();
        return new ExecuteAppFunctionResponse(resultDoc);
    }

    @Test
    public void testBuilderAndGetters() {
        String callingPackage = "com.example.caller";
        String targetPackage = "com.example.target";
        ExecuteAppFunctionResponse response = createTestResponse();

        ExecuteAppFunctionResponseSafetyEvent event =
                new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                callingPackage, targetPackage, response)
                        .setEventId("event_resp_1")
                        .setTimestampNanos(3344556677L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .build();

        assertThat(event.getEventId()).isEqualTo("event_resp_1");
        assertThat(event.getTimestampNanos()).isEqualTo(3344556677L);
        assertThat(event.getEventType())
                .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE);
        assertThat(event.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getTargetPackageName()).isEqualTo(targetPackage);
        assertThat(event.getExecuteAppFunctionResponse().getResultDocument())
                .isEqualTo(response.getResultDocument());
    }

    @Test
    public void testBuilder_nullArguments_throwsNullPointerException() {
        ExecuteAppFunctionResponse response = createTestResponse();

        assertThrows(
                NullPointerException.class,
                () ->
                        new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                null, "com.example.target", response));
        assertThrows(
                NullPointerException.class,
                () ->
                        new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                "com.example.caller", null, response));
        assertThrows(
                NullPointerException.class,
                () ->
                        new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                "com.example.caller", "com.example.target", null));
    }

    @Test
    public void testParcelAndUnparcel() {
        String callingPackage = "com.example.caller";
        String targetPackage = "com.example.target";
        ExecuteAppFunctionResponse response = createTestResponse();

        ExecuteAppFunctionResponseSafetyEvent original =
                new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                callingPackage, targetPackage, response)
                        .setEventId("parcel_resp_id")
                        .setTimestampNanos(4455667788L)
                        .setFlags(SafetyEvent.FLAG_NONE)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            ExecuteAppFunctionResponseSafetyEvent unparceled =
                    ExecuteAppFunctionResponseSafetyEvent.CREATOR.createFromParcel(parcel);

            assertThat(unparceled.getEventId()).isEqualTo("parcel_resp_id");
            assertThat(unparceled.getTimestampNanos()).isEqualTo(4455667788L);
            assertThat(unparceled.getEventType())
                    .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE);
            assertThat(unparceled.getFlags()).isEqualTo(SafetyEvent.FLAG_NONE);
            assertThat(unparceled.getCallingPackageName()).isEqualTo(callingPackage);
            assertThat(unparceled.getTargetPackageName()).isEqualTo(targetPackage);
            assertThat(unparceled.getExecuteAppFunctionResponse().getResultDocument())
                    .isEqualTo(response.getResultDocument());
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testPolymorphicParcel() {
        String callingPackage = "com.example.caller";
        String targetPackage = "com.example.target";
        ExecuteAppFunctionResponse response = createTestResponse();

        ExecuteAppFunctionResponseSafetyEvent original =
                new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                callingPackage, targetPackage, response)
                        .setEventId("poly_resp_id")
                        .setTimestampNanos(789789L)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            SafetyEvent unparceled = SafetyEvent.CREATOR.createFromParcel(parcel);
            assertThat(unparceled).isInstanceOf(ExecuteAppFunctionResponseSafetyEvent.class);
            assertThat(unparceled.getEventId()).isEqualTo("poly_resp_id");
            assertThat(unparceled.getEventType())
                    .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testClose_isSafeNoOp() {
        ExecuteAppFunctionResponseSafetyEvent event =
                new ExecuteAppFunctionResponseSafetyEvent.Builder(
                                "com.example.caller", "com.example.target", createTestResponse())
                        .build();
        event.close();
        event.close();
    }
}
