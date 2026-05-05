/**
 * Copyright (C) 2026 The Android Open Source Project
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package android.app.usage;

import android.annotation.DurationMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.Objects;

/**
 * Contains usage statistics for a single app package.
 *
 * <p>This class encapsulates the total duration the app was used within a specific time range.
 *
 * <p>The specific time range for which this duration is valid is determined by the API method that
 * returns instances of this class.
 */
@FlaggedApi(android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
public final class AppUsageDuration implements Parcelable {
    private final String mPackageName;
    private final @DurationMillisLong long mTotalUsageDurationMillis;

    /**
     * Constructor for {@link AppUsageDuration}.
     *
     * @param packageName package name of the app
     * @param totalUsageDurationMillis total duration the app was used, in milliseconds
     */
    public AppUsageDuration(
            @NonNull String packageName, @DurationMillisLong long totalUsageDurationMillis) {
        Objects.requireNonNull(packageName, "packageName cannot be null");
        if (totalUsageDurationMillis < 0) {
            throw new IllegalArgumentException("totalUsageDurationMillis cannot be negative");
        }

        mPackageName = packageName;
        mTotalUsageDurationMillis = totalUsageDurationMillis;
    }

    /** @hide */
    private AppUsageDuration(Parcel in) {
        mPackageName =
                Objects.requireNonNull(in.readString8(), "packageName cannot be null from Parcel");
        final long totalUsageDurationMillis = in.readLong();
        if (totalUsageDurationMillis < 0) {
            throw new IllegalArgumentException(
                    "totalUsageDurationMillis cannot be negative from Parcel");
        }
        mTotalUsageDurationMillis = totalUsageDurationMillis;
    }

    /**
     * Returns the package name of the app.
     *
     * @return the package name of the app
     */
    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    /**
     * Returns the total duration the app was used during the range, measured in milliseconds.
     *
     * @return the total duration the app was used, in milliseconds
     */
    @DurationMillisLong
    public long getTotalUsageDurationMillis() {
        return mTotalUsageDurationMillis;
    }

    public static final @NonNull Creator<AppUsageDuration> CREATOR =
            new Creator<AppUsageDuration>() {
                @Override
                public AppUsageDuration createFromParcel(@NonNull Parcel in) {
                    return new AppUsageDuration(in);
                }

                @Override
                public AppUsageDuration[] newArray(int size) {
                    return new AppUsageDuration[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mPackageName);
        dest.writeLong(mTotalUsageDurationMillis);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AppUsageDuration)) {
            return false;
        }
        AppUsageDuration that = (AppUsageDuration) o;
        return mPackageName.equals(that.mPackageName)
                && mTotalUsageDurationMillis == that.mTotalUsageDurationMillis;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mTotalUsageDurationMillis);
    }

    @Override
    public String toString() {
        return "AppUsageDuration{"
                + "packageName="
                + mPackageName
                + ", totalUsageDurationMillis="
                + mTotalUsageDurationMillis
                + '}';
    }
}
