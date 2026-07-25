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
import android.util.SparseArray;

import java.util.Objects;

/** Represents the gesture intents supported by the device, optionally per display. */
@Hide
public final class GestureIntentSupport {
    private final AidlGestureIntentSupport mAidlSupport;

    /** Checks if a specific {@code action} is supported on a specific {@code displayId}. */
    public boolean isActionSupported(int displayId, int action) {
        int actions = getSupportedActionsBitSet(displayId);
        return (actions & (1 << action)) != 0;
    }

    /** Returns the bitset of all supported actions on a specific {@code displayId}. */
    public int getSupportedActionsBitSet(int displayId) {
        if (mAidlSupport.displayIds != null) {
            for (int i = 0; i < mAidlSupport.displayIds.length; i++) {
                if (mAidlSupport.displayIds[i] == displayId) {
                    return mAidlSupport.supportedActions[i];
                }
            }
        }
        return 0;
    }

    /** @hide */
    public GestureIntentSupport(@NonNull AidlGestureIntentSupport aidlSupport) {
        mAidlSupport = Objects.requireNonNull(aidlSupport);
    }

    /** @hide */
    public AidlGestureIntentSupport getAidlObject() {
        return mAidlSupport;
    }

    /** Builder for {@link GestureIntentSupport}. */
    public static final class Builder {
        private final SparseArray<Integer> mSupportedActionsPerDisplay = new SparseArray<>();

        /** Adds supported actions for a specific display ID. */
        @NonNull
        public Builder addSupportedActions(int displayId, int actionsBitSet) {
            int existing = mSupportedActionsPerDisplay.get(displayId, 0);
            mSupportedActionsPerDisplay.put(displayId, existing | actionsBitSet);
            return this;
        }

        /** Merges another support object into this builder. */
        @NonNull
        public Builder merge(@NonNull GestureIntentSupport other) {
            Objects.requireNonNull(other);
            if (other.mAidlSupport.displayIds != null) {
                for (int i = 0; i < other.mAidlSupport.displayIds.length; i++) {
                    int displayId = other.mAidlSupport.displayIds[i];
                    int actions = other.mAidlSupport.supportedActions[i];
                    addSupportedActions(displayId, actions);
                }
            }
            return this;
        }

        /** Builds the {@link GestureIntentSupport}. */
        @NonNull
        public GestureIntentSupport build() {
            AidlGestureIntentSupport aidl = new AidlGestureIntentSupport();
            final int size = mSupportedActionsPerDisplay.size();
            aidl.displayIds = new int[size];
            aidl.supportedActions = new int[size];
            for (int i = 0; i < size; i++) {
                aidl.displayIds[i] = mSupportedActionsPerDisplay.keyAt(i);
                aidl.supportedActions[i] = mSupportedActionsPerDisplay.valueAt(i);
            }
            return new GestureIntentSupport(aidl);
        }
    }
}
