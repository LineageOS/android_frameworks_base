/**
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
import static org.junit.Assert.assertThrows;

import android.app.people.Constants;
import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import android.app.people.Feature;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@SmallTest
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public class EntityStoreTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Test
    public void testBuilder_empty() {
        EntityStore store = new EntityStore.Builder().build();
        assertThat(store.getEntitiesStream().collect(Collectors.toList()))
                .isEmpty();
    }

    @Test
    public void testBuilder_withEntities() {
        EntityId id1 = EntityId.name("test1");
        EntityId id2 = EntityId.name("test2");
        EntityInternal entity1 = new EntityInternal.Builder(id1).build();
        EntityInternal entity2 = new EntityInternal.Builder(id2).build();

        EntityStore store =
                new EntityStore.Builder()
                        .addOrMergeEntity(entity1)
                        .addOrMergeEntity(entity2)
                        .build();

        List<EntityInternal> entities =
                store.getEntitiesStream().collect(Collectors.toList());
        assertThat(entities).hasSize(2);
        assertThat(entities).containsExactly(entity1, entity2);
    }

    @Test
    public void testGetEntity() {
        EntityId id = EntityId.name("test");
        EntityInternal entity = new EntityInternal.Builder(id).build();

        EntityStore.Builder builder = new EntityStore.Builder().addOrMergeEntity(entity);

        assertThat(builder.getEntity(id)).isNotNull();
        assertThat(builder.getEntity(id).build().getCore().getId()).isEqualTo(id);
        assertThat(builder.getEntity(EntityId.name("not_exist"))).isNull();
    }

    @Test
    public void testAddOrMergeEntity_mergesExistingFeatures() {
        EntityId id = EntityId.name("test");
        EntityInternal entity1 =
                new EntityInternal.Builder(id)
                        .addOrMergeFeature(
                                Constants.CONTACT_DISPLAY_NAME,
                                Feature.stringFeature(List.of("v1")))
                        .build();
        EntityInternal entity2 =
                new EntityInternal.Builder(id)
                        .addOrMergeFeature(
                                Constants.CONTACT_DISPLAY_NAME,
                                Feature.stringFeature(List.of("v2")))
                        .addOrMergeFeature(
                                Constants.CALL_DIALED_TIME_MILLIS,
                                Feature.longFeature(List.of(100L)))
                        .build();

        EntityStore store =
                new EntityStore.Builder()
                        .addOrMergeEntity(entity1)
                        .addOrMergeEntity(entity2)
                        .build();

        EntityInternal merged = store.getEntitiesStream().findFirst().get();
        assertThat(merged.getFeature(Constants.CONTACT_DISPLAY_NAME).getStringValues())
                .containsExactlyElementsIn(List.of("v1", "v2"))
                .inOrder();
        assertThat(merged.getFeature(Constants.CALL_DIALED_TIME_MILLIS).getLongValues())
                .containsExactlyElementsIn(List.of(100L));
    }
}
