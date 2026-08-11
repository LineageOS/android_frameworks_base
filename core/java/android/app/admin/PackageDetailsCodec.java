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

package android.app.admin;

import static android.app.admin.flags.Flags.FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.util.Slog;

import java.nio.charset.StandardCharsets;

/**
 * Coder/Decoder for {@link PackageDetails} using {@link PackageDetailsTransport}.
 *
 * @hide
 */
@Hide
@FlaggedApi(FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED)
public final class PackageDetailsCodec {

    private static final String TAG = "PackageDetailsCodec";

    private PackageDetailsCodec() {}

    /** Encodes a {@link PackageDetails} into a serialized string. */
    public static @Nullable String encode(@NonNull PackageDetails details) {
        if (details == null) {
            return null;
        }
        PackageDetailsTransport transport = details.createTransport();
        Parcel parcel = Parcel.obtain();
        try {
            transport.writeToParcel(parcel, 0);
            byte[] bytes = parcel.marshall();
            return new String(bytes, StandardCharsets.ISO_8859_1);
        } finally {
            parcel.recycle();
        }
    }

    /** Decodes a {@link PackageDetails} from a serialized string. */
    public static @Nullable PackageDetails decode(@NonNull String serialized) {
        if (serialized == null || serialized.isEmpty()) {
            return null;
        }
        try {
            byte[] bytes = serialized.getBytes(StandardCharsets.ISO_8859_1);
            Parcel parcel = Parcel.obtain();
            try {
                parcel.unmarshall(bytes, 0, bytes.length);
                parcel.setDataPosition(0);
                PackageDetailsTransport transport =
                        PackageDetailsTransport.CREATOR.createFromParcel(parcel);
                return new PackageDetails(transport);
            } finally {
                parcel.recycle();
            }
        } catch (Throwable t) {
            Slog.e(TAG, "Failed to decode PackageDetails from payload", t);
            return null;
        }
    }
}
