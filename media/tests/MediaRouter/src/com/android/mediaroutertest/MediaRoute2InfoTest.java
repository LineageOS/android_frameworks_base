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
package com.android.mediaroutertest;

import static android.media.MediaRoute2Info.ROUTING_TYPE_OTHER;
import static android.media.MediaRoute2Info.ROUTING_TYPE_REMOTE;

import static com.google.common.truth.Truth.assertThat;

import android.media.MediaRoute2Info;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.Set;

/** Unit tests for {@link MediaRoute2Info}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class MediaRoute2InfoTest {

    private static final String UNKNOWN_TYPE_STRING = "UNKNOWN";

    @Test
    public void getRoutingTypeString_coversAllConstants() throws Exception {
        for (Field field : MediaRoute2Info.class.getDeclaredFields()) {
            if (field.getName().startsWith("ROUTING_TYPE_") && field.getType() == int.class) {
                int constantValue = field.getInt(/* obj= */ null);
                String routingTypeString = MediaRoute2Info.getRoutingTypeString(constantValue);
                assertThat(routingTypeString.startsWith(UNKNOWN_TYPE_STRING)).isFalse();
            }
        }
    }

    @Test
    public void isPrivilegedRoutingType_coversAllConstants() throws Exception {
        for (Field field : MediaRoute2Info.class.getDeclaredFields()) {
            if (field.getName().startsWith("ROUTING_TYPE_")) {
                assertThat(field.getType()).isSameInstanceAs(int.class);
                int constantValue = field.getInt(/* obj= */ null);
                boolean isPrivileged = MediaRoute2Info.isPrivilegedRoutingType(constantValue);
                boolean expectedIsPrivileged =
                        !Set.of(ROUTING_TYPE_REMOTE, ROUTING_TYPE_OTHER).contains(constantValue);
                assertThat(isPrivileged).isEqualTo(expectedIsPrivileged);
            }
        }
    }

    // This test prevents the other test from becoming stale if the unknown type string changes.
    @Test
    public void invalidConstantHasExpectedValue() {
        assertThat(MediaRoute2Info.getRoutingTypeString(Integer.MAX_VALUE))
                .startsWith(UNKNOWN_TYPE_STRING);
    }

    @Test
    public void equals_withIdenticalFields_returnsTrue() {
        MediaRoute2Info route1 = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .build();
        MediaRoute2Info route2 = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .build();

        assertThat(route1).isEqualTo(route2);
        assertThat(route1.hashCode()).isEqualTo(route2.hashCode());
    }

    @Test
    public void equals_withDifferentFields_returnsFalse() {
        MediaRoute2Info route1 = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .build();
        MediaRoute2Info route2 = new MediaRoute2Info.Builder("id2", "name")
                .addFeature("feature")
                .build();

        assertThat(route1).isNotEqualTo(route2);
    }

    @Test
    public void equals_withDifferentExtras_returnsTrue() {
        Bundle extras1 = new Bundle();
        extras1.putString("key", "value1");
        MediaRoute2Info route1 = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setExtras(extras1)
                .build();

        Bundle extras2 = new Bundle();
        extras2.putString("key", "value2");
        MediaRoute2Info route2 = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setExtras(extras2)
                .build();

        assertThat(route1).isEqualTo(route2);
    }

    @Test
    public void getId_withProviderId_returnsUniqueId() {
        MediaRoute2Info route = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setProviderId("providerId")
                .build();
        // MediaRouter2Utils.toUniqueId("providerId", "id") -> "providerId:id"
        assertThat(route.getId()).isEqualTo("providerId:id");
    }

    @Test
    public void isVisibleTo_publicVisibility_returnsTrue() {
        MediaRoute2Info route = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setVisibilityPublic()
                .build();
        assertThat(route.isVisibleTo("com.example.any")).isTrue();
    }

    @Test
    public void isVisibleTo_providerPackage_returnsTrue() {
        MediaRoute2Info route = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setProviderPackageName("com.example.provider")
                .setVisibilityRestricted(Set.of())
                .build();
        assertThat(route.isVisibleTo("com.example.provider")).isTrue();
    }

    @Test
    public void isVisibleTo_allowedPackage_returnsTrue() {
        MediaRoute2Info route = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setVisibilityRestricted(Set.of("com.example.allowed"))
                .build();
        assertThat(route.isVisibleTo("com.example.allowed")).isTrue();
        assertThat(route.isVisibleTo("com.example.other")).isFalse();
    }

    @Test
    public void isVisibleTo_privilegedAccess_returnsTrueWhenCallerIsPrivileged() {
        MediaRoute2Info route = new MediaRoute2Info.Builder("id", "name")
                .addFeature("feature")
                .setVisibilityRestricted(Set.of(), /* alsoAllowPrivileged= */ true)
                .build();
        assertThat(route.isVisibleTo("com.example.other",
                /* callerIsPrivileged= */ true)).isTrue();
        assertThat(route.isVisibleTo("com.example.other",
                /* callerIsPrivileged= */ false)).isFalse();
    }
}
