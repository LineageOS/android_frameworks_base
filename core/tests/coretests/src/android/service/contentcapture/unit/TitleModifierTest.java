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

import static org.junit.Assert.assertThrows;

import android.os.Parcel;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.TextRule;


import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class TitleModifierTest {

    @Test
    public void constructor_nullDeleteTextSuffixes_throwsNPE() {
        assertThrows(NullPointerException.class, () -> new TextRule.TitleModifier(null));
    }

    @Test
    public void constructor_withSuffixes() {
        List<String> suffixes = Arrays.asList(" - Online", " (Active)");
        TextRule.TitleModifier modifier = new TextRule.TitleModifier(suffixes);
        assertThat(modifier.getDeleteTextSuffixes()).containsExactlyElementsIn(suffixes);
    }

    @Test
    public void testEquals() {
        List<String> suffixes1 = Collections.singletonList("S1");
        List<String> suffixes2 = Collections.singletonList("S2");

        TextRule.TitleModifier base = new TextRule.TitleModifier(suffixes1);
        TextRule.TitleModifier same = new TextRule.TitleModifier(suffixes1);
        TextRule.TitleModifier diff = new TextRule.TitleModifier(suffixes2);
        TextRule.TitleModifier empty = new TextRule.TitleModifier(Collections.emptyList());

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
        assertThat(diff.equals(diff)).isTrue();
        assertThat(empty.equals(empty)).isTrue();
        assertThat(base.equals(diff)).isFalse();
        assertThat(diff.equals(base)).isFalse();
        assertThat(base.equals(empty)).isFalse();
        assertThat(empty.equals(base)).isFalse();
        assertThat(diff.equals(empty)).isFalse();
        assertThat(empty.equals(diff)).isFalse();
        assertThat(base.equals(null)).isFalse();
    }

    @Test
    public void testParceling() {
        List<String> suffixes1 = Collections.singletonList("S1");
        TextRule.TitleModifier original = new TextRule.TitleModifier(suffixes1);
        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        TextRule.TitleModifier cloned = TextRule.TitleModifier.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        List<String> suffixes1 = Collections.singletonList("S1");
        TextRule.TitleModifier original = new TextRule.TitleModifier(suffixes1);
        TextRule.TitleModifier same = new TextRule.TitleModifier(suffixes1);
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        List<String> suffixes1 = Collections.singletonList("S1");
        TextRule.TitleModifier original = new TextRule.TitleModifier(suffixes1);
        assertThat(original.toString()).contains("TitleModifier");
    }
}
