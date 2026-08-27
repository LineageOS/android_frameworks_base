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

package com.android.customizationbackup;

import android.annotation.RequiresPermission;
import android.app.backup.BackupAgent;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.app.backup.BackupManager;
import android.app.backup.FullBackupDataOutput;
import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.ClockManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.FileUtils;
import android.os.ParcelFileDescriptor;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.TypedXmlPullParser;

import libcore.io.IoUtils;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class CustomizationBackupAgent extends BackupAgent {
    private static final String TAG = "CustomizationBackup";

    @VisibleForTesting static final String CLOCK_DESCRIPTION_STAGE = "clock-description-stage.xml";

    static final String EMPTY_SENTINEL = "empty";

    static final String PREFS_NAME = "customization_backup_prefs.xml";
    static final String BACKUP_CLOCK_ID = "backup_clock_id";

    private BackupManager mBackupManager;
    private CustomizationEventLogger mEventLogger;
    private ClockManager mClockManager;

    @Override
    public void onCreate() {
        Slog.d(TAG, "onCreate()");

        mBackupManager = new BackupManager(getBaseContext());
        mEventLogger = new CustomizationEventLogger(mBackupManager, this);

        mClockManager = ClockManager.getInstance(getBaseContext());
    }

    @RequiresPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    @Override
    public void onFullBackup(FullBackupDataOutput data) throws IOException {
        Slog.d(TAG, "onFullBackup()");
        if (mClockManager == null) {
            Slog.w(TAG, "ClockManager is null");
            mEventLogger.onClockManagerNotAvailable();
            return;
        }
        try {
            // Ensure absence of clock produces a non-empty backup stream
            final File empty = new File(getFilesDir(), EMPTY_SENTINEL);
            if (!empty.exists()) {
                try (FileOutputStream touch = new FileOutputStream(empty)) {
                    // Just touch the file
                }
            }
            backupFile(empty, data);

            SharedPreferences sharedPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

            String lastBackupClockId = sharedPrefs.getString(BACKUP_CLOCK_ID, null);
            ClockInstance clockInstance = mClockManager.getClockInstance();
            if (clockInstance == null || clockInstance.getClockDescription() == null) {
                Slog.w(TAG, "No active clock instance available to backup");
                mEventLogger.onNoClockToBackup();
                return;
            }

            String currentClockId = clockInstance.getClockDescription().getId();
            final boolean isClockChanged = !Objects.equals(lastBackupClockId, currentClockId);

            if (isClockChanged) {
                Slog.d(TAG, "Clock changed from " + lastBackupClockId + " to " + currentClockId);
                cleanupStageFiles(getFilesDir());
            }

            backupClockDescriptionFile(isClockChanged, data);
            backupClockAssetsFile(clockInstance, sharedPrefs, isClockChanged, data);
        } catch (Exception e) {
            Slog.e(TAG, "Unable to back up clock", e);
            mEventLogger.onBackupException(e);
        }
    }

    @RequiresPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    @Override
    public void onRestoreFinished() {
        Slog.d(TAG, "onRestoreFinished()");
        if (mClockManager == null) {
            Slog.w(TAG, "ClockManager is null");
            mEventLogger.onClockManagerNotAvailable();
            return;
        }
        final File filesDir = getFilesDir();
        final File clockDescriptionStage = new File(filesDir, CLOCK_DESCRIPTION_STAGE);

        Map<String, Bitmap> assets = new ArrayMap<>();
        try {
            ClockDescription clockDescription =
                    restoreClockDescriptionFromXml(clockDescriptionStage);
            if (clockDescription == null) {
                throw new IOException("Failed to restore clock description");
            }

            List<String> assetNames = clockDescription.getAssetNames();

            if (assetNames != null && !assetNames.isEmpty()) {
                for (String assetName : assetNames) {
                    File assetStage;
                    try {
                        assetStage = getVerifiedAssetFile(filesDir, assetName);
                    } catch (IllegalArgumentException | SecurityException e) {
                        throw new SecurityException(
                                "Invalid asset name/path during restore: " + assetName, e);
                    }

                    if (!assetStage.exists()) {
                        throw new IOException("Failed to restore asset file missing: " + assetName);
                    }

                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(assetStage.getAbsolutePath(), options);

                    if (options.outWidth <= 0 || options.outHeight <= 0) {
                        throw new IllegalArgumentException(
                                "Invalid bitmap dimensions for asset: " + assetName);
                    }

                    options.inJustDecodeBounds = false;
                    Bitmap bitmap = BitmapFactory.decodeFile(assetStage.getAbsolutePath(), options);
                    if (bitmap == null) {
                        throw new IOException("Failed to decode bitmap asset: " + assetName);
                    }

                    assets.put(assetName, bitmap);
                }
            }
            // Set the clock with the restored description and assets
            Slog.d(TAG, "Restoring clock: " + clockDescription.getId());
            Slog.d(TAG, "Component name: " + clockDescription.getComponentName());
            mClockManager.setClock(clockDescription, assets, null);

            mEventLogger.onRestoreSuccess();

        } catch (Exception e) {
            Slog.e(TAG, "Unable to restore clock: " + e.getMessage(), e);
            mEventLogger.onRestoreException(e);

            // If any exception occurs, recycle all the bitmaps and clear the assets map.
            for (Bitmap bitmap : assets.values()) {
                if (bitmap != null && !bitmap.isRecycled()) {
                    bitmap.recycle();
                }
            }
            assets.clear();
        } finally {
            Slog.d(TAG, "Restore finished; clearing staging files");
            cleanupStageFiles(filesDir);

            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(BACKUP_CLOCK_ID, "").apply();
        }
    }

    /** Unused Key/Value API. */
    @Override
    public void onBackup(
            ParcelFileDescriptor oldState, BackupDataOutput data, ParcelFileDescriptor newState)
            throws IOException {
        // Intentionally blank
    }

    /** Unused Key/Value API. */
    @Override
    public void onRestore(BackupDataInput data, int appVersionCode, ParcelFileDescriptor newState)
            throws IOException {
        // Intentionally blank
    }

    private void backupClockDescriptionFile(boolean isClockChanged, FullBackupDataOutput data)
            throws IOException {
        final ParcelFileDescriptor clockDescriptionFd = mClockManager.getClockDescriptionFile();

        if (clockDescriptionFd == null) {
            Slog.w(TAG, "Clock description file doesn't exist");
            mEventLogger.onClockDescriptionMissing();
            return;
        }

        try {
            final File clockDescriptionStage = new File(getFilesDir(), CLOCK_DESCRIPTION_STAGE);

            if (isClockChanged || !clockDescriptionStage.exists()) {
                Slog.d(TAG, "New clock description copying");
                copyFromPfdToFileAndClosePfd(clockDescriptionFd, clockDescriptionStage);
            }

            Slog.d(TAG, "Backuping clock description");
            backupFile(clockDescriptionStage, data);

            mEventLogger.onClockDescriptionBackupSuccess();
        } finally {
            // Always close the PFD: guarantees the FD is closed whether it was
            // copied, skipped, or if an exception was thrown.
            try {
                clockDescriptionFd.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void backupClockAssetsFile(
            ClockInstance clockInstance,
            SharedPreferences sharedPrefs,
            boolean isClockChanged,
            FullBackupDataOutput data)
            throws IOException {
        if (clockInstance == null) {
            Slog.w(TAG, "Clock instance is null");
            return;
        }
        final List<String> assetNames = clockInstance.getClockDescription().getAssetNames();
        if (assetNames == null || assetNames.isEmpty()) {
            Slog.w(TAG, "Clock assets are null or empty");
            return;
        }

        final Map<String, ParcelFileDescriptor> assets = clockInstance.getAssets();
        if (assets == null) {
            Slog.w(TAG, "Assets map is null");
            mEventLogger.onClockAssetsMapNull();
            return;
        }

        try {
            for (String assetName : assetNames) {
                final ParcelFileDescriptor assetFd = assets.get(assetName);

                if (assetFd == null) {
                    Slog.w(TAG, "Asset " + assetName + " is null");
                    mEventLogger.onClockAssetMissing(assetName);
                    return;
                }

                final File assetStage = new File(getFilesDir(), assetName);

                if (isClockChanged || !assetStage.exists()) {
                    Slog.d(TAG, "New clock asset copying, name: " + assetName);
                    copyFromPfdToFileAndClosePfd(assetFd, assetStage);
                }

                Slog.d(TAG, "Storing clock asset, name: " + assetName);
                backupFile(assetStage, data);
            }

            sharedPrefs
                    .edit()
                    .putString(BACKUP_CLOCK_ID, clockInstance.getClockDescription().getId())
                    .apply();

            mEventLogger.onClockAssetsBackupSuccess();
        } finally {
            // Always close all ParcelFileDescriptors(PFDs) returned by ClockInstance. Because we
            // call copyFromPfdToFileAndClosePfd() conditionally, some PFDs might remain open.
            // We close them all here in the finally block to guarantee no memory leaks.
            // Closing a PFD twice is a safe no-op.
            for (ParcelFileDescriptor pfd : assets.values()) {
                if (pfd != null) {
                    IoUtils.closeQuietly(pfd);
                }
            }
        }
    }

    private static void copyFromPfdToFileAndClosePfd(ParcelFileDescriptor pfd, File file)
            throws IOException {
        try (ParcelFileDescriptor.AutoCloseInputStream inputStream =
                        new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                FileOutputStream outputStream = new FileOutputStream(file)) {
            FileUtils.copy(inputStream, outputStream);
        }
    }

    private static ClockDescription restoreClockDescriptionFromXml(File clockDescriptionFile)
            throws Exception {
        if (!clockDescriptionFile.exists()) {
            throw new FileNotFoundException("Clock description file not found");
        }

        try (FileInputStream fileInputStream = new FileInputStream(clockDescriptionFile)) {
            TypedXmlPullParser parser = Xml.resolvePullParser(fileInputStream);
            int type;
            do {
                type = parser.next();
                if (type == XmlPullParser.START_TAG) {
                    return ClockDescription.restoreFromXml(parser);
                }
            } while (type != XmlPullParser.END_DOCUMENT);

            throw new XmlPullParserException("No START_TAG found in XML");

        } catch (Exception e) {
            Slog.w(TAG, "Failed parsing " + clockDescriptionFile.getName(), e);
            throw e; // Rethrow to ensure the logger captures the real cause of failure
        }
    }

    private void cleanupStageFiles(File filesDir) {
        File[] files = filesDir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                // Keep sentinels and shared_prefs
                if (!name.equals(PREFS_NAME) && !name.equals(EMPTY_SENTINEL)) {
                    file.delete();
                }
            }
        }
    }

    @VisibleForTesting
    protected void backupFile(File file, FullBackupDataOutput data) {
        fullBackupFile(file, data);
    }

    /** Prevent path traversal or symlinks vulnerabilities. */
    private File getVerifiedAssetFile(File filesDir, String assetName) {
        if (assetName == null
                || assetName.trim().isEmpty()
                || assetName.contains("..")
                || assetName.contains("/")
                || assetName.contains("\\")) {
            throw new IllegalArgumentException("Invalid asset name format.");
        }
        try {
            java.nio.file.Path basePath = filesDir.getCanonicalFile().toPath();
            File unsafeTarget = new File(filesDir, assetName);
            java.nio.file.Path targetPath = unsafeTarget.getCanonicalFile().toPath();

            if (!basePath.equals(targetPath.getParent())) {
                throw new SecurityException("Invalid asset path.");
            }
            return targetPath.toFile();
        } catch (IOException e) {
            throw new SecurityException("Unable to resolve asset path.");
        }
    }
}
