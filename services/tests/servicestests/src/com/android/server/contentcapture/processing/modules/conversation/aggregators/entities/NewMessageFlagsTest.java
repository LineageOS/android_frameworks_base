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

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class NewMessageFlagsTest {

    @Test
    public void testCreate() {
        NewMessageFlags flags = NewMessageFlags.create(true, false);

        assertThat(flags.hasNewMessage()).isTrue();
        assertThat(flags.isScroll()).isFalse();
    }

    @Test
    public void testEquals() {
        NewMessageFlags f1 = NewMessageFlags.create(true, false);
        NewMessageFlags f2 = NewMessageFlags.create(true, false);
        NewMessageFlags f3 = NewMessageFlags.create(false, false);
        NewMessageFlags f4 = NewMessageFlags.create(true, true);

        assertThat(f1).isEqualTo(f2);
        assertThat(f1).isNotEqualTo(f3);
        assertThat(f1).isNotEqualTo(f4);
        assertThat(f1).isNotEqualTo(null);
    }
}
