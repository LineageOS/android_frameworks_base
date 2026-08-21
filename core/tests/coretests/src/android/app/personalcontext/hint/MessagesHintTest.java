/*
 * Copyright 2026 The Android Open Source Project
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

package android.app.personalcontext.hint;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class MessagesHintTest {
    private static final String PACKAGE_NAME = "test_package";
    private static final Instant REFERENCE_TIME = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    private static final ChatMessageData CHAT_MESSAGE_DATA =
            new ChatMessageData.Builder()
                    .setOutgoingMessage(true)
                    .setText("text")
                    .setAuthor("author")
                    .setReferenceTime(REFERENCE_TIME)
                    .build();
    private static final ChatMessageData CHAT_MESSAGE_DATA_2 =
            new ChatMessageData.Builder()
                    .setOutgoingMessage(false)
                    .setText("text2")
                    .setAuthor("author2")
                    .setReferenceTime(REFERENCE_TIME)
                    .build();

    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public MessagesHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testMessagesHint_parcelUnparcel() {
        final MessagesHint hint =
                new MessagesHint.Builder(PACKAGE_NAME)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA, CHAT_MESSAGE_DATA_2))
                        .build();

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint);

        assertThat(outputHint).isInstanceOf(MessagesHint.class);

        final MessagesHint outputMessagesHint = (MessagesHint) outputHint;
        assertThat(outputMessagesHint).isEqualTo(hint);
        assertThat(outputMessagesHint.hashCode()).isEqualTo(hint.hashCode());
        assertThat(outputMessagesHint.toString()).isEqualTo(hint.toString());

        assertThat(outputMessagesHint.getPackageName()).isEqualTo(PACKAGE_NAME);
        assertThat(outputMessagesHint.getChatMessages())
                .containsExactly(CHAT_MESSAGE_DATA, CHAT_MESSAGE_DATA_2);
    }

    @Test
    public void testMessagesHint_builder() {
        // Missing package name.
        assertThrows(
                NullPointerException.class,
                () -> new MessagesHint.Builder(null));

        // No chat messages provided.
        assertThrows(
                IllegalArgumentException.class,
                () -> new MessagesHint.Builder(PACKAGE_NAME).build());

        // Empty list provided.
        assertThrows(
                IllegalArgumentException.class,
                () -> new MessagesHint.Builder(PACKAGE_NAME).setChatMessages(List.of()).build());
    }
}
