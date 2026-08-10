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

package android.service.contentcapture.conversation;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.util.Objects;

/**
 * Defines application package identity and platform version constraints for a rule policy.
 *
 * <p>An {@code AppScope} encapsulates the target application package name, version code range,
 * and SDK level bounds that dictate when a {@link android.service.contentcapture.ConversationRule}
 * applies to captured screen content.
 *
 * <h2>Usage Example</h2>
 * <pre>{@code
 * AppScope scope = new AppScope(
 *         "com.example.chat",
 *         1000L,
 *         AppScope.VERSION_CODE_UNSET,
 *         33,
 *         Integer.MAX_VALUE);
 * }</pre>
 *
 * <h2>Framework Evaluation Logic</h2>
 * <ul>
 *   <li>When a ContentCapture session starts, the framework queries the foreground package name.
 *   <li>The rule policy is evaluated only if
 *       {@code minPackageVersionCode <= installedVersionCode <= maxPackageVersionCode} and
 *       {@code minSdkVersion <= SDK_INT <= maxSdkVersion}.
 * </ul>
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class AppScope implements Parcelable {

    /**
     * Creator for {@link AppScope}.
     */
    @NonNull
    public static final Parcelable.Creator<AppScope> CREATOR =
            new Parcelable.Creator<AppScope>() {
                @Override
                public AppScope createFromParcel(Parcel in) {
                    return new AppScope(in);
                }

                @Override
                public AppScope[] newArray(int size) {
                    return new AppScope[size];
                }
            };

    /** Version code unset constant (-1L). */
    public static final long VERSION_CODE_UNSET = -1L;

    @NonNull private final String mPackageName;
    private final long mMinPackageVersionCode;
    private final long mMaxPackageVersionCode;
    private final int mMinSdkVersion;
    private final int mMaxSdkVersion;

    /**
     * Constructs a new {@link AppScope} for the specified package.
     *
     * @param packageName Target package name string.
     */
    public AppScope(@NonNull String packageName) {
        this(packageName, VERSION_CODE_UNSET, VERSION_CODE_UNSET, 0, Integer.MAX_VALUE);
    }

    /**
     * Constructs a new {@link AppScope} with explicit version constraints.
     *
     * @param packageName Target package name string.
     * @param minPackageVersionCode Minimum package version code, or {@link #VERSION_CODE_UNSET}.
     * @param maxPackageVersionCode Maximum package version code, or {@link #VERSION_CODE_UNSET}.
     * @param minSdkVersion Minimum inclusive Android SDK version supported.
     * @param maxSdkVersion Maximum inclusive Android SDK version supported.
     */
    public AppScope(
            @NonNull String packageName,
            long minPackageVersionCode,
            long maxPackageVersionCode,
            int minSdkVersion,
            int maxSdkVersion) {
        this.mPackageName = Objects.requireNonNull(packageName, "packageName cannot be null");
        this.mMinPackageVersionCode = minPackageVersionCode;
        this.mMaxPackageVersionCode = maxPackageVersionCode;
        this.mMinSdkVersion = minSdkVersion;
        this.mMaxSdkVersion = maxSdkVersion;
    }

    private AppScope(Parcel in) {
        this.mPackageName = Objects.requireNonNull(in.readString());
        this.mMinPackageVersionCode = in.readLong();
        this.mMaxPackageVersionCode = in.readLong();
        this.mMinSdkVersion = in.readInt();
        this.mMaxSdkVersion = in.readInt();
    }

    /**
     * Returns target application package name.
     *
     * @return Package name string (e.g. "com.example.chat").
     */
    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    /**
     * Returns minimum inclusive package version code, or {@link #VERSION_CODE_UNSET}.
     *
     * @return Minimum package version code.
     */
    public long getMinPackageVersionCode() {
        return mMinPackageVersionCode;
    }

    /**
     * Returns maximum inclusive package version code, or {@link #VERSION_CODE_UNSET}.
     *
     * @return Maximum package version code.
     */
    public long getMaxPackageVersionCode() {
        return mMaxPackageVersionCode;
    }

    /**
     * Returns minimum inclusive Android SDK API level supported.
     *
     * @return Minimum SDK version code.
     */
    public int getMinSdkVersion() {
        return mMinSdkVersion;
    }

    /**
     * Returns maximum inclusive Android SDK API level supported.
     *
     * @return Maximum SDK version code.
     */
    public int getMaxSdkVersion() {
        return mMaxSdkVersion;
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's
     * marshalled representation.
     *
     * @return Describe the kinds of special objects.
     */
    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mPackageName);
        dest.writeLong(mMinPackageVersionCode);
        dest.writeLong(mMaxPackageVersionCode);
        dest.writeInt(mMinSdkVersion);
        dest.writeInt(mMaxSdkVersion);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AppScope other)) return false;
        return mMinPackageVersionCode == other.mMinPackageVersionCode
                && mMaxPackageVersionCode == other.mMaxPackageVersionCode
                && mMinSdkVersion == other.mMinSdkVersion
                && mMaxSdkVersion == other.mMaxSdkVersion
                && mPackageName.equals(other.mPackageName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mPackageName,
                mMinPackageVersionCode,
                mMaxPackageVersionCode,
                mMinSdkVersion,
                mMaxSdkVersion);
    }
}
