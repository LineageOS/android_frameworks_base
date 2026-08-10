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

import android.content.Context;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.flags.Flags;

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
}
