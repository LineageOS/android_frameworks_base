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

package com.android.server.input;

import android.annotation.NonNull;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.SignedPackage;
import android.content.res.XmlResourceParser;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.internal.util.XmlUtils;
import com.android.modules.utils.TypedXmlPullParser;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.Arrays;

/**
 * Manages the allowed peripheral customization apps by loading and parsing the
 * peripheral_customization_apps.xml file.
 */
final class AllowedPeripheralAppsManager {
    private static final String TAG = "AllowedPeripheralAppsManager";

    private static final int SUPPORTED_VERSION = 1;

    // XML tags and attributes for allowed peripheral customization apps
    /** The root tag for the XML file. */
    private static final String TAG_REGISTERED_APPS = "peripheral-customization-apps";
    /** Tag specifying the version of the XML schema. */
    private static final String TAG_VERSION = "version";
    /** Tag defining a single allowed application. */
    private static final String TAG_APP = "peripheral-customization-app";
    /** Attribute specifying the application package name. */
    private static final String ATTRIBUTE_PACKAGE = "package";
    /**
     * Attribute specifying the Vendor ID (VID) of the peripheral device. This is a 16-bit
     * unsigned integer that uniquely identifies the manufacturer of the device.
     */
    private static final String ATTRIBUTE_VID = "vendorId";
    /**
     * Attribute specifying the SHA256 digest of the application's signing certificate. This is used
     * to verify the authenticity of the application.
     * The digest should be provided as a hexadecimal string.
     * This attribute is mandatory.
     */
    private static final String ATTRIBUTE_DIGEST = "digest";

    private final Context mContext;

    private volatile SparseArray<SignedPackage> mAllowedAppsByVendorId = null;

    AllowedPeripheralAppsManager(Context context) {
        mContext = context;
    }

    private void readAllowedAppsFromXml(TypedXmlPullParser parser,
            SparseArray<SignedPackage> parsedApps) throws IOException, XmlPullParserException {
        final int outerDepth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > outerDepth)) {
            if (type != XmlPullParser.START_TAG) {
                continue;
            }
            String tagName = parser.getName();
            switch (tagName) {
                case TAG_VERSION -> {
                    int version;
                    try {
                        version = Integer.parseInt(parser.nextText());
                    } catch (NumberFormatException e) {
                        throw new XmlPullParserException(
                                "Invalid version format: " + e.getMessage() + " at "
                                        + parser.getPositionDescription());
                    }
                    if (version != SUPPORTED_VERSION) {
                        throw new IllegalArgumentException(
                                "Unsupported version: " + version + ". Supported version is: "
                                        + SUPPORTED_VERSION);
                    }
                }
                case TAG_APP -> {
                    String packageName = parser.getAttributeValue(null, ATTRIBUTE_PACKAGE);
                    int vendorId = parser.getAttributeIntHex(null, ATTRIBUTE_VID, -1);
                    byte[] digest = parser.getAttributeBytesHex(null, ATTRIBUTE_DIGEST, null);
                    if (packageName == null) {
                        throw new XmlPullParserException(
                                "Missing '" + ATTRIBUTE_PACKAGE + "' attribute for " + TAG_APP
                                        + " tag at " + parser.getPositionDescription());
                    }

                    if (vendorId == -1) {
                        throw new XmlPullParserException(
                                "Missing or invalid '" + ATTRIBUTE_VID + "' attribute for "
                                        + TAG_APP + " tag at " + parser.getPositionDescription());
                    }

                    if (vendorId < 0 || vendorId > 0xFFFF) {
                        throw new XmlPullParserException("Invalid VID: " + vendorId
                                + ". VID must be a 16-bit unsigned number at "
                                + parser.getPositionDescription());
                    }

                    if (digest == null || digest.length == 0) {
                        throw new XmlPullParserException(
                                "Missing or invalid '" + ATTRIBUTE_DIGEST + "' attribute for "
                                        + TAG_APP + " tag at " + parser.getPositionDescription());
                    }

                    SignedPackage signedPackage = new SignedPackage(packageName, digest);

                    if (parsedApps.get(vendorId) != null) {
                        Slog.w(TAG,
                                "Duplicate entries found for VID: " + Integer.toHexString(vendorId)
                                        + ". Replacing existing package " + parsedApps.get(
                                        vendorId).getPackageName() + " with new package "
                                        + packageName);
                    }
                    parsedApps.put(vendorId, signedPackage);
                }
            }
        }
    }

    /**
     * Parses the allowed apps XML file and populates the provided SparseArray.
     */
    private void parseXmlFile(TypedXmlPullParser parser, SparseArray<SignedPackage> parsedApps)
            throws IOException, XmlPullParserException {
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (type != XmlPullParser.START_TAG) {
                continue;
            }
            if (TAG_REGISTERED_APPS.equals(parser.getName())) {
                readAllowedAppsFromXml(parser, parsedApps);
            }
        }
    }

    private SparseArray<SignedPackage> getAllowedAppsByVendorId() {
        SparseArray<SignedPackage> result = mAllowedAppsByVendorId;

        if (result == null) {
            synchronized (this) {
                result = mAllowedAppsByVendorId;
                if (result == null) {
                    SparseArray<SignedPackage> parsedApps = new SparseArray<>();
                    try (XmlResourceParser parser = mContext.getResources().getXml(
                            R.xml.peripheral_customization_apps)) {
                        parseXmlFile(XmlUtils.makeTyped(parser), parsedApps);
                    } catch (Exception e) {
                        throw new RuntimeException(
                                "Failed to load allowed peripheral customization apps. This is a "
                                        + "fatal error as peripheral customization features will "
                                        + "not function correctly.",
                                e);
                    }
                    mAllowedAppsByVendorId = result = parsedApps;
                }
            }
        }
        return result;
    }

    /**
     * Checks if a package is allowed for peripheral customization with the given vendor ID.
     *
     * @param vendorId The vendor ID (VID)
     * @param callingUid The calling UID
     * @return true if the package is allowed, false otherwise
     */
    public boolean isAppAllowed(int vendorId, int callingUid) {
        SparseArray<SignedPackage> allowedApps = getAllowedAppsByVendorId();

        SignedPackage allowedPackage = allowedApps.get(vendorId);

        if (allowedPackage == null) {
            Slog.i(TAG, "No app found for VID " + Integer.toHexString(vendorId));
            return false;
        }

        String allowedPackageName = allowedPackage.getPackageName();

        PackageManager packageManager = mContext.getPackageManager();
        String[] packageNames = packageManager.getPackagesForUid(callingUid);
        if (packageNames == null || packageNames.length == 0) {
            Slog.i(TAG, "Unable to determine calling package names for UID " + callingUid
                    + ". Denying allowance.");
            return false;
        }

        boolean packageMatch = false;
        for (String packageName : packageNames) {
            if (allowedPackageName.equals(packageName)) {
                packageMatch = true;
                break;
            }
        }

        if (!packageMatch) {
            Slog.i(TAG, "None of the packages " + Arrays.toString(packageNames)
                    + " match allowed package " + allowedPackageName + " for VID "
                    + Integer.toHexString(vendorId));
            return false;
        }

        if (!allowedPackage.hasCertificateDigest()) {
            // Should be impossible if XML parsed correctly
            Slog.e(TAG, "Package " + allowedPackageName + " is missing certificate digest for VID "
                    + Integer.toHexString(vendorId));
            return false;
        }
        byte[] allowedDigest = allowedPackage.getCertificateDigest();
        if (!packageManager.hasSigningCertificate(
                callingUid,
                allowedDigest,
                PackageManager.CERT_INPUT_SHA256
        )) {
            Slog.i(TAG, "Package " + allowedPackageName + " digest mismatch for VID "
                    + Integer.toHexString(vendorId));
            return false;
        }
        Slog.d(TAG, "Package " + allowedPackageName + " is an allowed app for VID "
                + Integer.toHexString(vendorId));
        return true;
    }

    public void addAllowedPeripheralApp(int vendorId, @NonNull String packageName,
            @NonNull byte[] certificateDigest) {
        SparseArray<SignedPackage> allowedApps = getAllowedAppsByVendorId();
        synchronized (this) {
            allowedApps.put(vendorId, new SignedPackage(packageName, certificateDigest));
        }
    }

    public void removeAllowedPeripheralApp(int vendorId, @NonNull String packageName) {
        SparseArray<SignedPackage> allowedApps = getAllowedAppsByVendorId();
        synchronized (this) {
            SignedPackage allowed = allowedApps.get(vendorId);
            if (allowed != null && allowed.getPackageName().equals(packageName)) {
                allowedApps.remove(vendorId);
            }
        }
    }
}
