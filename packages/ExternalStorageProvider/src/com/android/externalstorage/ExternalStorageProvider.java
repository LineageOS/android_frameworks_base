/*
 * Copyright (C) 2013 The Android Open Source Project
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

package com.android.externalstorage;


import static android.provider.Flags.enableDocumentsTrashApi;
import static android.provider.Flags.enableDocumentsproviderSearchByDocumentApi;
import static android.provider.Flags.enableFlagUnmountable;
import static android.provider.Flags.enableOnVolumeRecordChangedListener;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.usage.StorageStatsManager;
import android.content.AttributionSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.MatrixCursor.RowBuilder;
import android.icu.lang.UCharacter;
import android.icu.lang.UProperty;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.storage.DiskInfo;
import android.os.storage.StorageEventListener;
import android.os.storage.StorageManager;
import android.os.storage.VolumeInfo;
import android.os.storage.VolumeRecord;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Path;
import android.provider.DocumentsContract.Root;
import android.provider.MediaStore;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.DebugUtils;
import android.util.Log;
import android.util.Pair;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.content.FileSystemProvider;
import com.android.internal.content.storage.flags.Flags;
import com.android.internal.util.IndentingPrintWriter;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Presents content of the shared (a.k.a. "external") storage.
 * <p>
 * Starting with Android 11 (R), restricts access to the certain sections of the shared storage:
 * {@code Android/data/}, {@code Android/obb/} and {@code Android/sandbox/}, that will be hidden in
 * the DocumentsUI by default.
 * See <a href="https://developer.android.com/about/versions/11/privacy/storage">
 * Storage updates in Android 11</a>.
 * <p>
 * Documents ID format: {@code root:path/to/file}.
 */
public class ExternalStorageProvider extends FileSystemProvider {
    private static final String TAG = "ExternalStorage";

    private static final boolean DEBUG = false;

    public static final String AUTHORITY = DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY;

    private static final String EXTRA_URI = "uri";
    private static final String EXTRA_URI_PERMISSIONS = "uriPermissions";

    private static final Uri BASE_URI =
            new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(AUTHORITY).build();

    private static final String PRIMARY_EMULATED_STORAGE_PATH = "/storage/emulated/";

    private static final String STORAGE_PATH = "/storage/";

    private static final String[] DEFAULT_ROOT_PROJECTION = new String[] {
            Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_TITLE,
            Root.COLUMN_DOCUMENT_ID, Root.COLUMN_AVAILABLE_BYTES, Root.COLUMN_QUERY_ARGS
    };

    private static final String[] DEFAULT_DOCUMENT_PROJECTION = new String[] {
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE,
    };

    // Note: If you change this list, you may also need to change
    // packages/providers/MediaProvider/src/com/android/providers/media/util/FileUtils.java
    private static final List<String> DEFAULT_TOP_LEVEL_DIRECTORIES = Arrays.asList(
            Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_PODCASTS,
            Environment.DIRECTORY_RINGTONES,
            Environment.DIRECTORY_ALARMS,
            Environment.DIRECTORY_NOTIFICATIONS,
            Environment.DIRECTORY_PICTURES,
            Environment.DIRECTORY_MOVIES,
            Environment.DIRECTORY_DOWNLOADS,
            Environment.DIRECTORY_DCIM,
            Environment.DIRECTORY_DOCUMENTS,
            Environment.DIRECTORY_AUDIOBOOKS,
            Environment.DIRECTORY_RECORDINGS,
            Environment.DIR_ANDROID,
            DIRECTORY_TRASH_STORAGE);

    private static class RootInfo {
        public String rootId;
        public String volumeId;
        public UUID storageUuid;
        public int flags;
        public String title;
        public String docId;
        public File visiblePath;
        public File path;
        // TODO (b/157033915): Make getFreeBytes() faster
        public boolean reportAvailableBytes = false;
        public String volumeName;
    }

    private static final String ROOT_ID_PRIMARY_EMULATED = "primary";

    // TODO(b/522075975): Update this to the Root.FLAG_UNMOUNTABLE when the API has rolled out.
    private static final int FLAG_UNMOUNTABLE = 1 << 22;

    private static final String GET_DOCUMENT_URI_CALL = "get_document_uri";
    private static final String GET_MEDIA_URI_CALL = "get_media_uri";
    private static final String REVOKE_URI_PERMISSION_CALL = "revoke_uri_permission";
    private static final String EXTRA_OLD_PATH = "old_path";


    private StorageManager mStorageManager;
    private UserManager mUserManager;

    private final Object mRootsLock = new Object();

    @GuardedBy("mRootsLock")
    private ArrayMap<String, RootInfo> mRoots = new ArrayMap<>();

    @Override
    public boolean onCreate() {
        super.onCreate(DEFAULT_DOCUMENT_PROJECTION);

        mStorageManager = (StorageManager) getContext().getSystemService(Context.STORAGE_SERVICE);
        mUserManager = (UserManager) getContext().getSystemService(Context.USER_SERVICE);

        updateVolumes();

        if (enableOnVolumeRecordChangedListener()) {
            mStorageManager.registerListener(new StorageEventListener() {
                    @Override
                    public void onVolumeStateChanged(VolumeInfo vol, int oldState, int newState) {
                        updateVolumes();
                    }

                    // Update volumes when metadata such as volume nickname changes
                    @Override
                    public void onVolumeRecordChanged(VolumeRecord rec) {
                        updateVolumes();
                    }
                });
        } else {
            mStorageManager.registerListener(new StorageEventListener() {
                    @Override
                    public void onVolumeStateChanged(VolumeInfo vol, int oldState, int newState) {
                        updateVolumes();
                    }
                });
        }

        return true;
    }

    private void enforceShellRestrictions() {
        if (UserHandle.getCallingAppId() == android.os.Process.SHELL_UID
                && mUserManager.hasUserRestriction(UserManager.DISALLOW_USB_FILE_TRANSFER)) {
            throw new SecurityException(
                    "Shell user cannot access files for user " + UserHandle.myUserId());
        }
    }

    @Override
    protected int enforceReadPermissionInner(Uri uri,
            @NonNull AttributionSource attributionSource) throws SecurityException {
        enforceShellRestrictions();
        return super.enforceReadPermissionInner(uri, attributionSource);
    }

    @Override
    protected int enforceWritePermissionInner(Uri uri,
            @NonNull AttributionSource attributionSource) throws SecurityException {
        enforceShellRestrictions();
        return super.enforceWritePermissionInner(uri, attributionSource);
    }

    // Returns whether unmountable USB storage feature should be processed.
    private static boolean isUnmountableUsbFeatureEnabled() {
        return enableFlagUnmountable() || Flags.enableUnmountableUsb();
    }

    // TODO(b/522075975): Update this to the Root.FLAG_UNMOUNTABLE when the API has rolled out.
    private static int getUnmountableRootFlag() {
        if (Flags.enableUnmountableUsb()) {
            return FLAG_UNMOUNTABLE;
        } else if (enableFlagUnmountable()) {
            return Root.FLAG_UNMOUNTABLE;
        }
        return 0;
    }

    public void updateVolumes() {
        synchronized (mRootsLock) {
            updateVolumesLocked();
        }
    }

    @GuardedBy("mRootsLock")
    private void updateVolumesLocked() {
        mRoots.clear();

        final int userId = UserHandle.myUserId();
        final List<VolumeInfo> volumes = mStorageManager.getVolumes();
        for (VolumeInfo volume : volumes) {
            if (!volume.isMountedReadable() || volume.getMountUserId() != userId) {
                // Only process unmountable volumes if either the non-API flag or API
                // flag is enabled and the volume corresponds to removable storage
                // for the current user.
                if (isUnmountableUsbFeatureEnabled()
                        && (volume.state == VolumeInfo.STATE_UNMOUNTABLE)
                        && (volume.getMountUserId() == userId)) {
                    final DiskInfo disk = volume.getDisk();
                    final boolean isUsbOrSd = disk != null && (disk.isUsb() || disk.isSd());

                    // Ignore unmountable roots that do not correspond to removable storage
                    if (isUsbOrSd) {
                        final String rootId = volume.getFsUuid();
                        if (TextUtils.isEmpty(rootId) || mRoots.containsKey(rootId)) {
                            continue;
                        }

                        final RootInfo root = new RootInfo();
                        root.rootId = rootId;
                        root.volumeId = volume.id;
                        root.volumeName = rootId;

                        // It is unlikely that a volume would have a null description however guard
                        // with placeholder string to be safe.
                        final String title = mStorageManager.getBestVolumeDescription(volume);
                        root.title =
                                (title != null)
                                        ? title
                                        : getContext().getString(R.string.root_unmountable);

                        root.storageUuid = null;
                        root.flags = getUnmountableRootFlag() | Root.FLAG_HAS_SETTINGS;

                        if (disk.isSd()) {
                            root.flags |= Root.FLAG_REMOVABLE_SD;
                        } else if (disk.isUsb()) {
                            root.flags |= Root.FLAG_REMOVABLE_USB;
                        }

                        root.path = volume.getInternalPathForUser(userId);

                        // Unmountable roots do not have a valid root.path. Therefore this doc ID is
                        // fake. It is constructed using the same convention as in
                        // getDocIdForFileMaybeCreate.
                        root.docId = rootId + ":";
                        mRoots.put(rootId, root);
                    }
                }
                continue;
            }
            final String rootId;
            final String title;
            final UUID storageUuid;
            final String volumeName;
            if (volume.getType() == VolumeInfo.TYPE_EMULATED) {
                // We currently only support a single emulated volume per user mounted at
                // a time, and it's always considered the primary
                if (DEBUG) Log.d(TAG, "Found primary volume: " + volume);
                rootId = ROOT_ID_PRIMARY_EMULATED;
                volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY;

                if (volume.isPrimaryEmulatedForUser(userId)) {
                    // This is basically the user's primary device storage.
                    // Use device name for the volume since this is likely same thing
                    // the user sees when they mount their phone on another device.
                    String deviceName = Settings.Global.getString(
                            getContext().getContentResolver(), Settings.Global.DEVICE_NAME);

                    // Device name should always be set. In case it isn't, though,
                    // fall back to a localized "Internal Storage" string.
                    title = !TextUtils.isEmpty(deviceName)
                            ? deviceName
                            : getContext().getString(R.string.root_internal_storage);
                    storageUuid = StorageManager.UUID_DEFAULT;
                } else {
                    // This should cover all other storage devices, like an SD card
                    // or USB OTG drive plugged in. Using getBestVolumeDescription()
                    // will give us a nice string like "Samsung SD card" or "SanDisk USB drive"
                    final VolumeInfo privateVol = mStorageManager.findPrivateForEmulated(volume);
                    title = mStorageManager.getBestVolumeDescription(privateVol);
                    storageUuid = StorageManager.convert(privateVol.fsUuid);
                }
            } else if (volume.getType() == VolumeInfo.TYPE_PUBLIC
                    || volume.getType() == VolumeInfo.TYPE_STUB) {
                rootId = volume.getFsUuid();
                volumeName = volume.getFsUuid();
                title = mStorageManager.getBestVolumeDescription(volume);
                storageUuid = null;
            } else {
                // Unsupported volume; ignore
                continue;
            }

            if (TextUtils.isEmpty(rootId)) {
                Log.d(TAG, "Missing UUID for " + volume.getId() + "; skipping");
                continue;
            }
            if (mRoots.containsKey(rootId)) {
                Log.w(TAG, "Duplicate UUID " + rootId + " for " + volume.getId() + "; skipping");
                continue;
            }

            final RootInfo root = new RootInfo();
            mRoots.put(rootId, root);

            root.rootId = rootId;
            root.volumeId = volume.id;
            root.volumeName = volumeName;
            root.storageUuid = storageUuid;
            root.flags = Root.FLAG_LOCAL_ONLY
                    | Root.FLAG_SUPPORTS_SEARCH
                    | Root.FLAG_SUPPORTS_IS_CHILD;

            final DiskInfo disk = volume.getDisk();
            if (DEBUG) Log.d(TAG, "Disk for root " + rootId + " is " + disk);
            if (disk != null && disk.isSd()) {
                root.flags |= Root.FLAG_REMOVABLE_SD;
            } else if (disk != null && disk.isUsb()) {
                root.flags |= Root.FLAG_REMOVABLE_USB;
            }

            if (volume.getType() != VolumeInfo.TYPE_EMULATED
                    && volume.getType() != VolumeInfo.TYPE_STUB) {
                root.flags |= Root.FLAG_SUPPORTS_EJECT;
            }

            if (volume.isPrimary()) {
                root.flags |= Root.FLAG_ADVANCED;
            }
            // Dunno when this would NOT be the case, but never hurts to be correct.
            if (volume.isMountedWritable()) {
                root.flags |= Root.FLAG_SUPPORTS_CREATE;
            }
            root.title = title;
            if (volume.getType() == VolumeInfo.TYPE_PUBLIC) {
                root.flags |= Root.FLAG_HAS_SETTINGS;
            }
            if (volume.isVisibleForUser(userId)) {
                root.visiblePath = volume.getPathForUser(userId);

                // Enable trash support only for volumes visible to the user.
                if (enableDocumentsTrashApi()) {
                    root.flags |= Root.FLAG_SUPPORTS_QUERY_TRASH;
                }
            } else {
                root.visiblePath = null;
            }
            root.path = volume.getInternalPathForUser(userId);
            try {
                root.docId = getDocIdForFile(root.path);
            } catch (FileNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }

        Log.d(TAG, "After updating volumes, found " + mRoots.size() + " active roots");

        // Note this affects content://com.android.externalstorage.documents/root/39BD-07C5
        // as well as content://com.android.externalstorage.documents/document/*/children,
        // so just notify on content://com.android.externalstorage.documents/.
        getContext().getContentResolver().notifyChange(BASE_URI, null, false);
    }

    private static String[] resolveRootProjection(String[] projection) {
        return projection != null ? projection : DEFAULT_ROOT_PROJECTION;
    }

    /**
     * Mark {@code Android/data/}, {@code Android/obb/}, {@code Android/sandbox/}, and
     * {@code .trash-storage/} on the integrated shared ("external") storage along with all their
     * content and subdirectories as hidden.
     */
    @Override
    protected boolean shouldHideDocument(@NonNull String documentId) {
        // Don't need to hide anything on USB drives.
        if (isOnRemovableUsbStorage(documentId)) {
            return false;
        }

        try {
            final RootInfo root = getRootFromDocId(documentId);
            final String canonicalPath = getPathFromDocId(documentId);
            return isRestrictedPath(root.rootId, canonicalPath);
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * Based on the given root id and path, we restrict path access if file is Android/data,
     * Android/obb, Android/sandbox, .trash-storage, or one of their subdirectories.
     *
     * @param canonicalPath of the file
     * @return true if path is restricted
     */
    private boolean isRestrictedPath(String rootId, String canonicalPath) {
        if (rootId == null || canonicalPath == null) {
            return true;
        }

        if (Flags.espPerformanceOptimizations()) {
            final String normalizedPath =
                    normalizeAndFilterDefaultIgnorableCodepoints(canonicalPath);
            return isRestrictedPathFast(normalizedPath);
        }

        final String rootPath;
        if (rootId.equalsIgnoreCase(ROOT_ID_PRIMARY_EMULATED)) {
            // Creates "/storage/emulated/<user-id>"
            rootPath = PRIMARY_EMULATED_STORAGE_PATH + UserHandle.myUserId();
        } else {
            // Creates "/storage/<volume-uuid>"
            rootPath = STORAGE_PATH + rootId;
        }
        List<java.nio.file.Path> restrictedPathList = Arrays.asList(
                Paths.get(rootPath, "Android", "data"),
                Paths.get(rootPath, "Android", "obb"),
                Paths.get(rootPath, "Android", "sandbox"),
                Paths.get(rootPath, DIRECTORY_TRASH_STORAGE));
        // We need to identify restricted parent paths which actually exist on the device
        List<java.nio.file.Path> validRestrictedPathsToCheck = restrictedPathList.stream().filter(
                Files::exists).collect(Collectors.toList());

        boolean isRestricted = false;
        java.nio.file.Path filePathToCheck = Paths.get(rootPath, canonicalPath);
        try {
            while (filePathToCheck != null) {
                for (java.nio.file.Path restrictedPath : validRestrictedPathsToCheck) {
                    if (Files.isSameFile(restrictedPath, filePathToCheck)) {
                        isRestricted = true;
                        Log.v(TAG, "Restricting access for path: " + filePathToCheck);
                        break;
                    }
                }
                if (isRestricted) {
                    break;
                }

                filePathToCheck = filePathToCheck.getParent();
            }
        } catch (Exception e) {
            Log.w(TAG, "Error in checking file equality check.", e);
            isRestricted = true;
        }

        return isRestricted;
    }

    /**
     * Checks if the given normalized path is restricted under scoped storage policies.
     *
     * <p>Enforces restrictions on Android/data, Android/obb, Android/sandbox, and .trash-storage
     * using fast string-based matching.
     *
     * @param normalizedPath the canonicalized and normalized path to check
     * @return true if the path is restricted
     */
    private boolean isRestrictedPathFast(String normalizedPath) {
        return matchesRestrictedPathCaseInsensitive(normalizedPath, "Android/data")
                || matchesRestrictedPathCaseInsensitive(normalizedPath, "Android/obb")
                || matchesRestrictedPathCaseInsensitive(normalizedPath, "Android/sandbox")
                || matchesRestrictedPathCaseInsensitive(normalizedPath, DIRECTORY_TRASH_STORAGE);
    }

    /**
     * Checks if the given path matches a restricted path prefix.
     *
     * <p>Matches either the restricted path exactly or as a parent directory of the given path.
     * Performs case-insensitive matching to ensure consistency with the underlying filesystem.
     *
     * @param path the normalized path to check
     * @param restrictedPath the prefix path to match against (e.g., "Android/data")
     * @return true if the path matches the restricted prefix
     */
    private boolean matchesRestrictedPathCaseInsensitive(String path, String restrictedPath) {
        // Case-insensitive check because some volumes might be case-insensitive
        final String lowerPath = path.toLowerCase(Locale.ROOT);
        final String lowerRestrictedPath = restrictedPath.toLowerCase(Locale.ROOT);
        return lowerPath.equals(lowerRestrictedPath)
                || lowerPath.startsWith(lowerRestrictedPath + "/");
    }

    /**
     * Check that the directory is the root of storage or blocked file from tree.
     * <p>
     * Note, that this is different from hidden documents: blocked documents <b>WILL</b> appear
     * the UI, but the user <b>WILL NOT</b> be able to select them.
     *
     * @param documentId the docId of the directory to be checked
     * @return true, should be blocked from tree. Otherwise, false.
     *
     * @see Document#FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE
     */
    @Override
    protected boolean shouldBlockDirectoryFromTree(@NonNull String documentId)
            throws FileNotFoundException {
        final File dir = getFileForDocId(documentId, false);
        // The file is null or it is not a directory
        if (dir == null || !dir.isDirectory()) {
            return false;
        }

        // Allow all directories on USB, including the root.
        if (isOnRemovableUsbStorage(documentId)) {
            return false;
        }

        // Get canonical(!) path. Note that this path will have neither leading nor training "/".
        // This the root's path will be just an empty string.
        final String path = getPathFromDocId(documentId);

        final String normalizedPath = normalizeAndFilterDefaultIgnorableCodepoints(path);
        // Block the root of the storage
        if (normalizedPath.isEmpty()) {
            return true;
        }

        // Block /Download/, /Android/, and /.trash-storage/ folders from the tree.
        if (equalIgnoringCase(normalizedPath, Environment.DIRECTORY_DOWNLOADS)
                || equalIgnoringCase(normalizedPath, Environment.DIRECTORY_ANDROID)
                || equalIgnoringCase(normalizedPath, DIRECTORY_TRASH_STORAGE)) {
            return true;
        }

        // This shouldn't really make a difference, but just in case - let's block hidden
        // directories as well.
        if (shouldHideDocument(documentId)) {
            return true;
        }

        return false;
    }

    private boolean isOnRemovableUsbStorage(@NonNull String documentId) {
        final RootInfo rootInfo;
        try {
            rootInfo = getRootFromDocId(documentId);
        } catch (FileNotFoundException e) {
            Log.e(TAG, "Failed to determine rootInfo for docId\"" + documentId + '"');
            return false;
        }

        return (rootInfo.flags & Root.FLAG_REMOVABLE_USB) != 0;
    }

    @NonNull
    @Override
    protected String getDocIdForFile(@NonNull File file) throws FileNotFoundException {
        return getDocIdForFileMaybeCreate(file, false);
    }

    @NonNull
    private String getDocIdForFileMaybeCreate(@NonNull File file, boolean createNewDir)
            throws FileNotFoundException {
        String path = file.getAbsolutePath();
        final Pair<RootInfo, String> rootAndPath = getRootAndRelativePath(path);
        final RootInfo root = rootAndPath.first;
        final String relativePathFromRoot = rootAndPath.second;

        if (!file.exists() && createNewDir) {
            Log.i(TAG, "Creating new directory " + file);
            if (!file.mkdir()) {
                Log.e(TAG, "Could not create directory " + file);
            }
        }

        return root.rootId + ':' + relativePathFromRoot;
    }

    /**
     * @return a pair of the root and the relative path of the file from the root.
     */
    private Pair<RootInfo, String> getRootAndRelativePath(@NonNull String path)
            throws FileNotFoundException {
        // Find the most-specific root path
        boolean visiblePath = false;
        RootInfo mostSpecificRoot = getMostSpecificRootForPath(path, false);

        if (mostSpecificRoot == null) {
            // Try visible path if no internal path matches. MediaStore uses visible paths.
            visiblePath = true;
            mostSpecificRoot = getMostSpecificRootForPath(path, true);
        }

        if (mostSpecificRoot == null) {
            throw new FileNotFoundException("Failed to find root that contains " + path);
        }

        // Start at first char of path under root
        final String rootPath = visiblePath
                ? mostSpecificRoot.visiblePath.getAbsolutePath()
                : mostSpecificRoot.path.getAbsolutePath();

        String relativePath;
        if (rootPath.equals(path)) {
            relativePath = "";
        } else if (rootPath.endsWith("/")) {
            relativePath = path.substring(rootPath.length());
        } else {
            relativePath = path.substring(rootPath.length() + 1);
        }
        return Pair.create(mostSpecificRoot, relativePath);
    }

    private RootInfo getMostSpecificRootForPath(String path, boolean visible) {
        // Find the most-specific root path
        RootInfo mostSpecificRoot = null;
        String mostSpecificPath = null;
        synchronized (mRootsLock) {
            for (int i = 0; i < mRoots.size(); i++) {
                final RootInfo root = mRoots.valueAt(i);
                final File rootFile = visible ? root.visiblePath : root.path;
                if (rootFile != null) {
                    final String rootPath = rootFile.getAbsolutePath();
                    if (path.startsWith(rootPath) && (mostSpecificPath == null
                            || rootPath.length() > mostSpecificPath.length())) {
                        mostSpecificRoot = root;
                        mostSpecificPath = rootPath;
                    }
                }
            }
        }

        return mostSpecificRoot;
    }

    @Override
    protected File getFileForDocId(String docId, boolean visible) throws FileNotFoundException {
        return getFileForDocId(docId, visible, true);
    }

    private File getFileForDocId(String docId, boolean visible, boolean mustExist)
            throws FileNotFoundException {
        RootInfo root = getRootFromDocId(docId);
        return buildFile(root, docId, mustExist);
    }

    private Pair<RootInfo, File> resolveDocId(String docId) throws FileNotFoundException {
        RootInfo root = getRootFromDocId(docId);
        return Pair.create(root, buildFile(root, docId, /* mustExist */ true));
    }

    @VisibleForTesting
    static String getPathFromDocId(String docId) {
        final int splitIndex = docId.indexOf(':', 1);
        final String docIdPath = docId.substring(splitIndex + 1);

        // Canonicalize path and strip the leading "/"
        final String path;
        try {
            path = new File(docIdPath).getCanonicalPath().substring(1);
        } catch (IOException e) {
            Log.w(TAG, "Could not canonicalize \"" + docIdPath + '"');
            return "";
        }

        // Remove the trailing "/" as well.
        if (!path.isEmpty() && path.charAt(path.length() - 1) == '/') {
            return path.substring(0, path.length() - 1);
        } else {
            return path;
        }
    }

    private RootInfo getRootFromDocId(String docId) throws FileNotFoundException {
        final int splitIndex = docId.indexOf(':', 1);
        final String tag = docId.substring(0, splitIndex);

        RootInfo root;
        synchronized (mRootsLock) {
            root = mRoots.get(tag);
        }
        if (root == null) {
            throw new FileNotFoundException("No root for " + tag);
        }

        return root;
    }

    private File buildFile(RootInfo root, String docId, boolean mustExist)
            throws FileNotFoundException {
        final int splitIndex = docId.indexOf(':', 1);
        final String path = docId.substring(splitIndex + 1);

        File target = root.visiblePath != null ? root.visiblePath : root.path;
        if (target == null) {
            return null;
        }
        if (!target.exists()) {
            target.mkdirs();
        }
        try {
            target = new File(target, path).getCanonicalFile();
        } catch (IOException e) {
            throw new FileNotFoundException("Failed to canonicalize path " + path);
        }

        if (mustExist && !target.exists()) {
            throw new FileNotFoundException("Missing file for " + docId + " at " + target);
        }
        return target;
    }

    @Override
    protected Uri buildNotificationUri(String docId) {
        return DocumentsContract.buildChildDocumentsUri(AUTHORITY, docId);
    }

    @Nullable
    @Override
    protected Uri buildTrashNotificationUri(@NonNull String docId) {
        if (!enableDocumentsTrashApi()) {
            return null;
        }

        try {
            RootInfo root = getRootFromDocId(docId);
            return DocumentsContract.buildTrashDocumentsUri(AUTHORITY, root.rootId);
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    protected void onDocIdChanged(String docId) {
        try {
            // Touch the visible path to ensure that any sdcardfs caches have
            // been updated to reflect underlying changes on disk.
            final File visiblePath = getFileForDocId(docId, true, false);
            if (visiblePath != null) {
                Os.access(visiblePath.getAbsolutePath(), OsConstants.F_OK);
            }
        } catch (FileNotFoundException | ErrnoException ignored) {
        }
    }

    @Override
    protected void onDocIdDeleted(String docId, boolean shouldRevokeUriPermission) {
        if (!shouldRevokeUriPermission) {
            return;
        }
        Uri uri = DocumentsContract.buildDocumentUri(AUTHORITY, docId);
        getContext().revokeUriPermission(uri, ~0);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Note: Unmountable roots are surfaced here so they can be identified by DocumentsUI. Since
     * DocumentsUI is the only application with permission to call {@code queryRoots} on this
     * provider, and it is responsible for filtering these roots from system pickers and
     * intercepting all user interactions (navigation, search, etc.), we can guarantee that
     * subsequent document-level operations for these roots will never be triggered.
     */
    @Override
    public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        final MatrixCursor result = new MatrixCursor(resolveRootProjection(projection));
        synchronized (mRootsLock) {
            for (RootInfo root : mRoots.values()) {
                final RowBuilder row = result.newRow();
                row.add(Root.COLUMN_ROOT_ID, root.rootId);
                row.add(Root.COLUMN_FLAGS, root.flags);
                row.add(Root.COLUMN_TITLE, root.title);
                row.add(Root.COLUMN_DOCUMENT_ID, root.docId);
                row.add(Root.COLUMN_QUERY_ARGS, SUPPORTED_QUERY_ARGS);

                long availableBytes = -1;
                if (root.reportAvailableBytes) {
                    if (root.storageUuid != null) {
                        try {
                            availableBytes = getContext()
                                    .getSystemService(StorageStatsManager.class)
                                    .getFreeBytes(root.storageUuid);
                        } catch (IOException e) {
                            Log.w(TAG, e);
                        }
                    } else {
                        availableBytes = root.path.getUsableSpace();
                    }
                }
                row.add(Root.COLUMN_AVAILABLE_BYTES, availableBytes);
            }
        }
        return result;
    }

    @Override
    protected boolean isTrashSupported(@NonNull File file) {
        if (!enableDocumentsTrashApi()) {
            return false;
        }

        try {
            String documentId = getDocIdForFile(file);
            // Trash not supported on USB devices.
            if (isOnRemovableUsbStorage(documentId)) {
                return false;
            }

            final RootInfo root = getRootFromDocId(documentId);
            // If the root doesn't support query trash then trash is not supported.
            if ((root.flags & Root.FLAG_SUPPORTS_QUERY_TRASH) == 0) {
                return false;
            }

            // Top level default directories cannot be trashed.
            if (isTopLevelDefaultDir(file)) {
                return false;
            }

            // Trash operation not supported for the files present in trash location.
            if (isFileExistInTrashLocation(root, file)) {
                return false;
            }

            final String canonicalPath = getPathFromDocId(documentId);
            return !isRestrictedPath(root.rootId, canonicalPath);
        } catch (Exception e) {
            Log.e(TAG, "Failed to determine isTrashSupported for file " + file, e);
            return false;
        }
    }

    /** Conditionally support subtree search if the API flag is enabled. */
    @Override
    protected boolean isSubtreeSearchSupported() {
        return enableDocumentsproviderSearchByDocumentApi();
    }

    @Override
    protected String getRelativePathFromRoot(@NonNull String path)
            throws FileNotFoundException {
        final Pair<RootInfo, String> rootAndPath = getRootAndRelativePath(path);
        return rootAndPath.second;
    }

    @Nullable
    @Override
    public Cursor queryTrashDocuments(@NonNull String rootId, @Nullable String[] projection,
            @Nullable Bundle queryArgs, @Nullable CancellationSignal signal)
            throws FileNotFoundException {
        if (!mRoots.containsKey(rootId)) {
            return null;
        }

        RootInfo rootInfo = mRoots.get(rootId);
        if (rootInfo == null || rootInfo.visiblePath == null || rootInfo.volumeName == null) {
            return null;
        }

        File trashDir = new File(rootInfo.visiblePath, DIRECTORY_TRASH_STORAGE);
        return queryTrashDocuments(trashDir, rootInfo.volumeName, projection);
    }

    @Override
    public Path findDocumentPath(@Nullable String parentDocId, String childDocId)
            throws FileNotFoundException {
        final Pair<RootInfo, File> resolvedDocId = resolveDocId(childDocId);
        final RootInfo root = resolvedDocId.first;
        File child = resolvedDocId.second;

        final File rootFile = root.visiblePath != null ? root.visiblePath
                : root.path;
        final File parent = TextUtils.isEmpty(parentDocId)
                ? rootFile
                : getFileForDocId(parentDocId);

        return new Path(parentDocId == null ? root.rootId : null, findDocumentPath(parent, child));
    }

    private Uri getDocumentUri(String path, List<UriPermission> accessUriPermissions)
            throws FileNotFoundException {
        File doc = new File(path);

        final String docId = getDocIdForFile(doc);

        UriPermission docUriPermission = null;
        UriPermission treeUriPermission = null;
        for (UriPermission uriPermission : accessUriPermissions) {
            final Uri uri = uriPermission.getUri();
            if (AUTHORITY.equals(uri.getAuthority())) {
                boolean matchesRequestedDoc = false;
                if (DocumentsContract.isTreeUri(uri)) {
                    final String parentDocId = DocumentsContract.getTreeDocumentId(uri);
                    if (isChildDocument(parentDocId, docId)) {
                        treeUriPermission = uriPermission;
                        matchesRequestedDoc = true;
                    }
                } else {
                    final String candidateDocId = DocumentsContract.getDocumentId(uri);
                    if (Objects.equals(docId, candidateDocId)) {
                        docUriPermission = uriPermission;
                        matchesRequestedDoc = true;
                    }
                }

                if (matchesRequestedDoc && allowsBothReadAndWrite(uriPermission)) {
                    // This URI permission provides everything an app can get, no need to
                    // further check any other granted URI.
                    break;
                }
            }
        }

        // Full permission URI first.
        if (allowsBothReadAndWrite(treeUriPermission)) {
            return DocumentsContract.buildDocumentUriUsingTree(treeUriPermission.getUri(), docId);
        }

        if (allowsBothReadAndWrite(docUriPermission)) {
            return docUriPermission.getUri();
        }

        // Then partial permission URI.
        if (treeUriPermission != null) {
            return DocumentsContract.buildDocumentUriUsingTree(treeUriPermission.getUri(), docId);
        }

        if (docUriPermission != null) {
            return docUriPermission.getUri();
        }

        // No persisted permissions matched, fall back to single-document URI.
        return DocumentsContract.buildDocumentUri(AUTHORITY, docId);
    }

    private static boolean allowsBothReadAndWrite(UriPermission permission) {
        return permission != null
                && permission.isReadPermission()
                && permission.isWritePermission();
    }

    @Override
    public Cursor querySearchDocuments(String rootId, String[] projection, Bundle queryArgs)
            throws FileNotFoundException {
        final File parent;

        synchronized (mRootsLock) {
            RootInfo root = mRoots.get(rootId);
            parent = root.visiblePath != null ? root.visiblePath
                : root.path;
        }

        return querySearchDocuments(parent, projection, Collections.emptySet(), queryArgs);
    }

    @Override
    public Cursor querySearchDocuments(
            String parentDocumentId,
            String[] projection,
            Bundle queryArgs,
            CancellationSignal signal)
            throws FileNotFoundException {
        final File parent = getFileForDocId(parentDocumentId);
        return querySearchDocuments(parent, projection, Collections.emptySet(), queryArgs);
    }

    @Override
    public void ejectRoot(String rootId) {
        final long token = Binder.clearCallingIdentity();
        RootInfo root = mRoots.get(rootId);
        if (root != null) {
            try {
                mStorageManager.unmount(root.volumeId);
            } catch (RuntimeException e) {
                throw new IllegalStateException(e);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
    }

    /**
     * Print the state into the given stream.
     * Gets invoked when you run:
     * <pre>
     * adb shell dumpsys activity provider com.android.externalstorage/.ExternalStorageProvider
     * </pre>
     */
    @Override
    public void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        final IndentingPrintWriter pw = new IndentingPrintWriter(writer, "  ", 160);
        synchronized (mRootsLock) {
            for (int i = 0; i < mRoots.size(); i++) {
                final RootInfo root = mRoots.valueAt(i);
                pw.println("Root{" + root.rootId + "}:");
                pw.increaseIndent();
                pw.printPair("flags", DebugUtils.flagsToString(Root.class, "FLAG_", root.flags));
                pw.println();
                pw.printPair("title", root.title);
                pw.printPair("docId", root.docId);
                pw.println();
                pw.printPair("path", root.path);
                pw.printPair("visiblePath", root.visiblePath);
                pw.decreaseIndent();
                pw.println();
            }
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle bundle = super.call(method, arg, extras);
        if (bundle == null && !TextUtils.isEmpty(method)) {
            switch (method) {
                case "getDocIdForFileCreateNewDir": {
                    getContext().enforceCallingPermission(
                            android.Manifest.permission.MANAGE_DOCUMENTS, null);
                    if (TextUtils.isEmpty(arg)) {
                        return null;
                    }
                    try {
                        final String docId = getDocIdForFileMaybeCreate(new File(arg), true);
                        bundle = new Bundle();
                        bundle.putString("DOC_ID", docId);
                    } catch (FileNotFoundException e) {
                        Log.w(TAG, "file '" + arg + "' not found");
                        return null;
                    }
                    break;
                }
                case GET_DOCUMENT_URI_CALL: {
                    // All callers must go through MediaProvider
                    getContext().enforceCallingPermission(
                            android.Manifest.permission.WRITE_MEDIA_STORAGE, TAG);
                    final Uri fileUri = extras.getParcelable(EXTRA_URI);
                    final List<UriPermission> accessUriPermissions =
                            extras.getParcelableArrayList(EXTRA_URI_PERMISSIONS);

                    final String path = fileUri.getPath();
                    try {
                        final Bundle out = new Bundle();
                        final Uri uri = getDocumentUri(path, accessUriPermissions);
                        out.putParcelable(EXTRA_URI, uri);
                        return out;
                    } catch (FileNotFoundException e) {
                        throw new IllegalStateException("File in " + path + " is not found.", e);
                    }
                }
                case GET_MEDIA_URI_CALL: {
                    // All callers must go through MediaProvider
                    getContext().enforceCallingPermission(
                            android.Manifest.permission.WRITE_MEDIA_STORAGE, TAG);

                    final Uri documentUri = extras.getParcelable(EXTRA_URI);
                    final String docId = DocumentsContract.getDocumentId(documentUri);
                    try {
                        final Bundle out = new Bundle();
                        final Uri uri = Uri.fromFile(getFileForDocId(docId, true));
                        out.putParcelable(EXTRA_URI, uri);
                        return out;
                    } catch (FileNotFoundException e) {
                        throw new IllegalStateException(e);
                    }
                }
                case REVOKE_URI_PERMISSION_CALL:
                    // All callers must go through MediaProvider
                    getContext().enforceCallingPermission(
                            android.Manifest.permission.WRITE_MEDIA_STORAGE, TAG);

                    if (extras == null) {
                        throw new IllegalArgumentException(
                                "extras cannot be null for revoke_uri_permission");
                    }

                    final String oldPath = extras.getString(EXTRA_OLD_PATH);
                    if (TextUtils.isEmpty(oldPath)) {
                        throw new IllegalArgumentException(
                                "oldPath cannot be null or empty for revoke_uri_permission");
                    }
                    revokeDocumentByPath(oldPath);
                    break;
                default:
                    Log.w(TAG, "unknown method passed to call(): " + method);
            }
        }
        return bundle;
    }

    private void revokeDocumentByPath(String oldPath) {
        final File file = new File(oldPath);
        final String docId;
        try {
            docId = getDocIdForFile(file);
        } catch (FileNotFoundException e) {
            Log.w(TAG, "Failed to get docId for path " + oldPath + " during revoke", e);
            return;
        }

        final Uri uri = DocumentsContract.buildDocumentUri(AUTHORITY, docId);
        final Uri treeUri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, docId);
        final long token = Binder.clearCallingIdentity();
        try {
            getContext().revokeUriPermission(uri, ~0);
            getContext().revokeUriPermission(treeUri, ~0);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static boolean equalIgnoringCase(@NonNull String a, @NonNull String b) {
        return TextUtils.equals(a.toLowerCase(Locale.ROOT), b.toLowerCase(Locale.ROOT));
    }

    private boolean isTopLevelDefaultDir(File file) {
        if (!file.isDirectory()) {
            return false;
        }

        try {
            final String relativePath = getRelativePathFromRoot(file.getAbsolutePath());
            final String[] relativePathSegments = relativePath.split("/");
            if (relativePathSegments.length == 1) {
                final String dirName = file.getName();
                for (String defaultDir : DEFAULT_TOP_LEVEL_DIRECTORIES) {
                    if (dirName.equalsIgnoreCase(defaultDir)) {
                        return true;
                    }
                }
            }
        } catch (IOException e) {
            // If we can't get the relative path, we can't determine if it is a top-level
            // directory.
            return false;
        }
        return false;
    }

    private boolean isFileExistInTrashLocation(@NonNull RootInfo rootInfo, @NonNull File file) {
        File trashDir = new File(rootInfo.visiblePath, DIRECTORY_TRASH_STORAGE);
        return file.getAbsolutePath().startsWith(trashDir.getAbsolutePath());
    }

    /**
     * Normalizes the given path to NFD form and removes all default ignorable Unicode characters.
     * These include characters (e.g., invisible zero-width spaces) that are ignored by the lower
     * file system, but can be exploited by malicious apps to bypass path-based regex checks.
     *
     * <p>Wholesale copied from MediaProvider at the path:
     * //packages/providers/MediaProvider/src/com/android/providers/media/util/FileUtils.java
     *
     * @param path the input file path, possibly containing invisible Unicode characters
     * @return a normalized path string with ignorable characters removed
     */
    @VisibleForTesting
    static String normalizeAndFilterDefaultIgnorableCodepoints(String path) {
        // Nothing to normalize.
        if (path == null || path.isEmpty()) {
            return path;
        }

        path = Normalizer.normalize(path, Normalizer.Form.NFD);
        final int[] codePoints = path.codePoints().toArray();

        boolean hasIgnorableCodepoints = false;
        for (int codePoint : codePoints) {
            if (UCharacter.hasBinaryProperty(codePoint, UProperty.DEFAULT_IGNORABLE_CODE_POINT)) {
                hasIgnorableCodepoints = true;
                break;
            }
        }
        // Input is already normalized.
        if (!hasIgnorableCodepoints) {
            return path;
        }

        // Remove default ignorable code points.
        StringBuilder normalizedPath = new StringBuilder(codePoints.length);
        for (int codePoint : codePoints) {
            if (!UCharacter.hasBinaryProperty(codePoint, UProperty.DEFAULT_IGNORABLE_CODE_POINT)) {
                normalizedPath.appendCodePoint(codePoint);
            }
        }
        return normalizedPath.toString();
    }
}
