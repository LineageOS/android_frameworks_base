/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.server.accessibility;

import static junit.framework.Assert.assertTrue;

import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.hamcrest.MockitoHamcrest.argThat;

import android.view.KeyEvent;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.accessibility.test.MessageCapturingHandler;
import com.android.server.input.InputManagerInternal;

import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

/**
 * Tests for KeyboardInterceptor
 */
@RunWith(AndroidJUnit4.class)
public class KeyboardInterceptorTest {
    private KeyboardInterceptor mInterceptor;
    private MessageCapturingHandler mHandler = new MessageCapturingHandler(
            msg -> mInterceptor.handleMessage(msg));
    @Mock AccessibilitySystemSupport mMockSystemSupport;
    @Mock AccessibilityTraceManager mMockTraceManager;
    @Mock InputManagerInternal mMockInputManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockSystemSupport.getTraceManager()).thenReturn(mMockTraceManager);
        mInterceptor = new KeyboardInterceptor(mMockSystemSupport, mMockInputManager, mHandler);
    }

    @After
    public void tearDown() {
        mHandler.removeAllMessages();
    }


    @Test
    public void whenNonspecialKeyArrives_withNothingInQueue_eventGoesToAms() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0);
        mInterceptor.onKeyEvent(event, 0);
        verify(mMockSystemSupport).notifyKeyEvent(argThat(matchesKeyEvent(event)), eq(0));
    }

    @Test
    public void whenVolumeKeyArrives_andPolicySaysUseIt_eventGoesToAms() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(0L);
        mInterceptor.onKeyEvent(event, 0);
        verify(mMockSystemSupport).notifyKeyEvent(argThat(matchesKeyEvent(event)), eq(0));
    }

    @Test
    public void whenVolumeKeyArrives_andPolicySaysDropIt_eventDropped() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(-1L);
        mInterceptor.onKeyEvent(event, 0);
        verify(mMockSystemSupport, times(0)).notifyKeyEvent(any(), anyInt());
        assertFalse(mHandler.hasMessages());
    }

    @Test
    public void whenVolumeKeyArrives_andPolicySaysDelayThenUse_eventQueuedThenSentToAms() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(150L);
        mInterceptor.onKeyEvent(event, 0);

        assertTrue(mHandler.hasMessages());
        verify(mMockSystemSupport, times(0)).notifyKeyEvent(any(), anyInt());

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(0L);
        mHandler.sendAllMessages();

        verify(mMockSystemSupport).notifyKeyEvent(argThat(matchesKeyEvent(event)), eq(0));
    }

    @Test
    public void whenVolumeKeyArrives_andPolicySaysDelayThenDrop_eventQueuedThenDropped() {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(150L);
        mInterceptor.onKeyEvent(event, 0);

        assertTrue(mHandler.hasMessages());
        verify(mMockSystemSupport, times(0)).notifyKeyEvent(any(), anyInt());

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(event)))).thenReturn(-1L);
        mHandler.sendAllMessages();

        verify(mMockSystemSupport, times(0)).notifyKeyEvent(any(), anyInt());
    }

    @Test
    public void whenSomeEventsGetDelayed_allEventsStillInOrder() {
        KeyEvent[] events = {new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0),
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP),
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A),
                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP),
                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)};

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[1])))).thenReturn(150L);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[3])))).thenReturn(75L);

        for (KeyEvent event : events) {
            mInterceptor.onKeyEvent(event, 0);
        }

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[1])))).thenReturn(0L);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[3])))).thenReturn(0L);

        mHandler.sendAllMessages();

        InOrder inOrder = Mockito.inOrder(mMockSystemSupport);
        for (KeyEvent event : events) {
            inOrder.verify(mMockSystemSupport)
                    .notifyKeyEvent(argThat(matchesKeyEvent(event)), eq(0));
        }
    }

    @Test
    public void whenSomeEventsGetDropped_otherEventsStillInOrder() {
        KeyEvent[] events = {new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0),
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP),
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A),
                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP),
                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)};

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[1])))).thenReturn(150L);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[3])))).thenReturn(75L);

        for (KeyEvent event : events) {
            mInterceptor.onKeyEvent(event, 0);
        }

        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[1])))).thenReturn(-1L);
        when(mMockInputManager.interceptKeyCombinationBeforeAccessibility(
                argThat(matchesKeyEvent(events[3])))).thenReturn(-1L);

        mHandler.sendAllMessages();

        InOrder inOrder = Mockito.inOrder(mMockSystemSupport);
        for (KeyEvent event : events) {
            if ((event == events[1]) || (event == events[3])) continue;
            inOrder.verify(mMockSystemSupport)
                    .notifyKeyEvent(argThat(matchesKeyEvent(event)), eq(0));
        }
    }

    private static KeyEventMatcher matchesKeyEvent(KeyEvent event) {
        return new KeyEventMatcher(event);
    }

    private static class KeyEventMatcher extends TypeSafeMatcher<KeyEvent> {
        private KeyEvent mEventToMatch;

        public KeyEventMatcher(KeyEvent eventToMatch) {
            mEventToMatch = eventToMatch;
        }

        @Override
        protected boolean matchesSafely(KeyEvent item) {
            return (mEventToMatch.getKeyCode() == item.getKeyCode())
                    && (mEventToMatch.getAction() == item.getAction());
        }

        @Override
        public void describeTo(Description description) {
            description.appendText("Matches key event");
        }
    }
}
