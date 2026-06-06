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

package com.android.server.companion.virtual.computercontrol.allowlist;

import static com.android.server.companion.virtual.computercontrol.allowlist.SignedPackages.INCLUDE_EVERYTHING_WILDCARD;

import android.annotation.NonNull;
import android.text.TextUtils;
import android.util.Slog;

import java.util.ArrayList;
import java.util.List;

/**
 * Utility class for parsing allowlist strings.
 */
final class AllowlistParser {
    private static final String TAG = "ComputerControlAllowlistParser";
    private static final String SIGNED_PACKAGE_SEPARATOR = ",";
    private static final String CERTIFICATE_SEPARATOR = ":";

    private AllowlistParser() {}

    /**
     * Parses a {@link SignedPackage} from a string input.
     *
     * @param input the package name, followed by a colon and a signing certificate digest
     * @return the parsed {@link SignedPackage}
     */
    @NonNull
    static SignedPackage parse(@NonNull String input) throws IllegalArgumentException {
        final int certificateSeparatorIndex = input.indexOf(CERTIFICATE_SEPARATOR);
        if (certificateSeparatorIndex <= 0) {
            throw new IllegalArgumentException("Invalid signed package input: " + input);
        }
        final String packageName = input.substring(0, certificateSeparatorIndex);
        final String certificate = input.substring(certificateSeparatorIndex + 1);
        if (TextUtils.isEmpty(packageName) || TextUtils.isEmpty(certificate)) {
            throw new IllegalArgumentException("Invalid signed package input: " + input
                    + " , package name or certificate is empty");
        }
        return new SignedPackage(packageName, certificate);
    }

    /**
     * Parses {@link SignedPackages} from a string input.
     *
     * @param input the package names, each followed by a colon and a signing certificate digest
     * @return the parsed valid {@link SignedPackages}
     */
    @NonNull
    static SignedPackages parseList(@NonNull String input) throws IllegalArgumentException {
        if (input.isEmpty()) {
            return new SignedPackages();
        }

        final List<SignedPackage> signedPackages = new ArrayList<>();
        final String[] parts = input.split(SIGNED_PACKAGE_SEPARATOR);
        if (parts.length == 0) {
            throw new IllegalArgumentException("Invalid input string " + input);
        }

        for (int i = 0; i < parts.length; i++) {
            final String part = parts[i];
            if (INCLUDE_EVERYTHING_WILDCARD.equals(part)) {
                return new SignedPackages(true /* includeEverything */);
            }
            final SignedPackage signedPackage = parse(part);
            Slog.v(TAG, "Parsed signed package : " + signedPackage);
            signedPackages.add(signedPackage);
        }
        return new SignedPackages(signedPackages);
    }
}
