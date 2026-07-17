/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.core;

import static com.google.common.truth.Truth.assertThat;

import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.app.people.flags.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public class EntityInternalTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testBuilder() {
        EntityId id = EntityId.name("test");
        EntityInternal entityInternal = new EntityInternal.Builder(id).build();

        assertThat(entityInternal.getCore().getId()).isEqualTo(id);
        assertThat(entityInternal.getFeatures().size()).isEqualTo(0);
    }

    @Test
    public void testAddOrMergeFeature_newFeatures() {
        EntityId id = EntityId.name("test");
        Feature feature1 = Feature.stringFeature(List.of("val1"));
        Feature feature2 = Feature.longFeature(List.of(100L));

        EntityInternal entityInternal =
                new EntityInternal.Builder(id)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME, feature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS, feature2)
                        .build();

        assertThat(entityInternal.getFeatures().size()).isEqualTo(2);
        assertThat(entityInternal.getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME))
                .isEqualTo(feature1);
        assertThat(entityInternal.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS))
                .isEqualTo(feature2);
    }

    @Test
    public void testAddOrMergeFeature_mergeSameKind() {
        EntityId id = EntityId.name("test");

        Feature stringFeature1 = Feature.stringFeature(List.of("s1"));
        Feature stringFeature2 = Feature.stringFeature(List.of("s2"));

        Feature longFeature1 = Feature.longFeature(List.of(1L));
        Feature longFeature2 = Feature.longFeature(List.of(2L));

        Feature doubleFeature1 = Feature.doubleFeature(List.of(1.1));
        Feature doubleFeature2 = Feature.doubleFeature(List.of(2.2));

        Feature booleanFeature1 = Feature.booleanFeature(List.of(true));
        Feature booleanFeature2 = Feature.booleanFeature(List.of(false));

        Feature bytesFeature1 = Feature.bytesFeature(List.of(new byte[] {1}));
        Feature bytesFeature2 = Feature.bytesFeature(List.of(new byte[] {2}));

        EntityInternal entityInternal =
                new EntityInternal.Builder(id)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME, stringFeature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME, stringFeature2)
                        .addOrMergeFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS, longFeature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS, longFeature2)
                        .addOrMergeFeature(FeatureId.FEATURE_SHORTCUT_RANK, doubleFeature1)
                        .addOrMergeFeature(FeatureId.FEATURE_SHORTCUT_RANK, doubleFeature2)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_IS_STARRED, booleanFeature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_IS_STARRED, booleanFeature2)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_PINNED_POSITION, bytesFeature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_PINNED_POSITION, bytesFeature2)
                        .build();

        assertThat(
                        entityInternal
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactlyElementsIn(List.of("s1", "s2"))
                .inOrder();
        assertThat(
                        entityInternal
                                .getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS)
                                .getLongValues())
                .containsExactlyElementsIn(List.of(1L, 2L))
                .inOrder();
        assertThat(entityInternal.getFeature(FeatureId.FEATURE_SHORTCUT_RANK).getDoubleValues())
                .containsExactlyElementsIn(List.of(1.1, 2.2))
                .inOrder();
        assertThat(
                        entityInternal
                                .getFeature(FeatureId.FEATURE_CONTACT_IS_STARRED)
                                .getBooleanValues())
                .containsExactlyElementsIn(List.of(true, false))
                .inOrder();

        List<byte[]> mergedBytes =
                entityInternal
                        .getFeature(FeatureId.FEATURE_CONTACT_PINNED_POSITION)
                        .getBytesValues();
        assertThat(mergedBytes).hasSize(2);
        assertThat(mergedBytes.get(0)).isEqualTo(new byte[] {1});
        assertThat(mergedBytes.get(1)).isEqualTo(new byte[] {2});
    }

    @Test
    public void testAddOrMergeFeature_typeMismatch() {
        EntityId id = EntityId.name("test");
        Feature feature1 = Feature.stringFeature(List.of("val1"));
        Feature feature2 = Feature.longFeature(List.of(100L));

        EntityInternal entityInternal =
                new EntityInternal.Builder(id)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME, feature1)
                        .addOrMergeFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME, feature2)
                        .build();

        // The second feature is a different kind, so it should be ignored.
        assertThat(entityInternal.getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME))
                .isEqualTo(feature1);
    }
}
