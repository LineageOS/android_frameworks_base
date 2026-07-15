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

package android.app.admin.dataleakprevention;

import android.annotation.CallSuper;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SuppressLint;
import android.os.Parcel;
import android.os.ParcelFormatException;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/** Represents the verdict of a Data Leak Prevention (DLP) check. */
@Hide
@SuppressLint({"ParcelNotFinal"})
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public abstract class DataLeakPreventionVerdict implements Parcelable {
    private static final int PARCEL_TOKEN_ALLOW = 1;
    private static final int PARCEL_TOKEN_BLOCK = 2;
    private static final int PARCEL_TOKEN_REDACT = 3;

    @Hide
    DataLeakPreventionVerdict() {}

    @Hide
    DataLeakPreventionVerdict(Parcel in) {
        in.readInt(); // skip token, the concrete type is already known.
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @CallSuper
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(getParcelToken());
    }

    private int getParcelToken() {
        if (this instanceof DataLeakPreventionVerdictAllow) {
            return PARCEL_TOKEN_ALLOW;
        } else if (this instanceof DataLeakPreventionVerdictBlock) {
            return PARCEL_TOKEN_BLOCK;
        } else if (this instanceof DataLeakPreventionVerdictRedact) {
            return PARCEL_TOKEN_REDACT;
        } else {
            throw new IllegalArgumentException(
                    "Unexpected DataLeakPreventionVerdict type in parcel: " + this.getClass());
        }
    }

    public static final @NonNull Parcelable.Creator<DataLeakPreventionVerdict> CREATOR =
            new Parcelable.Creator<DataLeakPreventionVerdict>() {
                public DataLeakPreventionVerdict createFromParcel(Parcel in) {
                    final int initialPosition = in.dataPosition();
                    final int parcelToken = in.readInt();
                    // Move back to the position from before parcelToken was read.
                    in.setDataPosition(initialPosition);
                    return switch (parcelToken) {
                        case PARCEL_TOKEN_ALLOW ->
                                DataLeakPreventionVerdictAllow.CREATOR.createFromParcel(in);
                        case PARCEL_TOKEN_BLOCK ->
                                DataLeakPreventionVerdictBlock.CREATOR.createFromParcel(in);
                        case PARCEL_TOKEN_REDACT ->
                                DataLeakPreventionVerdictRedact.CREATOR.createFromParcel(in);
                        default ->
                                throw new ParcelFormatException(
                                        "Unexpected DataLeakPreventionVerdict token in parcel: "
                                                + parcelToken);
                    };
                }

                public DataLeakPreventionVerdict[] newArray(int size) {
                    return new DataLeakPreventionVerdict[size];
                }
            };
}
