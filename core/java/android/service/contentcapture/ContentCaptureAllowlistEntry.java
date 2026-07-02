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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.FlaggedApi;
import android.annotation.SystemApi;
import android.content.ComponentName;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.Objects;

/**
 * Represents an entry in the Content Capture allowlist, specifying either an entire package or a
 * specific component
 */
@SystemApi
@FlaggedApi(android.view.contentcapture.flags.Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class ContentCaptureAllowlistEntry implements Parcelable {
    @Nullable private final String mPackageName;
    @Nullable private final ComponentName mComponentName;

    /** Creates an entry that allows tracking for the specified package name. */
    public ContentCaptureAllowlistEntry(@NonNull String packageName) {
        mPackageName = Objects.requireNonNull(packageName);
        mComponentName = null;
    }

    /** Creates an entry that allows tracking for the specified component name. */
    public ContentCaptureAllowlistEntry(@NonNull ComponentName componentName) {
        mComponentName = Objects.requireNonNull(componentName);
        mPackageName = null;
    }

    private ContentCaptureAllowlistEntry(Parcel in) {
        mPackageName = in.readString8();
        mComponentName = in.readTypedObject(ComponentName.CREATOR);
    }

    @Nullable
    public String getPackageName() {
        return mPackageName;
    }

    @Nullable
    public ComponentName getComponentName() {
        return mComponentName;
    }

    public boolean isWholePackage() {
        return mPackageName != null;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mPackageName);
        dest.writeTypedObject(mComponentName, flags);
    }

    @NonNull
    public static final Creator<ContentCaptureAllowlistEntry> CREATOR =
            new Creator<ContentCaptureAllowlistEntry>() {
                @Override
                public ContentCaptureAllowlistEntry createFromParcel(Parcel in) {
                    return new ContentCaptureAllowlistEntry(in);
                }

                @Override
                public ContentCaptureAllowlistEntry[] newArray(int size) {
                    return new ContentCaptureAllowlistEntry[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ContentCaptureAllowlistEntry that = (ContentCaptureAllowlistEntry) o;
        return Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mComponentName, that.mComponentName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mComponentName);
    }

    @Override
    public String toString() {
        return "ContentCaptureAllowlistEntry{"
                + "packageName="
                + mPackageName
                + ", componentName="
                + mComponentName
                + '}';
    }
}
