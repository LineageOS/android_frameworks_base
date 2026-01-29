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
package android.window.sharedsurface;

import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Allows a SharedAnimationProvider to declare an animation style for either geometric and/or
 * crossfade effects.
 *
 * @hide
 */
@FlaggedApi(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
public final class SharedAnimationParams implements Parcelable {
    private static final String TAG = SharedAnimationController.TAG;
    private final SparseArray<AnimationDescription> mAnimationSparseArray;

    public static final int ANIMATION_UNDEFINED = 0;
    public static final int ANIMATION_X_TRANSLATION = 1;
    public static final int ANIMATION_Y_TRANSLATION = 1 << 1;
    public static final int ANIMATION_SCALE = 1 << 2;
    public static final int ANIMATION_CROSS_FADE = 1 << 3;
    public static final int ANIMATION_CORNER_RADIUS = 1 << 4;
    public static final int ANIMATION_TRANSLATION = ANIMATION_X_TRANSLATION
            | ANIMATION_Y_TRANSLATION;
    public static final int ANIMATION_GEOMETRIC = ANIMATION_TRANSLATION | ANIMATION_SCALE;

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"ANIMATION_"}, flag = true, value = {
            ANIMATION_UNDEFINED,
            ANIMATION_X_TRANSLATION,
            ANIMATION_Y_TRANSLATION,
            ANIMATION_SCALE,
            ANIMATION_CROSS_FADE,
            ANIMATION_CORNER_RADIUS
    })
    public @interface AnimationFlags {}

    public SharedAnimationParams() {
        mAnimationSparseArray = new SparseArray<>();
    }

    private SharedAnimationParams(Parcel in) {
        mAnimationSparseArray = in.readSparseArray(AnimationDescription.class.getClassLoader(),
                AnimationDescription.class);
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeSparseArray(mAnimationSparseArray);
    }

    @NonNull
    public static final Creator<SharedAnimationParams> CREATOR = new Creator<>() {
        @Override
        public SharedAnimationParams createFromParcel(Parcel in) {
            return new SharedAnimationParams(in);
        }

        @Override
        public SharedAnimationParams[] newArray(int size) {
            return new SharedAnimationParams[size];
        }
    };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public String toString() {
        return "SharedAnimationParams, Animations= " + mAnimationSparseArray.toString();
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof SharedAnimationParams other)) return false;

        if (mAnimationSparseArray.size() != other.mAnimationSparseArray.size()) {
            return false;
        }

        for (int i = 0; i < mAnimationSparseArray.size(); i++) {
            int key = mAnimationSparseArray.keyAt(i);
            if (!Objects.equals(mAnimationSparseArray.valueAt(i),
                    other.mAnimationSparseArray.get(key))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int result = 1;
        for (int i = 0; i < mAnimationSparseArray.size(); i++) {
            result = 31 * result + Integer.hashCode(mAnimationSparseArray.keyAt(i));
            result = 31 * result + Objects.hashCode(mAnimationSparseArray.valueAt(i));
        }
        return result;
    }

    /**
     * Record a requested animation property from the client.
     */
    private static class AnimationDescription implements Parcelable {

        private final @AnimationFlags int mType;

        private AnimationDescription(Parcel in) {
            mType = in.readInt();
        }

        public static final Creator<AnimationDescription> CREATOR = new Creator<>() {
            @Override
            public AnimationDescription createFromParcel(Parcel in) {
                return new AnimationDescription(in);
            }

            @Override
            public AnimationDescription[] newArray(int size) {
                return new AnimationDescription[size];
            }
        };

        @Override
        public boolean equals(@Nullable Object obj) {
            if (obj instanceof AnimationDescription other) {
                return mType == other.mType;
            }
            return false;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(mType);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mType);
        }
    }

}
