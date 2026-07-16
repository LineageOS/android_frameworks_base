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

package android.security;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;

import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Objects;

/**
 * Information about a key pair granted to an application via KeyChain.
 */
@FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
public final class GrantedKeyInfo implements Parcelable {
    private final String mAlias;
    private final byte[] mCertificateBytes;
    private transient X509Certificate mCertificate;

    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    public GrantedKeyInfo(@NonNull String alias, @Nullable X509Certificate certificate) {
        mAlias = Objects.requireNonNull(alias);
        mCertificate = certificate;
        if (certificate != null) {
            try {
                mCertificateBytes = certificate.getEncoded();
            } catch (CertificateEncodingException e) {
                throw new IllegalArgumentException("Invalid certificate encoding", e);
            }
        } else {
            mCertificateBytes = null;
        }
    }

    private GrantedKeyInfo(Parcel in) {
        mAlias = in.readString();
        mCertificateBytes = in.createByteArray();
    }

    /**
     * Returns the alias of the granted key pair.
     */
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    @NonNull
    public String getAlias() {
        return mAlias;
    }

    /**
     * Returns the leaf certificate of the granted key pair, or {@code null} if no certificate is
     * associated with the alias.
     */
    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    @Nullable
    public X509Certificate getCertificate() {
        if (mCertificate == null && mCertificateBytes != null) {
            mCertificate = KeyChain.toCertificate(mCertificateBytes);
        }
        return mCertificate;
    }


    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mAlias);
        dest.writeByteArray(mCertificateBytes);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @FlaggedApi(android.security.Flags.FLAG_ENABLE_DEVICE_CERTIFICATES)
    @NonNull
    public static final Creator<GrantedKeyInfo> CREATOR = new Creator<GrantedKeyInfo>() {
        @Override
        public GrantedKeyInfo createFromParcel(Parcel in) {
            return new GrantedKeyInfo(in);
        }

        @Override
        public GrantedKeyInfo[] newArray(int size) {
            return new GrantedKeyInfo[size];
        }
    };
}
