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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entities;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class ContactTitleTest {

    @Test
    public void testBuilder() {
        ContactTitle contactTitle = ContactTitle.builder()
                .setContactName("John Doe")
                .setTitle("Conversation")
                .build();

        assertThat(contactTitle.contactName()).isEqualTo("John Doe");
        assertThat(contactTitle.title()).isEqualTo("Conversation");
    }

    @Test
    public void testToBuilder() {
        ContactTitle original = ContactTitle.builder()
                .setContactName("John Doe")
                .setTitle("Conversation")
                .build();

        ContactTitle modified = original.toBuilder()
                .setContactName("Jane Doe")
                .build();

        assertThat(modified.contactName()).isEqualTo("Jane Doe");
        assertThat(modified.title()).isEqualTo("Conversation");
    }

    @Test
    public void testBuilder_missingFields() {
        assertThrows(NullPointerException.class, () -> ContactTitle.builder().build());
        assertThrows(
                NullPointerException.class,
                () -> ContactTitle.builder().setContactName("name").build());
        assertThrows(
                NullPointerException.class,
                () -> ContactTitle.builder().setTitle("title").build());
    }

    @Test
    public void testEquals() {
        ContactTitle ct1 = ContactTitle.builder().setContactName("n1").setTitle("t1").build();
        ContactTitle ct2 = ContactTitle.builder().setContactName("n1").setTitle("t1").build();
        ContactTitle ct3 = ContactTitle.builder().setContactName("n2").setTitle("t1").build();
        ContactTitle ct4 = ContactTitle.builder().setContactName("n1").setTitle("t2").build();

        assertThat(ct1).isEqualTo(ct2);
        assertThat(ct1).isNotEqualTo(ct3);
        assertThat(ct1).isNotEqualTo(ct4);
        assertThat(ct1).isNotEqualTo(null);
    }
}
