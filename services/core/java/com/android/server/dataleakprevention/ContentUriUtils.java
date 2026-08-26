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

package com.android.server.dataleakprevention;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.io.File;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;

/** Utility class for content URIs in Data Leak Prevention. */
public final class ContentUriUtils {
    private static final String TAG = "ContentUriUtils";

    private static final String MEDIA_DOCUMENTS_PROVIDER_AUTHORITY =
            "com.android.providers.media.documents";
    private static final String DOWNLOADS_DOCUMENTS_PROVIDER_AUTHORITY =
            "com.android.providers.downloads.documents";

    private static final String PATH_DOCUMENT = "document";
    private static final String PATH_ROOT = "root";
    private static final String PATH_TREE = "tree";

    private static final String MEDIASTORE_DOWNLOAD_FILE_PREFIX = "msf:";
    private static final String MEDIASTORE_DOWNLOAD_DIR_PREFIX = "msd:";
    private static final String RAW_PREFIX = "raw:";

    public static final int DESTINATION_UNKNOWN = 0;
    public static final int DESTINATION_APP = 1;
    public static final int DESTINATION_SHARED_STORAGE = 2;
    public static final int DESTINATION_PORTABLE_STORAGE = 3;

    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"DESTINATION_"},
            value = {
                DESTINATION_UNKNOWN,
                DESTINATION_APP,
                DESTINATION_SHARED_STORAGE,
                DESTINATION_PORTABLE_STORAGE,
            })
    public @interface DestinationType {}

    private ContentUriUtils() {}

    /**
     * Resolves the owner package name of the given URI.
     *
     * <p>The owner package name is the package name of the app that created the URI. This method
     * only works for URIs that are backed by a {@link ContentProvider}.
     *
     * @param ownerUserContext the context of the user who is the owner of the URI
     * @param uri the URI to resolve the owner package name for
     * @return the owner package name, or null if the owner package name could not be resolved
     */
    public static @Nullable String resolveOwnerPackageName(Context ownerUserContext, Uri uri) {
        if (uri == null) return null;
        String authority = ContentProvider.getAuthorityWithoutUserId(uri.getAuthority());
        if (TextUtils.isEmpty(authority)) return null;

        if (MEDIA_DOCUMENTS_PROVIDER_AUTHORITY.equals(authority)
                || DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY.equals(authority)) {
            // For supported documents providers, use MediaStore.getMediaUri() to resolve the media
            // URI.
            Uri mediaUri = getMediaUri(ownerUserContext, uri);
            return resolveOwnerPackageNameFromMediaUri(ownerUserContext, mediaUri);
        } else if (DOWNLOADS_DOCUMENTS_PROVIDER_AUTHORITY.equals(authority)) {
            // For download documents provider URIs, parse the document id.
            try {
                String docId = DocumentsContract.getDocumentId(uri);
                Uri mediaUri = getDownloadsMediaUri(docId);
                if (mediaUri != null) {
                    return resolveOwnerPackageNameFromMediaUri(ownerUserContext, mediaUri);
                }
                String filePath = getRawFilePath(docId);
                if (filePath != null) {
                    return resolveOwnerPackageNameFromFilePath(ownerUserContext, filePath);
                }
            } catch (Exception e) {
                // ignore
                Slog.e(TAG, "Failed to resolve media URI for " + uri, e);
            }
            return null;
        } else if (MediaStore.AUTHORITY.equals(authority)) {
            // uri is already a media URI.
            return resolveOwnerPackageNameFromMediaUri(ownerUserContext, uri);
        }

        ProviderInfo pi = null;
        final long token = Binder.clearCallingIdentity();
        try {
            pi = ownerUserContext.getPackageManager().resolveContentProvider(authority, 0);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to resolve content provider for " + uri, e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        if (pi == null) {
            Slog.e(TAG, "Failed to resolve content provider for " + uri);
            return null;
        }
        return pi.packageName;
    }

    /**
     * Resolves the destination type for a given URI based on its content provider authority and
     * storage volume properties.
     *
     * @param destinationContext the user-scoped context of the user owning the destination URI
     * @param destination the destination URI to inspect
     * @return one of {@link #DESTINATION_SHARED_STORAGE}, {@link #DESTINATION_PORTABLE_STORAGE}, or
     *     {@link #DESTINATION_APP}
     * @throws NullPointerException if {@code destinationContext} or {@code destination} is null
     * @throws IllegalArgumentException if the authority cannot be resolved from the destination URI
     */
    @DestinationType
    public static int resolveDestinationType(
            @NonNull Context destinationContext, @NonNull Uri destination) {
        Objects.requireNonNull(destinationContext, "destinationContext must not be null");
        Objects.requireNonNull(destination, "destination URI must not be null");
        String authority = ContentProvider.getAuthorityWithoutUserId(destination.getAuthority());
        if (TextUtils.isEmpty(authority)) {
            throw new IllegalArgumentException(
                    "Failed to resolve authority from destination URI: " + destination);
        }

        // For DownloadsProvider ("com.android.providers.downloads.documents"), inspect the
        // underlying document / file or MediaStore download to determine whether it is on
        // shared storage or portable storage.
        if (DOWNLOADS_DOCUMENTS_PROVIDER_AUTHORITY.equals(authority)) {
            return resolveDownloadsDestinationType(destinationContext, destination);
        }

        // For MediaDocumentsProvider ("com.android.providers.media.documents"), resolve the
        // corresponding MediaStore URI to determine whether it is on shared storage or portable
        // storage.
        if (MEDIA_DOCUMENTS_PROVIDER_AUTHORITY.equals(authority)) {
            return resolveMediaDocumentsDestinationType(destinationContext, destination);
        }

        // For ExternalStorageProvider ("com.android.externalstorage.documents"), inspect the
        // root/volume ID to determine if it represents shared/emulated storage vs portable storage.
        if (DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY.equals(authority)) {
            final String rootId = extractExternalStorageRootId(destination);
            // In ExternalStorageProvider#updateVolumesLocked(), ExternalStorageProvider only
            // registers roots for:
            // * DocumentsContract#EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID} ("primary"), which
            // represents the device's primary emulated external storage.
            // * Volume UUIDs (from {@link android.os.storage.VolumeInfo#getFsUuid()}), which
            // represent public, stub, or unmountable removable storage volumes (e.g. SD cards, USB
            // OTG drives).
            // Legacy roots like {@code "home"} are no longer exposed.
            // So a simple root ID string comparison is sufficient.
            return DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID.equals(rootId)
                    ? DESTINATION_SHARED_STORAGE
                    : DESTINATION_PORTABLE_STORAGE;
        }

        // For MediaStore ("media" authority), inspect the underlying StorageVolume to check if
        // the target media file resides on a portable volume (e.g. OTG USB drive) vs. shared
        // storage.
        if (MediaStore.AUTHORITY.equals(authority)) {
            return resolveMediaStoreDestinationType(destinationContext, destination);
        }

        // Any other authority (app content providers, contacts, third-party apps, etc.) is treated
        // as an app destination.
        return DESTINATION_APP;
    }

    @Nullable
    private static Uri getMediaUri(@NonNull Context context, @NonNull Uri uri) {
        final long token = Binder.clearCallingIdentity();
        try {
            Uri strippedUri = stripQueryAndFragment(uri);
            return MediaStore.getMediaUri(context, strippedUri);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to resolve media URI for " + uri, e);
            return null;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @Nullable
    private static Uri getDownloadsMediaUri(@Nullable String docId) {
        if (isMediaStoreDownloadDocumentId(docId)) {
            int colonIndex = docId.indexOf(':');
            if (colonIndex != -1) {
                long mediaStoreId = Long.parseLong(docId.substring(colonIndex + 1));
                return MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, mediaStoreId);
            }
        }
        return null;
    }

    @Nullable
    private static String getRawFilePath(@Nullable String docId) {
        if (isRawDocumentId(docId)) {
            return docId.substring(RAW_PREFIX.length());
        }
        return null;
    }

    @NonNull
    private static Uri stripQueryAndFragment(@NonNull Uri uri) {
        return uri.buildUpon().clearQuery().fragment(null).build();
    }

    @NonNull
    private static String getCanonicalPath(@NonNull String filePath) {
        try {
            return new File(filePath).getCanonicalPath();
        } catch (Exception e) {
            return filePath;
        }
    }

    @NonNull
    private static StorageManager getStorageManager(@NonNull Context context) {
        StorageManager storageManager = context.getSystemService(StorageManager.class);
        if (storageManager == null) {
            throw new IllegalStateException("Failed to get StorageManager");
        }
        return storageManager;
    }

    private static @Nullable String resolveOwnerPackageNameFromMediaUri(
            @NonNull Context context, @Nullable Uri mediaUri) {
        if (mediaUri == null) {
            return null;
        }
        return queryOwnerPackageName(context, stripQueryAndFragment(mediaUri), null, null);
    }

    private static @Nullable String resolveOwnerPackageNameFromFilePath(
            @NonNull Context context, @Nullable String filePath) {
        if (TextUtils.isEmpty(filePath)) {
            return null;
        }
        String canonicalPath = getCanonicalPath(filePath);
        return queryOwnerPackageName(
                context,
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                MediaStore.MediaColumns.DATA + "=?",
                new String[] {canonicalPath});
    }

    private static @Nullable String queryOwnerPackageName(
            @NonNull Context context,
            @NonNull Uri uri,
            @Nullable String selection,
            @Nullable String[] selectionArgs) {
        final long token = Binder.clearCallingIdentity();
        try (Cursor cursor =
                context.getContentResolver()
                        .query(
                                uri,
                                new String[] {MediaStore.MediaColumns.OWNER_PACKAGE_NAME},
                                selection,
                                selectionArgs,
                                null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String ownerPackageName = cursor.getString(0);
                if (!TextUtils.isEmpty(ownerPackageName)) {
                    return ownerPackageName;
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query media store for " + uri, e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return null;
    }

    @DestinationType
    private static int resolveDownloadsDestinationType(
            @NonNull Context context, @NonNull Uri destination) {
        try {
            String docId = DocumentsContract.getDocumentId(destination);
            Uri mediaUri = getDownloadsMediaUri(docId);
            if (mediaUri != null) {
                return resolveMediaStoreDestinationType(context, mediaUri);
            }
            String filePath = getRawFilePath(docId);
            if (filePath != null) {
                return resolveFilePathDestinationType(context, filePath);
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to resolve destination type for " + destination, e);
        }
        return DESTINATION_UNKNOWN;
    }

    @DestinationType
    private static int resolveMediaDocumentsDestinationType(
            @NonNull Context context, @NonNull Uri destination) {
        Uri mediaUri = getMediaUri(context, destination);
        if (mediaUri != null) {
            return resolveMediaStoreDestinationType(context, mediaUri);
        }
        return DESTINATION_UNKNOWN;
    }

    @DestinationType
    private static int resolveFilePathDestinationType(
            @NonNull Context context, @Nullable String filePath) {
        if (TextUtils.isEmpty(filePath)) {
            return DESTINATION_UNKNOWN;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            StorageManager storageManager = getStorageManager(context);
            String canonicalPath = getCanonicalPath(filePath);
            StorageVolume storageVolume = storageManager.getStorageVolume(new File(canonicalPath));
            return resolveStorageVolumeDestinationType(storageManager, storageVolume);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Resolves whether a MediaStore URI ("content://media/...") points to shared storage or a
     * portable storage volume (such as an OTG USB flash drive).
     *
     * @param context the user-scoped context of the URI owner
     * @param destination the MediaStore URI
     * @return {@link #DESTINATION_PORTABLE_STORAGE} if the file is on a portable volume, or {@link
     *     #DESTINATION_SHARED_STORAGE} if it is on shared storage. null if it could not be
     *     resolved.
     */
    @DestinationType
    private static int resolveMediaStoreDestinationType(
            @NonNull Context context, @NonNull Uri destination) {
        final long token = Binder.clearCallingIdentity();
        try {
            StorageManager storageManager = getStorageManager(context);
            Uri queryUri = stripQueryAndFragment(destination);
            // When Uri is pointing at a synthetic volume, getStorageVolume() will query and
            // resolve the actual volume name
            StorageVolume storageVolume = storageManager.getStorageVolume(queryUri);
            return resolveStorageVolumeDestinationType(storageManager, storageVolume);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @DestinationType
    private static int resolveStorageVolumeDestinationType(
            @NonNull StorageManager storageManager, @Nullable StorageVolume storageVolume) {
        if (storageVolume != null && isPortableStorageVolume(storageVolume)) {
            return DESTINATION_PORTABLE_STORAGE;
        }
        if (storageVolume != null
                && (storageVolume.isPrimary()
                        || storageVolume.isEmulated()
                        || storageVolume.equals(storageManager.getPrimaryStorageVolume()))) {
            return DESTINATION_SHARED_STORAGE;
        }
        return DESTINATION_UNKNOWN;
    }

    /** Checks whether a given {@link StorageVolume} represents a portable storage device. */
    @VisibleForTesting
    static boolean isPortableStorageVolume(@NonNull StorageVolume vol) {
        return !vol.isEmulated() && vol.isRemovable();
    }

    /**
     * Extracts the root/volume ID from an ExternalStorageProvider URI.
     *
     * <p>ExternalStorageProvider URIs can be formatted as:
     *
     * <ul>
     *   <li>Document URIs, including:
     *       <ul>
     *         <li>Standard document URIs (e.g. {@code
     *             content://com.android.externalstorage.documents/document/<documentId>}), where
     *             the document ID is the segment after {@code /document/} formatted as {@code
     *             <rootId>:<path>} (e.g. {@code primary:Download/file.pdf}).
     *         <li>Tree document URIs (e.g. {@code
     *             content://com.android.externalstorage.documents/tree/<treeDocumentId>/document/
     *             <documentId>}), where the document ID is the segment after {@code /document/}
     *             (e.g. {@code primary:Download/file.pdf}), and {@code <treeDocumentId>} is the
     *             tree root/folder ID after {@code /tree/} (e.g. {@code primary:Download}).
     *       </ul>
     *   <li>Tree URIs (e.g. {@code
     *       content://com.android.externalstorage.documents/tree/<treeDocumentId>}), where the tree
     *       document ID is the segment after {@code /tree/} formatted as {@code <rootId>:<path>}.
     *   <li>Root URIs (e.g. {@code content://com.android.externalstorage.documents/root/<rootId>}),
     *       where {@code <rootId>} is directly the root identifier (e.g. {@code primary}).
     * </ul>
     *
     * <p>In ExternalStorageProvider, document IDs and tree document IDs follow the format {@code
     * <rootId>:<path>}, where the root ID is the substring before the colon ({@code :}).
     *
     * @param destination the destination URI to extract the root ID from
     * @return the extracted root ID, or {@code null} if it could not be resolved
     */
    @Nullable
    private static String extractExternalStorageRootId(@NonNull Uri destination) {
        try {
            if (!DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY.equals(
                    ContentProvider.getAuthorityWithoutUserId(destination.getAuthority()))) {
                return null;
            }
            final List<String> paths = destination.getPathSegments();
            if (paths == null || paths.size() < 2) {
                return null;
            }
            if (PATH_ROOT.equals(paths.get(0))) {
                return paths.get(1);
            }
            String documentId = null;
            if (PATH_DOCUMENT.equals(paths.get(0))) {
                documentId = paths.get(1);
            } else if (PATH_TREE.equals(paths.get(0))) {
                if (paths.size() >= 4 && PATH_DOCUMENT.equals(paths.get(2))) {
                    documentId = paths.get(3);
                } else {
                    documentId = paths.get(1);
                }
            }
            if (documentId == null) {
                Slog.e(TAG, "Unsupported ExternalStorageProvider URI: " + destination);
                return null;
            }
            int colonIndex = documentId.indexOf(':');
            if (colonIndex == -1) {
                Slog.e(TAG, "Malformed document URI: " + destination);
                return null;
            }
            return documentId.substring(0, colonIndex);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to extract root ID for " + destination, e);
        }
        return null;
    }

    private static boolean isMediaStoreDownloadDocumentId(String docId) {
        return docId != null
                && (docId.startsWith(MEDIASTORE_DOWNLOAD_FILE_PREFIX)
                        || docId.startsWith(MEDIASTORE_DOWNLOAD_DIR_PREFIX));
    }

    private static boolean isRawDocumentId(String docId) {
        return docId != null && docId.startsWith(RAW_PREFIX);
    }
}
