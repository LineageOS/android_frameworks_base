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
import android.service.contentcapture.conversation.TextRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Unit tests for {@link TextRule}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TextRuleTest {

    @Test
    public void testBuilder_defaultValues() {
        TextRule rule = new TextRule.Builder().build();

        assertThat(rule.getTitleModifier()).isNull();
        assertThat(rule.getQuotedSelfContactName()).isNull();
        assertThat(rule.getSelfRepresentation()).isNull();
        assertThat(rule.getDeletionPrefixes()).isEmpty();
        assertThat(rule.getContactNameDelimiter()).isNull();
        assertThat(rule.isDeletionDetectionEnabled()).isFalse();
        assertThat(rule.isContactNameSplittingEnabled()).isFalse();
    }

    @Test
    public void testBuilder_customValues() {
        List<String> deletionPrefixes = List.of("deleted:", "removed:");
        TextRule rule =
                new TextRule.Builder()
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(deletionPrefixes)
                        .setContactNameDelimiter(":")
                        .build();

        assertThat(rule.getQuotedSelfContactName()).isEqualTo("You");
        assertThat(rule.getSelfRepresentation()).isEqualTo("Me");
        assertThat(rule.getDeletionPrefixes()).containsExactly("deleted:", "removed:").inOrder();
        assertThat(rule.getContactNameDelimiter()).isEqualTo(":");
        assertThat(rule.isDeletionDetectionEnabled()).isTrue();
        assertThat(rule.isContactNameSplittingEnabled()).isTrue();
    }

    @Test
    public void testCopyBuilder() {
        TextRule original =
                new TextRule.Builder()
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(List.of("deleted:"))
                        .setContactNameDelimiter(":")
                        .build();

        TextRule copy = new TextRule.Builder(original).build();

        assertThat(copy).isEqualTo(original);
        assertThat(copy.getQuotedSelfContactName()).isEqualTo("You");
        assertThat(copy.getSelfRepresentation()).isEqualTo("Me");
        assertThat(copy.getDeletionPrefixes()).containsExactly("deleted:");
        assertThat(copy.getContactNameDelimiter()).isEqualTo(":");
    }

    @Test
    public void testEqualsAndHashCode() {
        TextRule rule1 =
                new TextRule.Builder()
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(List.of("del:"))
                        .build();
        TextRule rule2 =
                new TextRule.Builder()
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(List.of("del:"))
                        .build();
        TextRule ruleDifferent =
                new TextRule.Builder()
                        .setQuotedSelfContactName("Them")
                        .setSelfRepresentation("Me")
                        .build();

        assertThat(rule1).isEqualTo(rule2);
        assertThat(rule1.hashCode()).isEqualTo(rule2.hashCode());
        assertThat(rule1).isNotEqualTo(ruleDifferent);
    }

    @Test
    public void testParcelUnparcel() {
        TextRule original =
                new TextRule.Builder()
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(List.of("deleted:"))
                        .setContactNameDelimiter(":")
                        .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TextRule unparceled = TextRule.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getQuotedSelfContactName()).isEqualTo("You");
        assertThat(unparceled.getSelfRepresentation()).isEqualTo("Me");
        assertThat(unparceled.getDeletionPrefixes()).containsExactly("deleted:");
        assertThat(unparceled.getContactNameDelimiter()).isEqualTo(":");
        assertThat(unparceled.isDeletionDetectionEnabled()).isTrue();
        assertThat(unparceled.isContactNameSplittingEnabled()).isTrue();
    }
}
