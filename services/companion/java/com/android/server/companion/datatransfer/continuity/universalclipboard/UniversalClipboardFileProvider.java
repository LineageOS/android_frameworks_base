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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.util.Slog;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** ContentProvider to serve files received via Universal Clipboard to other apps. */
public class UniversalClipboardFileProvider extends ContentProvider {
    private static final String TAG = UniversalClipboardFileProvider.class.getSimpleName();
    public static final String AUTHORITY =
            "com.android.server.companion.universalclipboard.fileprovider";
    public static final String CACHE_DIR_NAME = "universal_clipboard";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Nullable
    @Override
    public Cursor query(
            @NonNull Uri uri,
            @Nullable String[] projection,
            @Nullable String selection,
            @Nullable String[] selectionArgs,
            @Nullable String sortOrder) {
        return null;
    }

    private String[] getValidatedPathInfo(@NonNull Uri uri) throws IllegalArgumentException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || !AUTHORITY.equals(uri.getAuthority())) {
            throw new IllegalArgumentException("Invalid URI: " + uri);
        }
        if (uri.getPathSegments().size() != 2) {
            throw new IllegalArgumentException(
                    "URI must contain exactly two segments (userId and fileName): " + uri);
        }
        return new String[] {uri.getPathSegments().get(0), uri.getPathSegments().get(1)};
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode)
            throws FileNotFoundException {
        Slog.i(TAG, "Opening file for URI: " + uri);

        if (!"r".equals(mode)) {
            throw new SecurityException("Only read-only mode is supported");
        }

        int userId;
        String fileName;
        try {
            String[] pathInfo = getValidatedPathInfo(uri);
            userId = Integer.parseInt(pathInfo[0]);
            fileName = pathInfo[1];
        } catch (IllegalArgumentException e) {
            throw new FileNotFoundException("Invalid URI: " + uri);
        }

        File ceDir = Environment.getDataSystemCeDirectory(userId);
        File fileDir = new File(ceDir, CACHE_DIR_NAME);
        File file = new File(fileDir, fileName);

        try {
            if (!fileDir.getCanonicalFile().equals(file.getCanonicalFile().getParentFile())) {
                throw new SecurityException("Invalid file path");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("Failed to resolve file path");
        }

        if (!file.exists()) {
            throw new FileNotFoundException("File not found: " + file.getAbsolutePath());
        }

        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        String fileName;
        try {
            fileName = getValidatedPathInfo(uri)[1];
        } catch (IllegalArgumentException e) {
            return null;
        }

        int dot = fileName.lastIndexOf('.');
        if (dot >= 0) {
            String extension = fileName.substring(dot + 1);
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        }

        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(
            @NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(
            @NonNull Uri uri,
            @Nullable ContentValues values,
            @Nullable String selection,
            @Nullable String[] selectionArgs) {
        return 0;
    }
}
