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

import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ExecuteAppFunctionRequestSafetyEvent}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ExecuteAppFunctionRequestSafetyEventTest {

    private static ExecuteAppFunctionRequest createTestRequest() {
        return new ExecuteAppFunctionRequest.Builder("com.target.app", "testFunction").build();
    }

    @Test
    public void testBuilderAndGetters() {
        String callingPackage = "com.example.caller";
        ExecuteAppFunctionRequest request = createTestRequest();

        ExecuteAppFunctionRequestSafetyEvent event =
                new ExecuteAppFunctionRequestSafetyEvent.Builder(callingPackage, request)
                        .setEventId("event_req_1")
                        .setTimestampNanos(9988776655L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .build();

        assertThat(event.getEventId()).isEqualTo("event_req_1");
        assertThat(event.getTimestampNanos()).isEqualTo(9988776655L);
        assertThat(event.getEventType())
                .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST);
        assertThat(event.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getExecuteAppFunctionRequest().getTargetPackageName())
                .isEqualTo(request.getTargetPackageName());
        assertThat(event.getExecuteAppFunctionRequest().getFunctionIdentifier())
                .isEqualTo(request.getFunctionIdentifier());
    }

    @Test
    public void testBuilder_nullArguments_throwsNullPointerException() {
        ExecuteAppFunctionRequest request = createTestRequest();

        assertThrows(
                NullPointerException.class,
                () -> new ExecuteAppFunctionRequestSafetyEvent.Builder(null, request));
        assertThrows(
                NullPointerException.class,
                () -> new ExecuteAppFunctionRequestSafetyEvent.Builder("com.example.caller", null));
    }

    @Test
    public void testParcelAndUnparcel() {
        String callingPackage = "com.example.caller";
        ExecuteAppFunctionRequest request = createTestRequest();

        ExecuteAppFunctionRequestSafetyEvent original =
                new ExecuteAppFunctionRequestSafetyEvent.Builder(callingPackage, request)
                        .setEventId("parcel_req_id")
                        .setTimestampNanos(123123123L)
                        .setFlags(SafetyEvent.FLAG_NONE)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            ExecuteAppFunctionRequestSafetyEvent unparceled =
                    ExecuteAppFunctionRequestSafetyEvent.CREATOR.createFromParcel(parcel);

            assertThat(unparceled.getEventId()).isEqualTo("parcel_req_id");
            assertThat(unparceled.getTimestampNanos()).isEqualTo(123123123L);
            assertThat(unparceled.getEventType())
                    .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST);
            assertThat(unparceled.getFlags()).isEqualTo(SafetyEvent.FLAG_NONE);
            assertThat(unparceled.getCallingPackageName()).isEqualTo(callingPackage);
            assertThat(unparceled.getExecuteAppFunctionRequest().getTargetPackageName())
                    .isEqualTo("com.target.app");
            assertThat(unparceled.getExecuteAppFunctionRequest().getFunctionIdentifier())
                    .isEqualTo("testFunction");
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testPolymorphicParcel() {
        String callingPackage = "com.example.caller";
        ExecuteAppFunctionRequest request = createTestRequest();

        ExecuteAppFunctionRequestSafetyEvent original =
                new ExecuteAppFunctionRequestSafetyEvent.Builder(callingPackage, request)
                        .setEventId("poly_req_id")
                        .setTimestampNanos(456456L)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            SafetyEvent unparceled = SafetyEvent.CREATOR.createFromParcel(parcel);
            assertThat(unparceled).isInstanceOf(ExecuteAppFunctionRequestSafetyEvent.class);
            assertThat(unparceled.getEventId()).isEqualTo("poly_req_id");
            assertThat(unparceled.getEventType())
                    .isEqualTo(SafetyEvent.EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testClose_isSafeNoOp() {
        ExecuteAppFunctionRequestSafetyEvent event =
                new ExecuteAppFunctionRequestSafetyEvent.Builder(
                                "com.example.caller", createTestRequest())
                        .build();
        event.close();
        event.close();
    }
}
