/*
 * Copyright 2019 The Android Open Source Project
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

package com.android.server.pm;

import static android.os.Process.INVALID_UID;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.pm.PackageInstaller;
import android.content.pm.SignedPackage;

import com.android.internal.util.Preconditions;

import java.util.Objects;

/**
 * Immutable class holding information about where the request to install or update an app
 * came from.
 */
public final class InstallSource {
    /**
     * An instance of InstallSource representing an absence of knowledge of the source of
     * a package. Used in preference to null.
     */
    static final InstallSource EMPTY = new Builder().build();

    /** We also memoize this case because it is common - all un-updated system apps. */
    private static final InstallSource EMPTY_ORPHANED = new Builder().setIsOrphaned(true).build();

    /**
     * If the app was never installed before, and it was first installed by a registered app store,
     * this is the SignedPackage of the registered app store.
     * <p>
     * Unlike other fields in this class, this field (and
     * {@link #mRegisteredAppStoreClaimedUpdateOwner}) is preserved through app updates, even if
     * the registered app store is uninstalled.
     */
    @Nullable
    final SignedPackage mRegisteredAppStore;

    /**
     * Indicates whether the registered app store claimed update ownership when it first installed
     * this app.
     * <p>
     * Unlike other fields in this class, this field (and {@link #mRegisteredAppStore}) is
     * preserved through app updates, even if the registered app store is uninstalled.
     */
    final boolean mRegisteredAppStoreClaimedUpdateOwner;

    /**
     * The package that requested the installation, if known. May not correspond to a currently
     * installed package if {@link #mIsInitiatingPackageUninstalled} is true.
     */
    @Nullable
    final String mInitiatingPackageName;

    /**
     * The signing details of the initiating package, if known. Always null if
     * {@link #mInitiatingPackageName} is null.
     */
    @Nullable
    final PackageSignatures mInitiatingPackageSignatures;

    /**
     * The package on behalf of which the initiating package requested the installation, if any.
     * For example if a downloaded APK is installed via the Package Installer this could be the
     * app that performed the download. This value is provided by the initiating package and not
     * verified by the framework.
     */
    @Nullable
    final String mOriginatingPackageName;

    /**
     * Package name of the app that installed this package (the installer of record). Note that
     * this may be modified.
     */
    @Nullable
    final String mInstallerPackageName;

    /**
     * Package name of the app that requested the installer ownership. Note that this may be
     * modified.
     */
    @Nullable
    final String mUpdateOwnerPackageName;

    /**
     * UID of the installer package, corresponding to the {@link #mInstallerPackageName}.
     */
    final int mInstallerPackageUid;

    /**
     * UID of the app that originally created the installation session.
     */
    final int mOriginalInstallerUid;

    /**
     * Package name of the app that originally created the installation session, if known.
     */
    @Nullable
    final String mOriginalInstallerPackageName;

    /**
     * {@link android.content.Context#getAttributionTag()} of installing context.
     */
    @Nullable
    final String mInstallerAttributionTag;

    /** Indicates if the package that was the installerPackageName has been uninstalled. */
    final boolean mIsOrphaned;

    /**
     * Indicates if the package in initiatingPackageName has been uninstalled. Always false if
     * {@link #mInitiatingPackageName} is null.
     */
    final boolean mIsInitiatingPackageUninstalled;

    final int mPackageSource;

    static InstallSource create(@Nullable String initiatingPackageName,
            @Nullable String originatingPackageName, @Nullable String installerPackageName,
            int installerPackageUid, int originalInstallerUid,
            @Nullable String originalInstallerPackageName,
            @Nullable String updateOwnerPackageName,
            @Nullable String installerAttributionTag, int packageSource) {
        return create(initiatingPackageName, originatingPackageName, installerPackageName,
                installerPackageUid, originalInstallerUid, originalInstallerPackageName,
                updateOwnerPackageName, installerAttributionTag, packageSource,
                false /* isOrphaned */, false /* isInitiatingPackageUninstalled */);
    }

    static InstallSource create(@Nullable String initiatingPackageName,
            @Nullable String originatingPackageName, @Nullable String installerPackageName,
            int installerPackageUid, int originalInstallerUid,
            @Nullable String originalInstallerPackageName,
            @Nullable String updateOwnerPackageName,
            @Nullable String installerAttributionTag, int packageSource, boolean isOrphaned,
            boolean isInitiatingPackageUninstalled) {
        return new Builder()
                .setInitiatingPackageName(initiatingPackageName)
                .setOriginatingPackageName(originatingPackageName)
                .setInstallerPackageName(installerPackageName)
                .setInstallerPackageUid(installerPackageUid)
                .setOriginalInstallerUid(originalInstallerUid)
                .setOriginalInstallerPackageName(originalInstallerPackageName)
                .setUpdateOwnerPackageName(updateOwnerPackageName)
                .setInstallerAttributionTag(installerAttributionTag)
                .setPackageSource(packageSource)
                .setIsOrphaned(isOrphaned)
                .setIsInitiatingPackageUninstalled(isInitiatingPackageUninstalled)
                .build();
    }

    private InstallSource(@Nullable String initiatingPackageName,
            @Nullable String originatingPackageName, @Nullable String installerPackageName,
            int installerPackageUid, int originalInstallerUid,
            @Nullable String originalInstallerPackageName,
            @Nullable String updateOwnerPackageName,
            @Nullable String installerAttributionTag, boolean isOrphaned,
            boolean isInitiatingPackageUninstalled,
            @Nullable PackageSignatures initiatingPackageSignatures,
            int packageSource,
            @Nullable SignedPackage registeredAppStore,
            boolean registeredAppStoreClaimedUpdateOwner) {
        if (initiatingPackageName == null) {
            Preconditions.checkArgument(initiatingPackageSignatures == null);
            Preconditions.checkArgument(!isInitiatingPackageUninstalled);
        }
        mInitiatingPackageName = initiatingPackageName;
        mOriginatingPackageName = originatingPackageName;
        mInstallerPackageName = installerPackageName;
        mInstallerPackageUid = installerPackageUid;
        mOriginalInstallerUid = originalInstallerUid;
        mOriginalInstallerPackageName = originalInstallerPackageName;
        mUpdateOwnerPackageName = updateOwnerPackageName;
        mInstallerAttributionTag = installerAttributionTag;
        mIsOrphaned = isOrphaned;
        mIsInitiatingPackageUninstalled = isInitiatingPackageUninstalled;
        mInitiatingPackageSignatures = initiatingPackageSignatures;
        mPackageSource = packageSource;
        mRegisteredAppStore = registeredAppStore;
        mRegisteredAppStoreClaimedUpdateOwner = registeredAppStoreClaimedUpdateOwner;
    }

    /**
     * Return an InstallSource the same as this one except with the specified
     * {@link #mInstallerPackageName}.
     */
    InstallSource setInstallerPackage(@Nullable String installerPackageName,
            int installerPackageUid) {
        if (Objects.equals(installerPackageName, mInstallerPackageName)) {
            return this;
        }
        return new Builder(this)
                .setInstallerPackageName(installerPackageName)
                .setInstallerPackageUid(installerPackageUid)
                .build();
    }

    /**
     * Return an InstallSource the same as this one except with the specified
     * {@link #mUpdateOwnerPackageName}.
     */
    InstallSource setUpdateOwnerPackageName(@Nullable String updateOwnerPackageName) {
        if (Objects.equals(updateOwnerPackageName, mUpdateOwnerPackageName)) {
            return this;
        }
        return new Builder(this)
                .setUpdateOwnerPackageName(updateOwnerPackageName)
                .build();
    }

    /**
     * Return an InstallSource the same as this one except with the specified
     * {@link #mOriginalInstallerPackageName}.
     */
    InstallSource setOriginalInstallerPackageName(@Nullable String originalInstallerPackageName) {
        if (Objects.equals(originalInstallerPackageName, mOriginalInstallerPackageName)) {
            return this;
        }
        return new Builder(this)
                .setOriginalInstallerPackageName(originalInstallerPackageName)
                .build();
    }

    /**
     * Return an InstallSource the same as this one except with the specified value for
     * {@link #mIsOrphaned}.
     */
    InstallSource setIsOrphaned(boolean isOrphaned) {
        if (isOrphaned == mIsOrphaned) {
            return this;
        }
        return new Builder(this)
                .setIsOrphaned(isOrphaned)
                .build();
    }

    /**
     * Return an InstallSource the same as this one except with the specified
     * {@link #mInitiatingPackageSignatures}.
     */
    InstallSource setInitiatingPackageSignatures(@Nullable PackageSignatures signatures) {
        if (signatures == mInitiatingPackageSignatures) {
            return this;
        }
        return new Builder(this)
                .setInitiatingPackageSignatures(signatures)
                .build();
    }

    /**
     * Return an InstallSource the same as this one except with the specified
     * {@link #mRegisteredAppStore} and {@link #mRegisteredAppStoreClaimedUpdateOwner}.
     */
    InstallSource setRegisteredAppStore(@NonNull SignedPackage registeredAppStore,
            boolean registeredAppStoreClaimedUpdateOwner) {
        Objects.requireNonNull(registeredAppStore);
        if (Objects.equals(registeredAppStore, mRegisteredAppStore)
                && registeredAppStoreClaimedUpdateOwner == mRegisteredAppStoreClaimedUpdateOwner) {
            return this;
        }
        return new Builder(this)
                .setRegisteredAppStore(registeredAppStore)
                .setRegisteredAppStoreClaimedUpdateOwner(registeredAppStoreClaimedUpdateOwner)
                .build();
    }

    /**
     * Return an InstallSource the same as this one updated to reflect that the specified installer
     * package name has been uninstalled.
     */
    InstallSource removeInstallerPackage(@Nullable String packageName) {
        if (packageName == null) {
            return this;
        }

        boolean modified = false;
        boolean isInitiatingPackageUninstalled = mIsInitiatingPackageUninstalled;
        String originatingPackageName = mOriginatingPackageName;
        String installerPackageName = mInstallerPackageName;
        String updateOwnerPackageName = mUpdateOwnerPackageName;
        int installerPackageUid = mInstallerPackageUid;
        boolean isOrphaned = mIsOrphaned;

        if (packageName.equals(mInitiatingPackageName)) {
            if (!isInitiatingPackageUninstalled) {
                // In this case we deliberately do not clear the package name (and signatures).
                // We allow an app to retrieve details of its own install initiator even after
                // it has been uninstalled.
                isInitiatingPackageUninstalled = true;
                modified = true;
            }
        }
        if (packageName.equals(originatingPackageName)) {
            originatingPackageName = null;
            modified = true;
        }
        if (packageName.equals(installerPackageName)) {
            installerPackageName = null;
            installerPackageUid = INVALID_UID;
            isOrphaned = true;
            modified = true;
        }
        if (packageName.equals(updateOwnerPackageName)) {
            updateOwnerPackageName = null;
            modified = true;
        }

        if (!modified) {
            return this;
        }

        return new Builder(this)
                .setIsInitiatingPackageUninstalled(isInitiatingPackageUninstalled)
                .setOriginatingPackageName(originatingPackageName)
                .setInstallerPackageName(installerPackageName)
                .setInstallerPackageUid(installerPackageUid)
                .setUpdateOwnerPackageName(updateOwnerPackageName)
                .setInstallerAttributionTag(null)
                .setIsOrphaned(isOrphaned)
                .build();
    }

    @Nullable
    private static String intern(@Nullable String packageName) {
        return packageName == null ? null : packageName.intern();
    }

    /**
     * Builder for {@link InstallSource}.
     */
    public static final class Builder {
        @Nullable private String mInitiatingPackageName;
        @Nullable private PackageSignatures mInitiatingPackageSignatures;
        @Nullable private String mOriginatingPackageName;
        @Nullable private String mInstallerPackageName;
        private int mInstallerPackageUid = INVALID_UID;
        private int mOriginalInstallerUid = INVALID_UID;
        @Nullable private String mOriginalInstallerPackageName;
        @Nullable private String mUpdateOwnerPackageName;
        @Nullable private String mInstallerAttributionTag;
        private boolean mIsOrphaned;
        private boolean mIsInitiatingPackageUninstalled;
        private int mPackageSource = PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED;
        @Nullable private SignedPackage mRegisteredAppStore;
        private boolean mRegisteredAppStoreClaimedUpdateOwner;

        public Builder() {}

        public Builder(@NonNull InstallSource source) {
            Objects.requireNonNull(source);
            mInitiatingPackageName = source.mInitiatingPackageName;
            mInitiatingPackageSignatures = source.mInitiatingPackageSignatures;
            mOriginatingPackageName = source.mOriginatingPackageName;
            mInstallerPackageName = source.mInstallerPackageName;
            mInstallerPackageUid = source.mInstallerPackageUid;
            mOriginalInstallerUid = source.mOriginalInstallerUid;
            mOriginalInstallerPackageName = source.mOriginalInstallerPackageName;
            mUpdateOwnerPackageName = source.mUpdateOwnerPackageName;
            mInstallerAttributionTag = source.mInstallerAttributionTag;
            mIsOrphaned = source.mIsOrphaned;
            mIsInitiatingPackageUninstalled = source.mIsInitiatingPackageUninstalled;
            mPackageSource = source.mPackageSource;
            mRegisteredAppStore = source.mRegisteredAppStore;
            mRegisteredAppStoreClaimedUpdateOwner = source.mRegisteredAppStoreClaimedUpdateOwner;
        }

        /** Sets initiating package name. */
        public Builder setInitiatingPackageName(@Nullable String initiatingPackageName) {
            mInitiatingPackageName = initiatingPackageName;
            return this;
        }

        /** Sets initiating package signatures. */
        public Builder setInitiatingPackageSignatures(@Nullable PackageSignatures signatures) {
            mInitiatingPackageSignatures = signatures;
            return this;
        }

        /** Sets originating package name. */
        public Builder setOriginatingPackageName(@Nullable String originatingPackageName) {
            mOriginatingPackageName = originatingPackageName;
            return this;
        }

        /** Sets installer package name. */
        public Builder setInstallerPackageName(@Nullable String installerPackageName) {
            mInstallerPackageName = installerPackageName;
            return this;
        }

        /** Sets installer package UID. */
        public Builder setInstallerPackageUid(int installerPackageUid) {
            mInstallerPackageUid = installerPackageUid;
            return this;
        }

        /** Sets original installer UID. */
        public Builder setOriginalInstallerUid(int originalInstallerUid) {
            mOriginalInstallerUid = originalInstallerUid;
            return this;
        }

        /** Sets original installer package name. */
        public Builder setOriginalInstallerPackageName(
                @Nullable String originalInstallerPackageName) {
            mOriginalInstallerPackageName = originalInstallerPackageName;
            return this;
        }

        /** Sets update owner package name. */
        public Builder setUpdateOwnerPackageName(@Nullable String updateOwnerPackageName) {
            mUpdateOwnerPackageName = updateOwnerPackageName;
            return this;
        }

        /** Sets installer attribution tag. */
        public Builder setInstallerAttributionTag(@Nullable String installerAttributionTag) {
            mInstallerAttributionTag = installerAttributionTag;
            return this;
        }

        /** Sets whether orphaned. */
        public Builder setIsOrphaned(boolean isOrphaned) {
            mIsOrphaned = isOrphaned;
            return this;
        }

        /** Sets whether initiating package is uninstalled. */
        public Builder setIsInitiatingPackageUninstalled(boolean isInitiatingPackageUninstalled) {
            mIsInitiatingPackageUninstalled = isInitiatingPackageUninstalled;
            return this;
        }

        /** Sets package source. */
        public Builder setPackageSource(int packageSource) {
            mPackageSource = packageSource;
            return this;
        }

        /** Sets registered app store. */
        public Builder setRegisteredAppStore(@Nullable SignedPackage registeredAppStore) {
            mRegisteredAppStore = registeredAppStore;
            return this;
        }

        /** Sets whether registered app store claimed update owner. */
        public Builder setRegisteredAppStoreClaimedUpdateOwner(
                boolean registeredAppStoreClaimedUpdateOwner) {
            mRegisteredAppStoreClaimedUpdateOwner = registeredAppStoreClaimedUpdateOwner;
            return this;
        }

        /** Builds the {@link InstallSource}. */
        public InstallSource build() {
            final String initiatingPackageName = intern(mInitiatingPackageName);
            final String originatingPackageName = intern(mOriginatingPackageName);
            final String installerPackageName = intern(mInstallerPackageName);
            final String originalInstallerPackageName = intern(mOriginalInstallerPackageName);
            final String updateOwnerPackageName = intern(mUpdateOwnerPackageName);
            final SignedPackage registeredAppStore = mRegisteredAppStore;

            if (initiatingPackageName == null && originatingPackageName == null
                    && installerPackageName == null && originalInstallerPackageName == null
                    && updateOwnerPackageName == null
                    && mInitiatingPackageSignatures == null
                    && !mIsInitiatingPackageUninstalled
                    && mPackageSource == PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED
                    && mOriginalInstallerUid == INVALID_UID
                    && registeredAppStore == null
                    && !mRegisteredAppStoreClaimedUpdateOwner) {
                if (EMPTY != null && EMPTY_ORPHANED != null) {
                    return mIsOrphaned ? EMPTY_ORPHANED : EMPTY;
                }
            }
            return new InstallSource(initiatingPackageName, originatingPackageName,
                    installerPackageName, mInstallerPackageUid, mOriginalInstallerUid,
                    originalInstallerPackageName, updateOwnerPackageName,
                    mInstallerAttributionTag, mIsOrphaned, mIsInitiatingPackageUninstalled,
                    mInitiatingPackageSignatures, mPackageSource, registeredAppStore,
                    mRegisteredAppStoreClaimedUpdateOwner);
        }
    }
}
