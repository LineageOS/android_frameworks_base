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

package android.app;

import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.annotation.TestApi;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Represents app interaction information for an interactor-target app pair, detailing the context
 * and nature of how and what access the interactor has for the target app.
 *
 * <p>This information can be used by the privacy setting to provide transparency to the user about
 * how an interactor can interact with a target.
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@SystemApi
public final class AppInteractionAccessInfo implements Parcelable {
    @NonNull
    public static final Creator<AppInteractionAccessInfo> CREATOR =
            new Creator<AppInteractionAccessInfo>() {
                @Override
                public AppInteractionAccessInfo createFromParcel(Parcel parcel) {
                    return new AppInteractionAccessInfo(parcel);
                }

                @Override
                public AppInteractionAccessInfo[] newArray(int size) {
                    return new AppInteractionAccessInfo[size];
                }
            };

    @NonNull private final String mInteractorPackageName;
    @NonNull private final String mTargetPackageName;
    private final boolean mIsAppFunctionSupported;
    private final boolean mIsComputerControlSupported;
    private final int mAccessFlags;

    @TestApi
    public AppInteractionAccessInfo(@NonNull String interactorPackageName,
            @NonNull String targetPackageName, boolean isAppFunctionSupported,
            boolean isComputerControlSupported,
            @AppInteractionManager.AppInteractionAccessFlags int accessFlags) {
        mInteractorPackageName = Objects.requireNonNull(interactorPackageName);
        mTargetPackageName = Objects.requireNonNull(targetPackageName);
        mIsAppFunctionSupported = isAppFunctionSupported;
        mIsComputerControlSupported = isComputerControlSupported;
        mAccessFlags = accessFlags;
    }

    private AppInteractionAccessInfo(@NonNull Parcel in) {
        this(Objects.requireNonNull(in.readString()), Objects.requireNonNull(in.readString()),
                in.readBoolean(), in.readBoolean(), in.readInt());
    }

    /** Returns the package name of the interactor app. */
    @NonNull public String getInteractorPackageName() {
        return mInteractorPackageName;
    }

    /** Returns the package name of the target app (the app being interacted with). */
    @NonNull public String getTargetPackageName() {
        return mTargetPackageName;
    }

    /** Returns whether the target app supports being interacted with via App Functions. */
    public boolean isAppFunctionSupported() {
        return mIsAppFunctionSupported;
    }

    /** Returns whether the target app supports being driven by Computer Control mechanisms. */
    public boolean isComputerControlSupported() {
        return mIsComputerControlSupported;
    }

    /** Returns the access flags for the given interactor and target app. */
    @AppInteractionManager.AppInteractionAccessFlags
    public int getAccessFlags() {
        return mAccessFlags;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppInteractionAccessInfo that = (AppInteractionAccessInfo) o;
        return mIsAppFunctionSupported == that.mIsAppFunctionSupported
                && mIsComputerControlSupported == that.mIsComputerControlSupported
                && mAccessFlags == that.mAccessFlags && Objects.equals(mInteractorPackageName,
                that.mInteractorPackageName) && Objects.equals(mTargetPackageName,
                that.mTargetPackageName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mInteractorPackageName, mTargetPackageName, mIsAppFunctionSupported,
                mIsComputerControlSupported, mAccessFlags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mInteractorPackageName);
        dest.writeString(mTargetPackageName);
        dest.writeBoolean(mIsAppFunctionSupported);
        dest.writeBoolean(mIsComputerControlSupported);
        dest.writeInt(mAccessFlags);
    }
}
