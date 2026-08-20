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

package android.view.gesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.os.Binder;
import android.os.IBinder;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Test for the {@link GestureIntentSubscriptionParams} class. */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class GestureIntentSubscriptionParamsTest {

    @Test
    public void getters() {
        IBinder token = new Binder();
        int actions = 5;
        int displayId = 2;

        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(token, actions, displayId);

        assertEquals(token, params.getWindowToken());
        assertEquals(actions, params.getActionsBitSet());
        assertEquals(displayId, params.getDisplayId());
    }

    @Test
    public void equalsAndHashCode() {
        IBinder token1 = new Binder();
        IBinder token2 = new Binder();

        GestureIntentSubscriptionParams params1 = new GestureIntentSubscriptionParams(token1, 5, 2);
        GestureIntentSubscriptionParams params2 = new GestureIntentSubscriptionParams(token1, 5, 2);
        GestureIntentSubscriptionParams params3 = new GestureIntentSubscriptionParams(token2, 5, 2);
        GestureIntentSubscriptionParams params4 = new GestureIntentSubscriptionParams(token1, 6, 2);

        assertEquals(params1, params2);
        assertEquals(params1.hashCode(), params2.hashCode());

        assertNotEquals(params1, params3);
        assertNotEquals(params1, params4);
    }
}
