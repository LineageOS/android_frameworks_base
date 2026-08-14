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

import android.os.Bundle;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** Unit tests for {@link AppInteractionSessionCreateSafetyEvent}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AppInteractionSessionCreateSafetyEventTest {

    @Test
    public void testBuilderAndGetters_defaults() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.target1", "com.example.target2");

        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setEventId("event_create_1")
                        .setTimestampNanos(123456789L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .build();

        assertThat(event.getEventId()).isEqualTo("event_create_1");
        assertThat(event.getTimestampNanos()).isEqualTo(123456789L);
        assertThat(event.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_CREATE);
        assertThat(event.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getRequestedTargetPackages())
                .containsExactlyElementsIn(targetPackages)
                .inOrder();
        assertThat(event.getExtras().isEmpty()).isTrue();
    }

    @Test
    public void testBuilderAndGetters_withExtras() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.target");
        Bundle extras = new Bundle();
        extras.putString("test_key", "test_value");

        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setExtras(extras)
                        .build();

        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getRequestedTargetPackages()).containsExactlyElementsIn(targetPackages);
        assertThat(event.getExtras().getString("test_key")).isEqualTo("test_value");
    }

    @Test
    public void testBuilder_nullArguments_throwsNullPointerException() {
        List<String> targetPackages = List.of("com.example.target");

        assertThrows(
                NullPointerException.class,
                () -> new AppInteractionSessionCreateSafetyEvent.Builder(null, targetPackages));
        assertThrows(
                NullPointerException.class,
                () ->
                        new AppInteractionSessionCreateSafetyEvent.Builder(
                                "com.example.caller", null));
        assertThrows(
                NullPointerException.class,
                () ->
                        new AppInteractionSessionCreateSafetyEvent.Builder(
                                        "com.example.caller", targetPackages)
                                .setExtras(null));
    }

    @Test
    public void testParcelAndUnparcel() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.target1", "com.example.target2");
        Bundle extras = new Bundle();
        extras.putString("extra_key", "extra_val");

        AppInteractionSessionCreateSafetyEvent original =
                new AppInteractionSessionCreateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setEventId("parcel_test_id")
                        .setTimestampNanos(987654321L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .setExtras(extras)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            AppInteractionSessionCreateSafetyEvent unparceled =
                    AppInteractionSessionCreateSafetyEvent.CREATOR.createFromParcel(parcel);

            assertThat(unparceled.getEventId()).isEqualTo("parcel_test_id");
            assertThat(unparceled.getTimestampNanos()).isEqualTo(987654321L);
            assertThat(unparceled.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_CREATE);
            assertThat(unparceled.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
            assertThat(unparceled.getCallingPackageName()).isEqualTo(callingPackage);
            assertThat(unparceled.getRequestedTargetPackages())
                    .containsExactlyElementsIn(targetPackages)
                    .inOrder();
            assertThat(unparceled.getExtras().getString("extra_key")).isEqualTo("extra_val");
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testClose_isSafeNoOp() {
        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(
                                "com.example.caller", List.of("com.example.target"))
                        .build();
        event.close();
        event.close();
    }
}
