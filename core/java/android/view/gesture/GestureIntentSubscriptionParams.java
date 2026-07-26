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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.IBinder;

import java.util.Objects;

/** Parameters for a gesture intent subscription. */
@Hide
public final class GestureIntentSubscriptionParams {
    private final AidlGestureIntentSubscriptionParams mAidlParams;

    public GestureIntentSubscriptionParams(
            @NonNull IBinder windowToken, int actionsBitSet, int displayId) {
        mAidlParams = new AidlGestureIntentSubscriptionParams();
        mAidlParams.windowToken = Objects.requireNonNull(windowToken, "windowToken cannot be null");
        mAidlParams.actionsBitSet = actionsBitSet;
        mAidlParams.displayId = displayId;
    }

    /** @hide */
    public GestureIntentSubscriptionParams(
            @NonNull AidlGestureIntentSubscriptionParams aidlParams) {
        mAidlParams = Objects.requireNonNull(aidlParams);
    }

    /** @hide */
    public AidlGestureIntentSubscriptionParams getAidlObject() {
        return mAidlParams;
    }

    /**
     * Provides the window token associated with the subscription.
     *
     * <p>For a {@link android.view.View}, this is the token of the window to which the View is
     * attached to.
     */
    public IBinder getWindowToken() {
        return mAidlParams.windowToken;
    }

    /**
     * Returns a bitset of gesture actions this subscription is interested in.
     *
     * <p>For a supported gesture action, the corresponding bit in the bitset will be set to 1.
     */
    public int getActionsBitSet() {
        return mAidlParams.actionsBitSet;
    }

    /** Returns the ID of the display that hosts the subscription. */
    public int getDisplayId() {
        return mAidlParams.displayId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        GestureIntentSubscriptionParams that = (GestureIntentSubscriptionParams) o;
        return mAidlParams.equals(that.mAidlParams);
    }

    @Override
    public int hashCode() {
        return mAidlParams.hashCode();
    }
}
