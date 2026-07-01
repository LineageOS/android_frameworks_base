/*
 * Copyright (C) 2021 The Android Open Source Project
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

package android.graphics.fonts;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.ParcelFileDescriptor;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/** Request for updating a font file on the system. */
@SystemApi
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public final class FontFileUpdateRequest {

    /** Indicates that the font file update request is a base font update. */
    @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
    public static final int TYPE_DEFAULT = 0;

    /** Indicates that the font file update request is a supplemental font update. */
    @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
    public static final int TYPE_SUPPLEMENTAL = 1;

    /** The type of the font file update. */
    @Hide
    @IntDef(
            prefix = "TYPE_",
            value = {
                TYPE_DEFAULT,
                TYPE_SUPPLEMENTAL,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Type {}

    private final ParcelFileDescriptor mParcelFileDescriptor;
    private final byte[] mSignature;
    private final @Type int mType;

    /**
     * Creates a FontFileUpdateRequest with the given file and signature.
     *
     * @param parcelFileDescriptor A file descriptor of the font file.
     * @param signature A PKCS#7 detached signature for verifying the font file.
     */
    public FontFileUpdateRequest(
            @NonNull ParcelFileDescriptor parcelFileDescriptor, @NonNull byte[] signature) {
        this(parcelFileDescriptor, signature, TYPE_DEFAULT);
    }

    /**
     * Creates a FontFileUpdateRequest with the given file, signature, and type.
     *
     * @param parcelFileDescriptor A file descriptor of the font file.
     * @param signature A PKCS#7 detached signature for verifying the font file.
     * @param type The type of the font file update, either {@link #TYPE_DEFAULT} or {@link
     *     #TYPE_SUPPLEMENTAL}
     */
    @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
    public FontFileUpdateRequest(
            @NonNull ParcelFileDescriptor parcelFileDescriptor,
            @NonNull byte[] signature,
            @Type int type) {
        Objects.requireNonNull(parcelFileDescriptor);
        Objects.requireNonNull(signature);
        mParcelFileDescriptor = parcelFileDescriptor;
        mSignature = signature;
        mType = type;
    }

    /** Returns the file descriptor of the font file. */
    @NonNull
    public ParcelFileDescriptor getParcelFileDescriptor() {
        return mParcelFileDescriptor;
    }

    /** Returns the PKCS#7 detached signature for verifying the font file. */
    @NonNull
    public byte[] getSignature() {
        return mSignature;
    }

    /** Returns the type. */
    @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
    public @Type int getType() {
        return mType;
    }
}
