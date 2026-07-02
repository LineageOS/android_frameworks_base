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

/** A Content Capture processing rule applying to memory recent view features. */
@SystemApi
@FlaggedApi(android.view.contentcapture.flags.Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class MemoryRecentViewRule extends ContentCaptureProcessingRule {

    @NonNull private final String mPackageName;

    /**
     * Creates a new rule for tracking recent views in the specified package.
     *
     * @param packageName The package name associated with this rule.
     */
    public MemoryRecentViewRule(@NonNull String packageName) {
        super(TYPE_MEMORY_RECENT_VIEW_RULE);
        mPackageName = Objects.requireNonNull(packageName);
    }

    MemoryRecentViewRule(@NonNull Parcel in) {
        super(TYPE_MEMORY_RECENT_VIEW_RULE);
        mPackageName = Objects.requireNonNull(in.readString8());
    }

    /** Gets the package name associated with this rule. */
    @NonNull
    public String getPackageName() {
        return mPackageName;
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
    }

    @NonNull
    public static final Creator<MemoryRecentViewRule> CREATOR =
            new Creator<MemoryRecentViewRule>() {
                @Nullable
                @Override
                public MemoryRecentViewRule createFromParcel(Parcel in) {
                    int type = in.readInt();
                    if (type != TYPE_MEMORY_RECENT_VIEW_RULE) {
                        throw new IllegalArgumentException("Invalid rule type: " + type);
                    }
                    return new MemoryRecentViewRule(in);
                }

                @Override
                public MemoryRecentViewRule[] newArray(int size) {
                    return new MemoryRecentViewRule[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        MemoryRecentViewRule that = (MemoryRecentViewRule) o;
        return Objects.equals(mPackageName, that.mPackageName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mPackageName);
    }

    @Override
    public String toString() {
        return "MemoryRecentViewRule{" + "packageName='" + mPackageName + '\'' + '}';
    }
}
