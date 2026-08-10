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
public final class IndividualChatPairTest {

    @Test
    public void testCreate() {
        IndividualChatPair pair = IndividualChatPair.create(true, false);

        assertThat(pair.isIndividualChat()).isTrue();
        assertThat(pair.isReceivedOnly()).isFalse();
    }

    @Test
    public void testEquals() {
        IndividualChatPair p1 = IndividualChatPair.create(true, false);
        IndividualChatPair p2 = IndividualChatPair.create(true, false);
        IndividualChatPair p3 = IndividualChatPair.create(false, false);
        IndividualChatPair p4 = IndividualChatPair.create(true, true);

        assertThat(p1).isEqualTo(p2);
        assertThat(p1).isNotEqualTo(p3);
        assertThat(p1).isNotEqualTo(p4);
        assertThat(p1).isNotEqualTo(null);
    }
}
