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

package android.content.pm;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Memory budget information for an application.
 * @hide
 */
public final class MemoryBudget implements Parcelable {
    public static final int STATE_FOREGROUND = 1;
    public static final int STATE_PERCEPTIBLE = 2;
    public static final int STATE_BACKGROUND = 3;

    @IntDef(prefix = { "STATE_" }, value = {
            STATE_FOREGROUND,
            STATE_PERCEPTIBLE,
            STATE_BACKGROUND
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface State {}

    public int mMaxMb = -1;
    public @State int mState = STATE_FOREGROUND;
    public int additionalBytesPerDisplayPixel = 0;

    /**
     * Return the name of the state, for debug messages.
     */
    public static String stateString(int state) {
        return switch (state) {
            case STATE_FOREGROUND -> "foreground";
            case STATE_PERCEPTIBLE -> "perceptible";
            case STATE_BACKGROUND -> "background";
            default -> "unknown";
        };
    }

    public MemoryBudget() {}

    public MemoryBudget(int maxMb, @State int state) {
        this(maxMb, state, 0);
    }

    public MemoryBudget(int maxMb, @State int state, int additionalBytesPerDisplayPixel) {
        this.mMaxMb = maxMb;
        this.mState = state;
        this.additionalBytesPerDisplayPixel = additionalBytesPerDisplayPixel;
    }

    public MemoryBudget(@NonNull MemoryBudget orig) {
        this.mMaxMb = orig.mMaxMb;
        this.mState = orig.mState;
        this.additionalBytesPerDisplayPixel = orig.additionalBytesPerDisplayPixel;
    }

    private MemoryBudget(Parcel source) {
        mMaxMb = source.readInt();
        mState = source.readInt();
        additionalBytesPerDisplayPixel = source.readInt();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(mMaxMb);
        dest.writeInt(mState);
        dest.writeInt(additionalBytesPerDisplayPixel);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Parcelable.Creator<MemoryBudget> CREATOR =
            new Parcelable.Creator<MemoryBudget>() {
                @Override
                public MemoryBudget createFromParcel(Parcel source) {
                    return new MemoryBudget(source);
                }

                @Override
                public MemoryBudget[] newArray(int size) {
                    return new MemoryBudget[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MemoryBudget that = (MemoryBudget) o;
        return mMaxMb == that.mMaxMb && mState == that.mState
                && additionalBytesPerDisplayPixel == that.additionalBytesPerDisplayPixel;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(mMaxMb, mState, additionalBytesPerDisplayPixel);
    }

    @Override
    public String toString() {
        return "MemoryBudget{maxMb=" + mMaxMb + ", state=" + mState
                + ", additionalBytesPerDisplayPixel=" + additionalBytesPerDisplayPixel + "}";
    }
}
