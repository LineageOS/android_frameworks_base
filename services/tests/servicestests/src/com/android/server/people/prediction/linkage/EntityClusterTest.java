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

package com.android.server.people.prediction.linkage;

import static com.google.common.truth.Truth.assertThat;

import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.linkage.AnnotatedEntityId.Provenance;

import java.util.Collections;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public final class EntityClusterTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testConstructorAndGrouping() {
        EntityId source = EntityId.contactId(123L);
        EntityId nameId1 = EntityId.name("name1");
        EntityId nameId2 = EntityId.name("name2");
        EntityId emailId = EntityId.emailAddress("test@example.com");
        EntityId phoneId = EntityId.phoneNumber("123456789");
        AnnotatedEntityId member1 = new AnnotatedEntityId(nameId1, Provenance.NATIVE);
        AnnotatedEntityId member2 = new AnnotatedEntityId(nameId2, Provenance.INFERRED);
        AnnotatedEntityId member3 = new AnnotatedEntityId(emailId, Provenance.NATIVE);
        AnnotatedEntityId member4 = new AnnotatedEntityId(phoneId, Provenance.INFERRED);

        EntityCluster cluster =
                new EntityCluster(
                        source, new ArraySet<>(Set.of(member1, member2, member3, member4)));

        assertThat(cluster.source).isEqualTo(source);
        assertThat(cluster.membersByType.size()).isEqualTo(3);
        assertThat(cluster.membersByType.get(EntityId.TYPE_NAME)).containsExactly(member1, member2);
        assertThat(cluster.membersByType.get(EntityId.TYPE_EMAIL_ADDRESS)).containsExactly(member3);
        assertThat(cluster.membersByType.get(EntityId.TYPE_PHONE_NUMBER)).containsExactly(member4);
    }

    @Test
    public void testEqualsAndHashCode() {
        EntityId source1 = EntityId.contactId(1L);
        EntityId source2 = EntityId.contactId(1L);
        EntityId source3 = EntityId.contactId(3L);
        AnnotatedEntityId member1 = new AnnotatedEntityId(EntityId.name("name"), Provenance.NATIVE);

        EntityCluster cluster1 = new EntityCluster(source1, new ArraySet<>());
        EntityCluster cluster2 = new EntityCluster(source2, new ArraySet<>(Set.of(member1)));
        EntityCluster cluster3 = new EntityCluster(source3, new ArraySet<>());

        assertThat(cluster1).isEqualTo(cluster2);
        assertThat(cluster1).isNotEqualTo(cluster3);
        assertThat(cluster1.hashCode()).isEqualTo(cluster2.hashCode());
        assertThat(cluster1.hashCode()).isNotEqualTo(cluster3.hashCode());
    }
}
