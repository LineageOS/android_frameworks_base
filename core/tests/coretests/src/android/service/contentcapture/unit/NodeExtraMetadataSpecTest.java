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

package android.service.contentcapture.unit;

import static com.google.common.truth.Truth.assertThat;

import android.os.Parcel;
import android.service.contentcapture.conversation.NodeExtraMetadataSpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link NodeExtraMetadataSpec}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class NodeExtraMetadataSpecTest {

    @Test
    public void testBuilder_defaultValues() {
        NodeExtraMetadataSpec spec = new NodeExtraMetadataSpec.Builder().build();

        assertThat(spec.getExitLocusId()).isNull();
        assertThat(spec.getResourceIdExtrasKey()).isNull();
    }

    @Test
    public void testBuilder_customValues() {
        NodeExtraMetadataSpec spec =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("NonConversationPage")
                        .setResourceIdExtrasKey("com.example.extras.KEY")
                        .build();

        assertThat(spec.getExitLocusId()).isEqualTo("NonConversationPage");
        assertThat(spec.getResourceIdExtrasKey()).isEqualTo("com.example.extras.KEY");
    }

    @Test
    public void testCopyBuilder() {
        NodeExtraMetadataSpec original =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("NonConversationPage")
                        .setResourceIdExtrasKey("com.example.extras.KEY")
                        .build();

        NodeExtraMetadataSpec copy = new NodeExtraMetadataSpec.Builder(original).build();

        assertThat(copy).isEqualTo(original);
        assertThat(copy.getExitLocusId()).isEqualTo("NonConversationPage");
        assertThat(copy.getResourceIdExtrasKey()).isEqualTo("com.example.extras.KEY");
    }

    @Test
    public void testEqualsAndHashCode() {
        NodeExtraMetadataSpec spec1 =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("locus1")
                        .setResourceIdExtrasKey("key1")
                        .build();
        NodeExtraMetadataSpec spec2 =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("locus1")
                        .setResourceIdExtrasKey("key1")
                        .build();
        NodeExtraMetadataSpec specDifferent =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("locus2")
                        .setResourceIdExtrasKey("key1")
                        .build();

        assertThat(spec1).isEqualTo(spec2);
        assertThat(spec1.hashCode()).isEqualTo(spec2.hashCode());
        assertThat(spec1).isNotEqualTo(specDifferent);
    }

    @Test
    public void testParcelUnparcel() {
        NodeExtraMetadataSpec original =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("NonConversationPage")
                        .setResourceIdExtrasKey("com.example.extras.KEY")
                        .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NodeExtraMetadataSpec unparceled = NodeExtraMetadataSpec.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getExitLocusId()).isEqualTo("NonConversationPage");
        assertThat(unparceled.getResourceIdExtrasKey()).isEqualTo("com.example.extras.KEY");
    }
}
