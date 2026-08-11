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

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.graphics.RectF;
import android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualNode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class MessageTurnTest {

    private MessageElement mTitle;
    private MessageElement mSubTitle;
    private MessageElement mText;
    private MessageElement mContactName;
    private MessageElement mTimestamp;
    private MessageElement mDate;

    @Before
    public void setUp() {
        mTitle = MessageElement.create("Title");
        mSubTitle = MessageElement.create("SubTitle");
        mText = MessageElement.create("Hello");
        mContactName = MessageElement.create("John");
        mTimestamp = MessageElement.create("10:00 AM");
        mDate = MessageElement.create("Today");
    }

    @Test
    public void testBuilder_andGetters() {
        MessageTurn turn =
                new MessageTurn.Builder()
                        .setConversationTitle(mTitle)
                        .setSubTitle(mSubTitle)
                        .setText(mText)
                        .setContactName(mContactName)
                        .setTimestamp(mTimestamp)
                        .setIsSent(true)
                        .setStrategyType(StrategyType.DEFAULT)
                        .setMessageDeletionRequested(false)
                        .setLeftAlignment(10)
                        .setRightAlignment(100)
                        .setIndex(1)
                        .setDate(mDate)
                        .build();

        assertThat(turn.conversationTitle()).isEqualTo(mTitle);
        assertThat(turn.subTitle()).isEqualTo(mSubTitle);
        assertThat(turn.text()).isEqualTo(mText);
        assertThat(turn.contactName()).isEqualTo(mContactName);
        assertThat(turn.timestamp()).isEqualTo(mTimestamp);
        assertThat(turn.isSent()).isTrue();
        assertThat(turn.strategyType()).isEqualTo(StrategyType.DEFAULT);
        assertThat(turn.messageDeletionRequested()).isFalse();
        assertThat(turn.leftAlignment()).isEqualTo(10);
        assertThat(turn.rightAlignment()).isEqualTo(100);
        assertThat(turn.index()).isEqualTo(1);
        assertThat(turn.date()).isEqualTo(mDate);
    }

    @Test
    public void testCreate_factoryMethod() {
        MessageTurn turn =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100,
                        1,
                        mDate);

        assertThat(turn.conversationTitle()).isEqualTo(mTitle);
        assertThat(turn.subTitle()).isEqualTo(mSubTitle);
        assertThat(turn.text()).isEqualTo(mText);
        assertThat(turn.index()).isEqualTo(1);
        assertThat(turn.date()).isEqualTo(mDate);
    }

    @Test
    public void testCreate_withoutIndex() {
        MessageTurn turn =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        assertThat(turn.index()).isEqualTo(-1);
        assertThat(turn.date()).isEqualTo(MessageElement.UNKNOWN);
    }

    @Test
    public void testUpdateIsSent() {
        MessageTurn turn =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        false,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        MessageTurn updated = turn.updateIsSent(true);
        assertThat(updated.isSent()).isTrue();
        assertThat(updated.contactName().value()).isEqualTo("User");
    }

    @Test
    public void testUpdateTitle() {
        MessageTurn turn =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        false,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        MessageElement newTitle = MessageElement.create("New Title");
        MessageTurn updated = turn.updateTitle(newTitle);
        assertThat(updated.conversationTitle()).isEqualTo(newTitle);
    }

    @Test
    public void testPartiallyEquals() {
        MessageTurn t1 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        MessageTurn t2 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        20,
                        200);

        assertThat(t1.partiallyEquals(t2)).isTrue();
    }

    @Test
    public void testEqualsByContents_deprecated() {
        MessageTurn t1 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        MessageTurn t2 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        20,
                        200);

        assertThat(t1.equalsByContents(t2, false)).isTrue();
        assertThat(t1.equalsByContents(t2, true)).isTrue();
    }

    @Test
    public void testEqualsByContents_strategies() {
        MessageTurn t1 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        MessageTurn t2 =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        20,
                        200);

        assertThat(
                        t1.equalsByContents(
                                t2, ContentCheckStrategy.MATCH_EXACT))
                .isTrue();
        assertThat(
                        t1.equalsByContents(
                                t2,
                                ContentCheckStrategy.MATCH_TEXT_AND_DIRECTION))
                .isTrue();
        assertThat(t1.equalsByContents(t2, ContentCheckStrategy.MATCH_TEXT_ONLY))
                .isTrue();
    }

    @Test
    public void testNormalizedCoordinates() {
        RectF box = new RectF(0.1f, 0.2f, 0.3f, 0.4f);
        VisualNode mockNode = mock(VisualNode.class);
        MessageElement textElement = MessageElement.create(mockNode, "Hello", box);

        MessageTurn turn =
                new MessageTurn.Builder()
                        .setText(textElement)
                        .setStrategyType(StrategyType.DEFAULT)
                        .build();

        assertThat(turn.normalizedBottomCoordinate().isPresent()).isTrue();
        assertThat(turn.normalizedBottomCoordinate().get()).isEqualTo(0.4f);

        assertThat(turn.normalizedTopCoordinate().isPresent()).isTrue();
        assertThat(turn.normalizedTopCoordinate().get()).isEqualTo(0.2f);
    }

    @Test
    public void testEqualsByAutofillId() {
        VisualNode mockNode1 = mock(VisualNode.class);
        VisualNode mockNode2 = mock(VisualNode.class);
        AutofillId id1 = new AutofillId(1);

        when(mockNode1.getAutofillId()).thenReturn(id1);
        when(mockNode2.getAutofillId()).thenReturn(id1);

        MessageElement el1 = MessageElement.create(mockNode1, "Hello", new RectF());
        MessageElement el2 = MessageElement.create(mockNode2, "Hello", new RectF());

        MessageTurn t1 =
                new MessageTurn.Builder()
                        .setText(el1)
                        .setStrategyType(StrategyType.DEFAULT)
                        .build();
        MessageTurn t2 =
                new MessageTurn.Builder()
                        .setText(el2)
                        .setStrategyType(StrategyType.DEFAULT)
                        .build();

        assertThat(t1.equalsByAutofillId(t2)).isTrue();
    }

    @Test
    public void testToString() {
        MessageTurn turn =
                MessageTurn.create(
                        mTitle,
                        mSubTitle,
                        mText,
                        mContactName,
                        mTimestamp,
                        true,
                        StrategyType.DEFAULT,
                        false,
                        10,
                        100);

        assertThat(turn.toString()).contains("MessageTurn");
    }

    @Test
    public void testCreateFactoryMethods() {
        MessageTurn t12 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100, 5, MessageElement.create("2026-08-03"));

        assertThat(t12.index()).isEqualTo(5);
        assertThat(t12.date().value()).isEqualTo("2026-08-03");

        MessageTurn t10 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100);

        assertThat(t10.index()).isEqualTo(-1);
    }

    @Test
    public void testEqualsByContentsWithStrategies() {
        MessageTurn t1 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100);
        MessageTurn t2 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100);

        assertThat(t1.equalsByContents(t2, true)).isTrue();
        assertThat(t1.equalsByContents(t2, false)).isTrue();

        int stratExact = android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT;
        int stratDir = android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_AND_DIRECTION;
        int stratText = android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_ONLY;
        int stratIgnore = android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_IGNORE_CONTAINER;

        assertThat(t1.equalsByContents(t2, stratExact)).isTrue();
        assertThat(t1.equalsByContents(t2, stratDir)).isTrue();
        assertThat(t1.equalsByContents(t2, stratText)).isTrue();
        assertThat(t1.equalsByContents(t2, stratIgnore)).isTrue();
        assertThat(t1.equalsByContents(t2, 9999)).isFalse();
    }

    @Test
    public void testHashCodeAndEquals() {
        MessageTurn t1 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100);
        MessageTurn t2 = MessageTurn.create(
                mTitle, mSubTitle, mText, mContactName, mTimestamp, true,
                StrategyType.DEFAULT, false, 10, 100);

        assertThat(t1.hashCode()).isEqualTo(t2.hashCode());
    }
}
