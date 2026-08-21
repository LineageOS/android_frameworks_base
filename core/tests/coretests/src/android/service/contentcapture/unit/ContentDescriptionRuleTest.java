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

import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.ViewRule;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class ContentDescriptionRuleTest {

    @Test
    public void build_defaultValues() {
        ViewRule.ContentDescriptionRule rule =
                new ViewRule.ContentDescriptionRule(java.util.List.of());
        assertThat(rule.getLanguage()).isNull();
        assertThat(rule.getExtractionDelimiter()).isNull();
    }

    @Test
    public void build_allFields_success() {
        String language = "en";
        String extractBefore = "Sent at";

        ViewRule.ContentDescriptionRule rule =
                new ViewRule.ContentDescriptionRule(
                        java.util.List.of("prefix"), language, extractBefore);

        assertThat(rule.getLanguage()).isEqualTo(language);
        assertThat(rule.getExtractionDelimiter()).isEqualTo(extractBefore);
    }

    @Test
    public void testEquals() {
        ViewRule.ContentDescriptionRule base =
                new ViewRule.ContentDescriptionRule(java.util.List.of("prefix"), "en", "Before");
        ViewRule.ContentDescriptionRule same =
                new ViewRule.ContentDescriptionRule(java.util.List.of("prefix"), "en", "Before");

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
    }

    @Test
    public void testParceling() {
        ViewRule.ContentDescriptionRule original =
                new ViewRule.ContentDescriptionRule(List.of("prefix"));
        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        ViewRule.ContentDescriptionRule cloned =
                ViewRule.ContentDescriptionRule.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        ViewRule.ContentDescriptionRule original =
                new ViewRule.ContentDescriptionRule(List.of("prefix"));
        ViewRule.ContentDescriptionRule same =
                new ViewRule.ContentDescriptionRule(List.of("prefix"));
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {

        ViewRule.ContentDescriptionRule original =
                new ViewRule.ContentDescriptionRule(java.util.List.of("prefix"), "en", "Before");
        assertThat(original.toString()).contains("ContentDescriptionRule");
    }
}
