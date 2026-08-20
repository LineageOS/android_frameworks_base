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

package android.view;

import static android.view.gesture.GestureIntent.ACTION_DISMISS;
import static android.view.gesture.GestureIntent.ACTION_PRIMARY;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.annotation.NonNull;
import android.content.Context;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.flags.Flags;
import android.view.gesture.GestureIntent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Test basic functions of Gesture Action subscription.
 *
 * How to run:
 * atest FrameworksCoreTests:GestureEventDispatchTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class GestureEventDispatchTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;

    @Before
    public void setUp() {
        mSetFlagsRule.enableFlags(Flags.FLAG_ABSTRACT_GESTURE_ACTION_VIEW_API);
        mContext = InstrumentationRegistry.getInstrumentation().getContext();
    }

    @Test
    public void testViewSubscription() {
        View view = new View(mContext);
        assertThat(view.isSubscribedForGestureIntentAction(ACTION_PRIMARY)).isFalse();

        view.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        assertThat(view.isSubscribedForGestureIntentAction(ACTION_PRIMARY)).isTrue();
        assertThat(view.isSubscribedForGestureIntentAction(ACTION_DISMISS)).isFalse();

        view.setSubscribedGestureIntentActions(new int[]{});
        assertThat(view.isSubscribedForGestureIntentAction(ACTION_PRIMARY)).isFalse();
    }

    @Test
    public void testViewGroupSubscriptionAggregationOnRemove() {
        ViewGroup parent = new TestFrameLayout(mContext);
        View child = new View(mContext);
        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        parent.addView(child);

        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isTrue();

        parent.removeView(child);
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isFalse();
    }

    @Test
    public void testChildSubscription_addedChild_propagatedToParent() {
        ViewGroup parent = new TestFrameLayout(mContext);
        View child = new View(mContext);

        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isFalse();

        parent.addView(child);
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isTrue();
    }

    @Test
    public void testChildSubscription_existingChildSubscribes_propagatedToParent() {
        ViewGroup parent = new TestFrameLayout(mContext);
        View child = new View(mContext);
        parent.addView(child);
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isFalse();

        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isTrue();

        child.setSubscribedGestureIntentActions(new int[]{});
        assertThat(parent.hasGestureIntentSubscription(ACTION_PRIMARY)).isFalse();
    }

    public static class TestFrameLayout extends ViewGroup {
        TestFrameLayout(Context context) {
            super(context);
        }
        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {}
    }

    private static GestureIntent createEvent(int action) {
        return new GestureIntent(action, 0);
    }

    @Test
    public void testDispatchToFocusedLeafConsumes() {
        TestViewGroup parent = new TestViewGroup(mContext);
        TestView child = new TestView(mContext);
        parent.addView(child);

        parent.requestChildFocus(child, child);
        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        parent.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        child.mConsume = true;

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(child.mOnGestureIntentEventCalls).isEqualTo(1);
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchParentIntercepts() {
        TestViewGroup parent = new TestViewGroup(mContext);
        TestView child = new TestView(mContext);
        parent.addView(child);

        parent.requestChildFocus(child, child);
        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        parent.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        parent.mIntercept = true;
        parent.mConsume = true;

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(parent.mOnInterceptGestureIntentEventCalls).isEqualTo(1);
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(1);
        assertThat(child.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchParentInterceptsWithoutSubscription() {
        TestViewGroup parent = new TestViewGroup(mContext);
        TestView child = new TestView(mContext);
        parent.addView(child);

        parent.requestChildFocus(child, child);
        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        parent.mIntercept = true;
        parent.mConsume = true;

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(parent.mOnInterceptGestureIntentEventCalls).isEqualTo(1);
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(1);
        assertThat(child.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchNullEventThrowsException() {
        View view = new View(mContext);
        assertThrows(NullPointerException.class, () -> view.dispatchGestureIntentEvent(null));
    }

    @Test
    public void testDispatchUnsubscribedViewReturnsFalse() {
        View view = new View(mContext);
        assertThat(view.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY))).isFalse();
    }

    @Test
    public void testDispatchInvalidActionReturnsFalse() {
        TestView view = new TestView(mContext);
        view.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        assertThat(view.dispatchGestureIntentEvent(new GestureIntent(0, 0))).isFalse();
        assertThat(view.dispatchGestureIntentEvent(
                new GestureIntent(GestureIntent.ACTION_MAX + 1, 0))).isFalse();
        assertThat(view.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchSingleViewConsumes() {
        TestView view = new TestView(mContext);
        view.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        view.mConsume = true;

        assertThat(view.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY))).isTrue();
        assertThat(view.mOnGestureIntentEventCalls).isEqualTo(1);
    }

    @Test
    public void testDefaultOnGestureIntentEventReturnsFalse() {
        View view = new View(mContext);
        assertThat(view.onGestureIntentEvent(createEvent(ACTION_PRIMARY))).isFalse();
    }

    @Test
    public void testDispatchNullEventToViewGroupThrowsException() {
        TestViewGroup parent = new TestViewGroup(mContext);
        assertThrows(NullPointerException.class, () -> parent.dispatchGestureIntentEvent(null));
    }

    @Test
    public void testDefaultOnInterceptReturnsFalse() {
        TestFrameLayout parent = new TestFrameLayout(mContext);
        assertThat(parent.onInterceptGestureIntentEvent(createEvent(ACTION_PRIMARY))).isFalse();
    }

    @Test
    public void testDispatchNoFocusedChildParentConsumes() {
        TestViewGroup parent = new TestViewGroup(mContext);
        parent.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        parent.mConsume = true;

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(1);
    }

    @Test
    public void testDispatchNoFocusedChildUnsubscribedReturnsFalse() {
        TestViewGroup parent = new TestViewGroup(mContext);
        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));
        assertThat(handled).isFalse();
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchFocusedChildUnsubscribedReturnsFalse() {
        TestViewGroup parent = new TestViewGroup(mContext);
        TestView child = new TestView(mContext);
        parent.addView(child);
        parent.requestChildFocus(child, child);

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isFalse();
        assertThat(child.mOnGestureIntentEventCalls).isEqualTo(0);
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testDispatchToFocusedLeafBubblesUp() {
        TestViewGroup parent = new TestViewGroup(mContext);
        TestView child = new TestView(mContext);
        parent.addView(child);

        parent.requestChildFocus(child, child);
        child.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        parent.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        child.mConsume = false;
        parent.mConsume = true;

        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(child.mOnGestureIntentEventCalls).isEqualTo(1);
        assertThat(parent.mOnGestureIntentEventCalls).isEqualTo(1);
    }

    @Test
    public void testUnfocusedPathDispatch() {
        ViewGroup parent = new TestFrameLayout(mContext);
        TestView child1 = new TestView(mContext); // Focused, not subscribed
        TestView child2 = new TestView(mContext); // Unfocused, subscribed
        child2.mConsume = true;

        parent.addView(child1);
        parent.addView(child2);

        // Request focus on child1 (using parent helper for test environment)
        parent.requestChildFocus(child1, child1);
        assertThat(parent.getFocusedChild()).isEqualTo(child1);

        // Subscribe child2
        child2.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        // Dispatch to parent
        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        assertThat(child2.mOnGestureIntentEventCalls).isEqualTo(1);
        assertThat(child1.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    @Test
    public void testUnfocusedPathDispatch_multipleSiblings_lifoOrder() {
        ViewGroup parent = new TestFrameLayout(mContext);
        TestView child1 = new TestView(mContext); // Focused, not subscribed
        TestView child2 = new TestView(mContext); // Unfocused, subscribed, added first
        TestView child3 = new TestView(mContext); // Unfocused, subscribed, added second

        child2.mConsume = true;
        child3.mConsume = true;

        parent.addView(child1);
        parent.addView(child2);
        parent.addView(child3);

        // Request focus on child1
        parent.requestChildFocus(child1, child1);

        // Subscribe both
        child2.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});
        child3.setSubscribedGestureIntentActions(new int[]{ACTION_PRIMARY});

        // Dispatch to parent
        boolean handled = parent.dispatchGestureIntentEvent(createEvent(ACTION_PRIMARY));

        assertThat(handled).isTrue();
        // LIFO: child3 (added last) should handle it and consume it
        assertThat(child3.mOnGestureIntentEventCalls).isEqualTo(1);
        // child2 should not receive it because child3 consumed it
        assertThat(child2.mOnGestureIntentEventCalls).isEqualTo(0);
    }

    public static class TestView extends View {
        public boolean mConsume = true;
        public int mOnGestureIntentEventCalls = 0;
        public GestureIntent mLastGestureIntent = null;
        public int mLastGestureAction = -1;

        TestView(Context context) {
            super(context);
        }

        @Override
        public boolean onGestureIntentEvent(@NonNull GestureIntent event) {
            mOnGestureIntentEventCalls++;
            mLastGestureIntent = event;
            mLastGestureAction = event.getAction();
            return mConsume;
        }
    }

    public static class TestViewGroup extends TestFrameLayout {
        public boolean mIntercept = false;
        public boolean mConsume = true;
        public int mOnInterceptGestureIntentEventCalls = 0;
        public int mOnGestureIntentEventCalls = 0;
        public GestureIntent mLastGestureIntent = null;
        public int mLastGestureAction = -1;

        TestViewGroup(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptGestureIntentEvent(@NonNull GestureIntent event) {
            mOnInterceptGestureIntentEventCalls++;
            return mIntercept;
        }

        @Override
        public boolean onGestureIntentEvent(@NonNull GestureIntent event) {
            mOnGestureIntentEventCalls++;
            mLastGestureIntent = event;
            mLastGestureAction = event.getAction();
            return mConsume;
        }
    }
}
