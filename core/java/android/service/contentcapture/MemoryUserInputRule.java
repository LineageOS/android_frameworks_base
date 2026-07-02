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

package android.service.contentcapture;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/** A Content Capture processing rule applying to memory user input features. */
@SystemApi
@FlaggedApi(android.view.contentcapture.flags.Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class MemoryUserInputRule extends ContentCaptureProcessingRule {

    @NonNull private final String mPackageName;

    @NonNull private final String mViewId;

    /**
     * Creates a new rule for tracking user inputs on a specific view in the specified package.
     *
     * @param packageName The package name associated with this rule.
     * @param viewId The tracked view ID (without the package name prefix).
     */
    public MemoryUserInputRule(@NonNull String packageName, @NonNull String viewId) {
        super(TYPE_MEMORY_USER_INPUT_RULE);
        mPackageName = Objects.requireNonNull(packageName);
        mViewId = Objects.requireNonNull(viewId);
    }

    MemoryUserInputRule(@NonNull Parcel in) {
        super(TYPE_MEMORY_USER_INPUT_RULE);
        mPackageName = Objects.requireNonNull(in.readString8());
        mViewId = Objects.requireNonNull(in.readString8());
    }

    /** Gets the package name associated with this rule. */
    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    /** Gets the tracked view ID (without the package name prefix). */
    @NonNull
    public String getViewId() {
        return mViewId;
    }

    @Override
    public int describeContents() {
        return super.describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
    }

    @Hide
    @Override
    protected void writeToParcelImpl(@NonNull Parcel dest, int flags) {
        dest.writeString8(mPackageName);
        dest.writeString8(mViewId);
    }

    @NonNull
    public static final Creator<MemoryUserInputRule> CREATOR =
            new Creator<MemoryUserInputRule>() {
                @Nullable
                @Override
                public MemoryUserInputRule createFromParcel(Parcel in) {
                    int type = in.readInt();
                    if (type != TYPE_MEMORY_USER_INPUT_RULE) {
                        throw new IllegalArgumentException("Invalid rule type: " + type);
                    }
                    return new MemoryUserInputRule(in);
                }

                @Override
                public MemoryUserInputRule[] newArray(int size) {
                    return new MemoryUserInputRule[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        MemoryUserInputRule that = (MemoryUserInputRule) o;
        return Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mViewId, that.mViewId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mPackageName, mViewId);
    }

    @Override
    public String toString() {
        return "MemoryUserInputRule{"
                + "packageName='"
                + mPackageName
                + '\''
                + ", viewId='"
                + mViewId
                + '\''
                + '}';
    }
}
