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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A class containing details of a package, used by several security log events.
 *
 * <p>Encapsulates package information associated with package-related security events such as
 * {@link SecurityLog#TAG_PACKAGE_INSTALL_FAILED} and {@link
 * SecurityLog#TAG_PACKAGE_UNINSTALL_FAILED}.
 */
@FlaggedApi(FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED)
public final class PackageDetails {

    /** Unspecified installation source. */
    public static final int INSTALLATION_SOURCE_UNSPECIFIED = 0;

    /** Pre-installed system app factory version installation. */
    public static final int INSTALLATION_SOURCE_SYSTEM_APP_FACTORY = 1;

    /** Updated system app installation (overwriting/replacing factory version). */
    public static final int INSTALLATION_SOURCE_SYSTEM_APP_UPDATED = 2;

    /** Installation initiated from a privileged installer (holding INSTALL_PACKAGES permission). */
    public static final int INSTALLATION_SOURCE_PRIVILEGED_INSTALLER = 3;

    /**
     * Installation initiated via custom sideloading, ADB local install, or third-party installer.
     */
    public static final int INSTALLATION_SOURCE_CUSTOM = 4;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"INSTALLATION_SOURCE_"},
            value = {
                INSTALLATION_SOURCE_UNSPECIFIED,
                INSTALLATION_SOURCE_SYSTEM_APP_FACTORY,
                INSTALLATION_SOURCE_SYSTEM_APP_UPDATED,
                INSTALLATION_SOURCE_PRIVILEGED_INSTALLER,
                INSTALLATION_SOURCE_CUSTOM
            })
    public @interface InstallationSource {}

    /** Unspecified user-facing classification. */
    public static final int USER_FACING_TYPE_UNSPECIFIED = 0;

    /** App declares at least one activity with ACTION_MAIN + CATEGORY_LAUNCHER. */
    public static final int USER_FACING_TYPE_USER_FACING = 1;

    /** App is a background service, library, overlay, or middleware without launcher icon. */
    public static final int USER_FACING_TYPE_NOT_USER_FACING = 2;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"USER_FACING_TYPE_"},
            value = {
                USER_FACING_TYPE_UNSPECIFIED,
                USER_FACING_TYPE_USER_FACING,
                USER_FACING_TYPE_NOT_USER_FACING
            })
    public @interface UserFacingType {}

    private final String mPackageName;
    private final long mVersionCode;
    private final String mVersionName;
    private final String mDisplayName;
    private final String mInstallerPackageName;
    private final @InstallationSource int mInstallationSource;
    private final @UserFacingType int mUserFacingType;
    private final List<String> mSigningKeyCerts;

    private PackageDetails(Builder builder) {
        mPackageName = Objects.requireNonNull(builder.mPackageName, "packageName cannot be null");
        mVersionCode = builder.mVersionCode;
        mVersionName = builder.mVersionName;
        mDisplayName = builder.mDisplayName;
        mInstallerPackageName = builder.mInstallerPackageName;
        mInstallationSource = builder.mInstallationSource;
        mUserFacingType = builder.mUserFacingType;
        mSigningKeyCerts = Collections.unmodifiableList(new ArrayList<>(builder.mSigningKeyCerts));
    }

    /**
     * Constructs a {@link PackageDetails} object from a transport object.
     *
     * @param transport the transport object.
     * @hide
     */
    @Hide
    public PackageDetails(@NonNull PackageDetailsTransport transport) {
        Objects.requireNonNull(transport, "transport cannot be null");
        mPackageName = Objects.requireNonNull(transport.packageName, "packageName cannot be null");
        mVersionCode = transport.versionCode;
        mVersionName = transport.versionName;
        mDisplayName = transport.displayName;
        mInstallerPackageName = transport.installerPackageName;
        mInstallationSource = transport.installationSource;
        mUserFacingType = transport.userFacingType;
        mSigningKeyCerts =
                transport.signingKeyCerts != null
                        ? Collections.unmodifiableList(new ArrayList<>(transport.signingKeyCerts))
                        : Collections.emptyList();
    }

    /**
     * Returns the transport representation of this {@link PackageDetails}.
     *
     * @hide
     */
    @Hide
    public @NonNull PackageDetailsTransport createTransport() {
        PackageDetailsTransport transport = new PackageDetailsTransport();
        transport.packageName = mPackageName;
        transport.versionCode = mVersionCode;
        transport.versionName = mVersionName;
        transport.displayName = mDisplayName;
        transport.installerPackageName = mInstallerPackageName;
        transport.installationSource = mInstallationSource;
        transport.userFacingType = mUserFacingType;
        transport.signingKeyCerts = new ArrayList<>(mSigningKeyCerts);
        return transport;
    }

    /** Returns the package name. */
    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    /**
     * Returns the version code of the package, or {@code 0} if unknown (for example, if
     * installation failed prior to parsing the package manifest).
     */
    public long getVersionCode() {
        return mVersionCode;
    }

    /** Returns the user-visible version name of the package, or {@code null} if unknown. */
    @Nullable
    public String getVersionName() {
        return mVersionName;
    }

    /**
     * Returns the application display name (app label) formatted using the device's default locale
     * at the time the event occurred, or {@code null} if unknown.
     */
    @Nullable
    public String getDisplayName() {
        return mDisplayName;
    }

    /** Returns the package name of the installer app, or {@code null} if unknown. */
    @Nullable
    public String getInstallerPackageName() {
        return mInstallerPackageName;
    }

    /**
     * Returns the installation source classification of this package. If an install fails before
     * the source can be identified, this returns {@link #INSTALLATION_SOURCE_UNSPECIFIED}.
     */
    public @InstallationSource int getInstallationSource() {
        return mInstallationSource;
    }

    /** Returns the user-facing classification of this package. */
    public @UserFacingType int getUserFacingType() {
        return mUserFacingType;
    }

    /**
     * Returns the lowercase hexadecimal SHA-256 fingerprints of the application signing
     * certificates.
     */
    @NonNull
    public Collection<String> getSigningKeyCerts() {
        return mSigningKeyCerts;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PackageDetails)) return false;
        PackageDetails that = (PackageDetails) o;
        return mVersionCode == that.mVersionCode
                && mInstallationSource == that.mInstallationSource
                && mUserFacingType == that.mUserFacingType
                && Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mVersionName, that.mVersionName)
                && Objects.equals(mDisplayName, that.mDisplayName)
                && Objects.equals(mInstallerPackageName, that.mInstallerPackageName)
                && Objects.equals(mSigningKeyCerts, that.mSigningKeyCerts);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mPackageName,
                mVersionCode,
                mVersionName,
                mDisplayName,
                mInstallerPackageName,
                mInstallationSource,
                mUserFacingType,
                mSigningKeyCerts);
    }

    @Override
    public String toString() {
        return "PackageDetails{"
                + "packageName='"
                + mPackageName
                + '\''
                + ", versionCode="
                + mVersionCode
                + ", versionName='"
                + mVersionName
                + '\''
                + ", displayName='"
                + mDisplayName
                + '\''
                + ", installerPackageName='"
                + mInstallerPackageName
                + '\''
                + ", installationSource="
                + mInstallationSource
                + ", userFacingType="
                + mUserFacingType
                + ", signingKeyCerts="
                + mSigningKeyCerts
                + '}';
    }

    /** Builder for {@link PackageDetails}. */
    @Hide
    @FlaggedApi(FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED)
    public static final class Builder {
        private String mPackageName;
        private long mVersionCode;
        private String mVersionName;
        private String mDisplayName;
        private String mInstallerPackageName;
        private @InstallationSource int mInstallationSource = INSTALLATION_SOURCE_UNSPECIFIED;
        private @UserFacingType int mUserFacingType = USER_FACING_TYPE_UNSPECIFIED;
        private List<String> mSigningKeyCerts = new ArrayList<>();

        /**
         * Creates a new {@link Builder}.
         *
         * @param packageName the package name.
         */
        public Builder(@NonNull String packageName) {
            mPackageName = Objects.requireNonNull(packageName, "packageName cannot be null");
        }

        /** Sets the package version code. */
        @NonNull
        public Builder setVersionCode(long versionCode) {
            mVersionCode = versionCode;
            return this;
        }

        /** Sets the package version name string. */
        @NonNull
        public Builder setVersionName(@Nullable String versionName) {
            mVersionName = versionName;
            return this;
        }

        /** Sets the display label of the package. */
        @NonNull
        public Builder setDisplayName(@Nullable String displayName) {
            mDisplayName = displayName;
            return this;
        }

        /** Sets the installer package name. */
        @NonNull
        public Builder setInstallerPackageName(@Nullable String installerPackageName) {
            mInstallerPackageName = installerPackageName;
            return this;
        }

        /** Sets the installation source classification. */
        @NonNull
        public Builder setInstallationSource(@InstallationSource int installationSource) {
            mInstallationSource = installationSource;
            return this;
        }

        /** Sets the user-facing classification. */
        @NonNull
        public Builder setUserFacingType(@UserFacingType int userFacingType) {
            mUserFacingType = userFacingType;
            return this;
        }

        private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");

        /** Sets the collection of signing certificate digests (lowercase SHA-256 fingerprints). */
        @NonNull
        public Builder setSigningKeyCerts(@NonNull Collection<String> signingKeyCerts) {
            Objects.requireNonNull(signingKeyCerts, "signingKeyCerts cannot be null");
            List<String> validatedCerts = new ArrayList<>(signingKeyCerts.size());
            for (String cert : signingKeyCerts) {
                Objects.requireNonNull(cert, "signingKeyCerts entry cannot be null");
                String lowercaseCert = cert.toLowerCase(Locale.ROOT);
                if (!SHA256_HEX_PATTERN.matcher(lowercaseCert).matches()) {
                    throw new IllegalArgumentException(
                            "signingKeyCerts entry must be a valid 64-character SHA-256 "
                                    + "hex string: "
                                    + cert);
                }
                validatedCerts.add(lowercaseCert);
            }
            mSigningKeyCerts = validatedCerts;
            return this;
        }

        /** Builds and returns the {@link PackageDetails}. */
        @NonNull
        public PackageDetails build() {
            return new PackageDetails(this);
        }
    }
}
