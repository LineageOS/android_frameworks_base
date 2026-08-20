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

import android.app.assist.ActivityId;
import android.app.personalcontext.hint.ConversationEvent.ConversationEnterEvent;
import android.app.personalcontext.hint.ConversationEvent.ConversationExitEvent;
import android.app.personalcontext.hint.ConversationEvent.ConversationProcessingEvent;
import android.app.personalcontext.hint.ConversationEvent.ConversationUpdateEvent;
import android.content.ComponentName;
import android.os.Binder;
import android.os.Parcelable;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.view.autofill.AutofillId;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class ConversationHintTest {
    private static final String CONVERSATION_SESSION_ID = "session_id";
    private static final String RAW_TIME_STRING = "12:00 PM";
    private static final String RAW_DATE_STRING = "Today";
    private static final String TEXT_CONTENT = "text";
    private static final String AUTHOR_NAME = "author";
    private static final String PACKAGE_NAME = "pkg";
    private static final String CLASS_NAME = "cls";
    private static final String INPUT_BOX_TEXT = "inputBoxText";
    private static final String CONVERSATION_TITLE = "title";
    private static final String TEST_PACKAGE_NAME = "pkg.test";
    private static final String DIFFERENT_SESSION_ID = "different_session";
    private static final String CONVERSATION_HINT_CLASS_NAME = "ConversationHint";
    private static final String CONVERSATION_EVENT_FIELD_NAME = "mConversationEvent";
    private static final AutofillId AUTOFILL_ID = new AutofillId(1);
    private static final Instant REFERENCE_TIME = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    private static final Instant CLIENT_EVENT_TIMESTAMP = REFERENCE_TIME.minusSeconds(1);
    private static final ChatMessageContextData CHAT_MESSAGE_CONTEXT_DATA =
            new ChatMessageContextData.Builder()
                    .setAutofillId(AUTOFILL_ID)
                    .setRawTimeString(RAW_TIME_STRING)
                    .setRawDateString(RAW_DATE_STRING)
                    .build();
    private static final ChatMessageData CHAT_MESSAGE_DATA =
            new ChatMessageData.Builder()
                    .setOutgoingMessage(true)
                    .setText(TEXT_CONTENT)
                    .setAuthor(AUTHOR_NAME)
                    .setReferenceTime(REFERENCE_TIME)
                    .setContextData(CHAT_MESSAGE_CONTEXT_DATA)
                    .build();

    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public ConversationHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testConversationHint_enterEvent_parcelUnparcel() {
        final Instant enterTimestamp = REFERENCE_TIME;
        final Instant clientEventTimestamp = CLIENT_EVENT_TIMESTAMP;
        final ConversationEnterEvent enterEvent =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, clientEventTimestamp, enterTimestamp);
        final ConversationHint hint = new ConversationHint.Builder(enterEvent).build();

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(ConversationHint.class);
        final ConversationEvent outputEvent =
                ((ConversationHint) outputHint).getConversationEvent();
        assertThat(outputEvent).isInstanceOf(ConversationEnterEvent.class);

        final ConversationEnterEvent outputEnterEvent = (ConversationEnterEvent) outputEvent;
        assertThat(outputEnterEvent.getConversationSessionId()).isEqualTo(CONVERSATION_SESSION_ID);
        assertThat(outputEnterEvent.getTimestamp()).isEqualTo(enterTimestamp);
        assertThat(outputEnterEvent.getClientEventTimestamp()).isEqualTo(clientEventTimestamp);
    }

    @Test
    public void testConversationHint_exitEvent_parcelUnparcel() {
        final Instant exitTimestamp = REFERENCE_TIME;
        final Instant clientEventTimestamp = CLIENT_EVENT_TIMESTAMP;
        final ConversationExitEvent exitEvent =
                new ConversationExitEvent(
                        CONVERSATION_SESSION_ID, clientEventTimestamp, exitTimestamp);
        final ConversationHint hint = new ConversationHint.Builder(exitEvent).build();

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(ConversationHint.class);
        final ConversationEvent outputEvent =
                ((ConversationHint) outputHint).getConversationEvent();
        assertThat(outputEvent).isInstanceOf(ConversationExitEvent.class);

        final ConversationExitEvent outputExitEvent = (ConversationExitEvent) outputEvent;
        assertThat(outputExitEvent.getConversationSessionId()).isEqualTo(CONVERSATION_SESSION_ID);
        assertThat(outputExitEvent.getTimestamp()).isEqualTo(exitTimestamp);
        assertThat(outputExitEvent.getClientEventTimestamp()).isEqualTo(clientEventTimestamp);
    }

    @Test
    public void testConversationHint_processingEvent_parcelUnparcel() {
        final Instant processingTimestamp = REFERENCE_TIME;
        final Instant clientEventTimestamp = CLIENT_EVENT_TIMESTAMP;
        final AutofillId messageAutofillId = new AutofillId(2);
        final ConversationProcessingEvent processingEvent =
                new ConversationProcessingEvent(
                        CONVERSATION_SESSION_ID,
                        clientEventTimestamp,
                        processingTimestamp,
                        messageAutofillId);
        final ConversationHint hint = new ConversationHint.Builder(processingEvent).build();

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(ConversationHint.class);
        final ConversationEvent outputEvent =
                ((ConversationHint) outputHint).getConversationEvent();
        assertThat(outputEvent).isInstanceOf(ConversationProcessingEvent.class);

        final ConversationProcessingEvent outputProcessingEvent =
                (ConversationProcessingEvent) outputEvent;
        assertThat(outputProcessingEvent.getTimestamp()).isEqualTo(processingTimestamp);
        assertThat(outputProcessingEvent.getMessageAutofillId()).isEqualTo(messageAutofillId);
        assertThat(outputProcessingEvent.getConversationSessionId())
                .isEqualTo(CONVERSATION_SESSION_ID);
        assertThat(outputProcessingEvent.getClientEventTimestamp()).isEqualTo(clientEventTimestamp);
    }

    @Test
    public void testConversationHint_updateEvent_parcelUnparcel() {
        final ActivityId activityId = new ActivityId(1, null);
        final Instant processingStartTimestamp = CLIENT_EVENT_TIMESTAMP;
        final Instant processingEndTimestamp = REFERENCE_TIME;
        final Instant clientEventTimestamp = CLIENT_EVENT_TIMESTAMP;
        final Instant updateTimestamp = REFERENCE_TIME;
        final ComponentName componentName = new ComponentName(PACKAGE_NAME, CLASS_NAME);
        final AutofillId inputBoxAutofillId = new AutofillId(1);
        final ConversationData conversationData =
                new ConversationData.Builder()
                        .setKeyboardShown(true)
                        .setLastMessageFromTheUser(false)
                        .setProcessingStartTimestamp(processingStartTimestamp)
                        .setProcessingEndTimestamp(processingEndTimestamp)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(inputBoxAutofillId)
                        .setInputBoxText(INPUT_BOX_TEXT)
                        .setConversationTitle(CONVERSATION_TITLE)
                        .setHasNewMessage(true)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA))
                        .setActivityId(activityId)
                        .build();
        final ConversationUpdateEvent updateEvent =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        clientEventTimestamp,
                        updateTimestamp,
                        conversationData);
        final ConversationHint hint = new ConversationHint.Builder(updateEvent).build();

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(ConversationHint.class);
        final ConversationEvent outputEvent =
                ((ConversationHint) outputHint).getConversationEvent();
        assertThat(outputEvent).isInstanceOf(ConversationUpdateEvent.class);

        final ConversationUpdateEvent outputUpdateEvent = (ConversationUpdateEvent) outputEvent;
        assertThat(outputUpdateEvent.getConversationData()).isEqualTo(conversationData);
        assertThat(outputUpdateEvent.getTimestamp()).isEqualTo(REFERENCE_TIME);
        assertThat(outputUpdateEvent.getConversationSessionId()).isEqualTo(CONVERSATION_SESSION_ID);
        assertThat(outputUpdateEvent.getClientEventTimestamp()).isEqualTo(clientEventTimestamp);
    }

    @Test
    public void testHintSignature() throws GeneralSecurityException {
        final ActivityId activityId = new ActivityId(1, new Binder());
        final Instant processingStartTimestamp = CLIENT_EVENT_TIMESTAMP;
        final Instant processingEndTimestamp = REFERENCE_TIME;
        final Instant clientEventTimestamp = CLIENT_EVENT_TIMESTAMP;
        final Instant updateTimestamp = REFERENCE_TIME;
        final ComponentName componentName = new ComponentName(PACKAGE_NAME, CLASS_NAME);
        final AutofillId inputBoxAutofillId = new AutofillId(1);
        final ConversationData conversationData =
                new ConversationData.Builder()
                        .setKeyboardShown(true)
                        .setLastMessageFromTheUser(false)
                        .setProcessingStartTimestamp(processingStartTimestamp)
                        .setProcessingEndTimestamp(processingEndTimestamp)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(inputBoxAutofillId)
                        .setInputBoxText(INPUT_BOX_TEXT)
                        .setConversationTitle(CONVERSATION_TITLE)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA))
                        .setActivityId(activityId)
                        .setHasNewMessage(true)
                        .build();
        final ConversationUpdateEvent updateEvent =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        clientEventTimestamp,
                        updateTimestamp,
                        conversationData);
        final ConversationHint hint = new ConversationHint.Builder(updateEvent).build();

        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final PublishedContextHint hintWithSignature =
                new PublishedContextHint.Builder(hint, key).build();

        assertThat(hintWithSignature.getContextHint()).isEqualTo(hint);
    }

    private static <T extends Parcelable> T assertParcelUnparcel(
            T parcelable, Parcelable.Creator<T> creator) {
        android.os.Parcel parcel = android.os.Parcel.obtain();
        try {
            parcelable.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testChatMessageContextData_builderAndGetters() {
        ChatMessageContextData data = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        assertThat(data.getAutofillId()).isEqualTo(AUTOFILL_ID);
        assertThat(data.getRawTimeString()).isEqualTo(RAW_TIME_STRING);
        assertThat(data.getRawDateString()).isEqualTo(RAW_DATE_STRING);
    }

    @Test
    public void testChatMessageContextData_builder_throwsNpe() {
        assertThrows(NullPointerException.class, () -> new ChatMessageContextData.Builder()
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build());

        assertThrows(NullPointerException.class, () -> new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawDateString(RAW_DATE_STRING)
                .build());

        assertThrows(NullPointerException.class, () -> new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .build());
    }

    @Test
    public void testChatMessageContextData_equalsAndHashCode() {
        ChatMessageContextData data1 = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        ChatMessageContextData data2 = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        ChatMessageContextData data3 = new ChatMessageContextData.Builder()
                .setAutofillId(new AutofillId(2))
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        assertThat(data1).isEqualTo(data2);
        assertThat(data1.hashCode()).isEqualTo(data2.hashCode());
        assertThat(data1).isNotEqualTo(data3);
    }

    @Test
    public void testChatMessageContextData_toString() {
        ChatMessageContextData data = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        assertThat(data.toString()).contains(RAW_TIME_STRING);
        assertThat(data.toString()).contains(RAW_DATE_STRING);
        assertThat(data.toString()).contains(AUTOFILL_ID.toString());
    }

    @Test
    public void testChatMessageContextData_parcelUnparcel() {
        ChatMessageContextData data = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        ChatMessageContextData output = assertParcelUnparcel(data, ChatMessageContextData.CREATOR);
        assertThat(output).isEqualTo(data);
    }

    @Test
    public void testChatMessageContextData_contentCaptureConversion() {
        ChatMessageContextData data = new ChatMessageContextData.Builder()
                .setAutofillId(AUTOFILL_ID)
                .setRawTimeString(RAW_TIME_STRING)
                .setRawDateString(RAW_DATE_STRING)
                .build();

        ChatMessageContentCaptureData ccData = data.toChatMessageContentCaptureData();
        assertThat(ccData.getAutofillId()).isEqualTo(data.getAutofillId());
        assertThat(ccData.getRawTimeString()).isEqualTo(data.getRawTimeString());
        assertThat(ccData.getRawDateString()).isEqualTo(data.getRawDateString());

        ChatMessageContextData dataFromCc =
                ChatMessageContextData.fromChatMessageContentCaptureData(ccData);
        assertThat(dataFromCc).isEqualTo(data);

        assertThat(ChatMessageContextData.fromChatMessageContentCaptureData(null)).isNull();
    }

    @Test
    public void testConversationHint_builder_throwsNpe() {
        assertThrows(NullPointerException.class, () -> new ConversationHint.Builder(null));
    }

    @Test
    public void testConversationHint_equalsAndHashCode() {
        final ConversationEnterEvent enterEvent1 =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationHint hint1 = new ConversationHint.Builder(enterEvent1).build();
        final ConversationHint hint2 = new ConversationHint.Builder(enterEvent1).build();

        final ConversationExitEvent exitEvent =
                new ConversationExitEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationHint hint3 = new ConversationHint.Builder(exitEvent).build();

        assertThat(hint1).isEqualTo(hint1);
        assertThat(hint1).isNotEqualTo(hint2);
        assertThat(hint1).isNotEqualTo(hint3);

        final ContextHint outputHint = ContextHintTestUtils.assertParcelUnparcel(hint1);
        assertThat(outputHint).isInstanceOf(ConversationHint.class);
        final ConversationHint outputConversationHint = (ConversationHint) outputHint;
        assertThat(outputConversationHint).isEqualTo(hint1);
        assertThat(outputConversationHint.hashCode()).isEqualTo(hint1.hashCode());
    }

    @Test
    public void testConversationHint_toString() {
        final ConversationEnterEvent enterEvent =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationHint hint = new ConversationHint.Builder(enterEvent).build();

        assertThat(hint.toString()).contains(CONVERSATION_HINT_CLASS_NAME);
        assertThat(hint.toString()).contains(CONVERSATION_EVENT_FIELD_NAME);
    }

    @Test
    public void testConversationHint_getSourcePackageName() {
        final ConversationEnterEvent enterEvent =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationHint hintEnter = new ConversationHint.Builder(enterEvent).build();
        assertThat(hintEnter.getSourcePackageName()).isNull();

        final ActivityId activityId = new ActivityId(1, null);
        final ComponentName componentName = new ComponentName(TEST_PACKAGE_NAME, CLASS_NAME);
        final ConversationData conversationData =
                new ConversationData.Builder()
                        .setKeyboardShown(true)
                        .setLastMessageFromTheUser(false)
                        .setProcessingStartTimestamp(CLIENT_EVENT_TIMESTAMP)
                        .setProcessingEndTimestamp(REFERENCE_TIME)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(new AutofillId(1))
                        .setInputBoxText(INPUT_BOX_TEXT)
                        .setConversationTitle(CONVERSATION_TITLE)
                        .setHasNewMessage(true)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA))
                        .setActivityId(activityId)
                        .build();
        final ConversationUpdateEvent updateEvent =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        conversationData);
        final ConversationHint hintUpdate = new ConversationHint.Builder(updateEvent).build();
        assertThat(hintUpdate.getSourcePackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testConversationHint_contentCaptureConversion() {
        final ConversationEnterEvent enterEvent =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationHint hint = new ConversationHint.Builder(enterEvent).build();

        ContentCaptureConversationHint ccHint = hint.toContentCaptureConversationHint();
        ConversationHint hintFromCc = ConversationHint.fromContentCaptureConversationHint(ccHint);

        assertThat(hintFromCc).isEqualTo(hint);
    }

    @Test
    public void testConversationEnterEvent_equalsAndHashCode() {
        final ConversationEnterEvent event1 =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationEnterEvent event2 =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationEnterEvent event3 =
                new ConversationEnterEvent(
                        DIFFERENT_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);

        assertThat(event1).isEqualTo(event2);
        assertThat(event1.hashCode()).isEqualTo(event2.hashCode());
        assertThat(event1).isNotEqualTo(event3);
    }

    @Test
    public void testConversationExitEvent_equalsAndHashCode() {
        final ConversationExitEvent event1 =
                new ConversationExitEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationExitEvent event2 =
                new ConversationExitEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);
        final ConversationExitEvent event3 =
                new ConversationExitEvent(
                        DIFFERENT_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);

        assertThat(event1).isEqualTo(event2);
        assertThat(event1.hashCode()).isEqualTo(event2.hashCode());
        assertThat(event1).isNotEqualTo(event3);
    }

    @Test
    public void testConversationProcessingEvent_equalsAndHashCode() {
        final ConversationProcessingEvent event1 =
                new ConversationProcessingEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        AUTOFILL_ID);
        final ConversationProcessingEvent event2 =
                new ConversationProcessingEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        AUTOFILL_ID);
        final ConversationProcessingEvent event3 =
                new ConversationProcessingEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        new AutofillId(2));

        assertThat(event1).isEqualTo(event2);
        assertThat(event1.hashCode()).isEqualTo(event2.hashCode());
        assertThat(event1).isNotEqualTo(event3);
    }

    @Test
    public void testConversationUpdateEvent_equalsAndHashCode() {
        final ActivityId activityId = new ActivityId(1, null);
        final ComponentName componentName = new ComponentName(TEST_PACKAGE_NAME, CLASS_NAME);
        final ConversationData conversationData1 =
                new ConversationData.Builder()
                        .setKeyboardShown(true)
                        .setLastMessageFromTheUser(false)
                        .setProcessingStartTimestamp(CLIENT_EVENT_TIMESTAMP)
                        .setProcessingEndTimestamp(REFERENCE_TIME)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(new AutofillId(1))
                        .setInputBoxText(INPUT_BOX_TEXT)
                        .setConversationTitle(CONVERSATION_TITLE)
                        .setHasNewMessage(true)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA))
                        .setActivityId(activityId)
                        .build();
        final ConversationData conversationData2 =
                new ConversationData.Builder()
                        .setKeyboardShown(false)
                        .setLastMessageFromTheUser(false)
                        .setProcessingStartTimestamp(CLIENT_EVENT_TIMESTAMP)
                        .setProcessingEndTimestamp(REFERENCE_TIME)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(new AutofillId(1))
                        .setInputBoxText(INPUT_BOX_TEXT)
                        .setConversationTitle(CONVERSATION_TITLE)
                        .setHasNewMessage(true)
                        .setChatMessages(List.of(CHAT_MESSAGE_DATA))
                        .setActivityId(activityId)
                        .build();

        final ConversationUpdateEvent event1 =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        conversationData1);
        final ConversationUpdateEvent event2 =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        conversationData1);
        final ConversationUpdateEvent event3 =
                new ConversationUpdateEvent(
                        CONVERSATION_SESSION_ID,
                        CLIENT_EVENT_TIMESTAMP,
                        REFERENCE_TIME,
                        conversationData2);

        assertThat(event1).isEqualTo(event2);
        assertThat(event1.hashCode()).isEqualTo(event2.hashCode());
        assertThat(event1).isNotEqualTo(event3);
    }

    @Test
    public void testConversationEvent_getters() {
        final ConversationEnterEvent event =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);

        assertThat(event.getConversationSessionId()).isEqualTo(CONVERSATION_SESSION_ID);
        assertThat(event.getClientEventTimestampMillis())
                .isEqualTo(CLIENT_EVENT_TIMESTAMP.toEpochMilli());
        assertThat(event.getTimestampMillis()).isEqualTo(REFERENCE_TIME.toEpochMilli());

        // Deprecated getters
        assertThat(event.getClientEventTimestamp()).isEqualTo(CLIENT_EVENT_TIMESTAMP);
        assertThat(event.getTimestamp()).isEqualTo(REFERENCE_TIME);
    }

    @Test
    public void testConversationEvent_contentCaptureConversion() {
        final ConversationEnterEvent event =
                new ConversationEnterEvent(
                        CONVERSATION_SESSION_ID, CLIENT_EVENT_TIMESTAMP, REFERENCE_TIME);

        ContentCaptureConversationEvent ccEvent = event.toContentCaptureConversationEvent();
        assertThat(ccEvent.getConversationSessionId()).isEqualTo(event.getConversationSessionId());
        assertThat(ccEvent.getClientEventTimestampMillis())
                .isEqualTo(event.getClientEventTimestampMillis());
        assertThat(ccEvent.getTimestampMillis()).isEqualTo(event.getTimestampMillis());

        ConversationEvent eventFromCc =
                ConversationEvent.fromContentCaptureConversationEvent(ccEvent);
        assertThat(eventFromCc).isEqualTo(event);

        assertThat(ConversationEvent.fromContentCaptureConversationEvent(null)).isNull();
    }
}
