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

package com.android.server.contentcapture.processing.modules.conversation.data;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;

/**
 * Unit tests for {@link CaptureState}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class CaptureStateTest {

    @Test
    public void testBuilder_defaultValues() {
        ComponentName componentName = new ComponentName("com.example.chat", ".MainActivity");
        Instant timestamp = Instant.ofEpochMilli(99999L);
        CaptureState state =
                new CaptureState.Builder()
                        .setComponentName(componentName)
                        .setVcSessionId("100")
                        .setTimestamp(timestamp)
                        .build();

        assertThat(state.componentName()).isEqualTo(componentName);
        assertThat(state.vcSessionId()).isEqualTo("100");
        assertThat(state.timestamp()).isEqualTo(timestamp);
        assertThat(state.locusId()).isNull();
        assertThat(state.shortcutId()).isNull();
        assertThat(state.activityId()).isNull();
        assertThat(state.isGroupChat()).isFalse();
        assertThat(state.needsRevision()).isFalse();
        assertThat(state.exitLocusId()).isNull();
        assertThat(state.windowToken()).isNull();
        assertThat(state.autofillId()).isNull();
        assertThat(state.keyboardShown()).isFalse();
        assertThat(state.inputBoxText()).isNull();
    }

    @Test
    public void testBuilder_customValues() {
        ComponentName componentName = new ComponentName("com.example.chat", ".MainActivity");
        Instant timestamp = Instant.ofEpochMilli(99999L);
        CaptureState state =
                new CaptureState.Builder()
                        .setComponentName(componentName)
                        .setLocusId("locus123")
                        .setShortcutId("shortcut123")
                        .setVcSessionId("101")
                        .setTimestamp(timestamp)
                        .setIsGroupChat(true)
                        .setNeedsRevision(true)
                        .setExitLocusId("ExitLocus")
                        .setKeyboardShown(true)
                        .setInputBoxText("Hello world")
                        .build();

        assertThat(state.componentName()).isEqualTo(componentName);
        assertThat(state.locusId()).isEqualTo("locus123");
        assertThat(state.shortcutId()).isEqualTo("shortcut123");
        assertThat(state.vcSessionId()).isEqualTo("101");
        assertThat(state.timestamp()).isEqualTo(timestamp);
        assertThat(state.isGroupChat()).isTrue();
        assertThat(state.needsRevision()).isTrue();
        assertThat(state.exitLocusId()).isEqualTo("ExitLocus");
        assertThat(state.keyboardShown()).isTrue();
        assertThat(state.inputBoxText()).isEqualTo("Hello world");
    }

    @Test
    public void testToBuilder_equalsAndHashCodeAndToString() {
        ComponentName componentName = new ComponentName("com.example.chat", ".MainActivity");
        Instant timestamp = Instant.ofEpochMilli(99999L);
        CaptureState state1 = new CaptureState.Builder()
                .setComponentName(componentName)
                .setVcSessionId("100")
                .setTimestamp(timestamp)
                .build();

        CaptureState state2 = state1.toBuilder().build();
        assertThat(state1).isEqualTo(state2);
        assertThat(state1.hashCode()).isEqualTo(state2.hashCode());
        assertThat(state1.toString()).contains("CaptureState");
        assertThat(state1).isNotEqualTo(null);
    }
}
