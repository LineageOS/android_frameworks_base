/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.customization.clock;

import static android.app.Flags.FLAG_CLOCK_MANAGER_SERVICE;

import android.annotation.EnforcePermission;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.ActivityManager;
import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.IClockManagerCallback;
import android.app.customization.clock.IClockManagerService;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileUtils;
import android.os.ParcelFileDescriptor;
import android.os.ParcelFileDescriptor.AutoCloseInputStream;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.SparseArray;
import android.util.Xml;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.SystemService;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ClockManagerService provides access to the system clock. With ClockManagerService, you can get
 * the current clock, set the clock, and more.
 */
@Hide
@FlaggedApi(FLAG_CLOCK_MANAGER_SERVICE)
public final class ClockManagerService extends IClockManagerService.Stub {

    private static final String TAG = "ClockManagerService";

    private static final String CLOCK_DESCRIPTION_TAG = "clock_description";
    private static final String CLOCK_DIR_NAME = "clock";
    private static final String CLOCK_DESCRIPTION_FILE_NAME = "clock_description.xml";

    public static class Lifecycle extends SystemService {
        private ClockManagerService mService;

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            try {
                mService = new ClockManagerService();
                publishBinderService(Context.CLOCK_MANAGER_SERVICE, mService);
            } catch (Exception exp) {
                Slog.wtf(TAG, "Failed to instantiate ClockManagerService", exp);
            }
        }
    }

    // Lock for synchronizing access to the clock description and assets files.
    private final Object mLock = new Object();

    // Maps each User ID to its own list of active IPC listeners
    private final SparseArray<RemoteCallbackList<IClockManagerCallback>> mListeners =
            new SparseArray<>();

    // Tracks the latest update request token for each user to prevent out-of-order race conditions
    private final SparseArray<Long> mUpdateTokens = new SparseArray<>();

    public ClockManagerService() {}

    @Override
    @RequiresNoPermission
    public void registerClockChangedListener(IClockManagerCallback listener, int userId) {
        if (listener == null) return;

        final int resolvedUserId = ActivityManager.handleIncomingUser(
                Binder.getCallingPid(), Binder.getCallingUid(), userId,
                false /* allowAll */, true /* requireFull */,
                "registerClockChangedListener", null);

        synchronized (mLock) {
            RemoteCallbackList<IClockManagerCallback> listeners = mListeners.get(resolvedUserId);
            if (listeners == null) {
                listeners = new RemoteCallbackList<>();
                mListeners.put(resolvedUserId, listeners);
            }
            listeners.register(listener);
        }
    }

    @Override
    @RequiresNoPermission
    public void unregisterClockChangedListener(IClockManagerCallback listener, int userId) {
        if (listener == null) return;

        final int resolvedUserId = ActivityManager.handleIncomingUser(
                Binder.getCallingPid(), Binder.getCallingUid(), userId,
                false /* allowAll */, true /* requireFull */,
                "unregisterClockChangedListener", null);

        synchronized (mLock) {
            RemoteCallbackList<IClockManagerCallback> listeners = mListeners.get(resolvedUserId);
            if (listeners != null) {
                listeners.unregister(listener);
                if (listeners.getRegisteredCallbackCount() == 0) {
                    mListeners.remove(resolvedUserId);
                }
            }
        }
    }

    private void notifyClockChangedListeners(int userId) {
        RemoteCallbackList<IClockManagerCallback> listeners;
        synchronized (mLock) {
            listeners = mListeners.get(userId);
        }

        if (listeners == null) return;

        int i = listeners.beginBroadcast();
        try {
            while (i > 0) {
                i--;
                try {
                    listeners.getBroadcastItem(i).onClockChanged();
                } catch (RemoteException e) {
                    // The client is dead. RemoteCallbackList will automatically
                    // remove it via DeathRecipient, so we can do nothing here. However, the
                    // exception itself must be catched.
                }
            }
        } finally {
            listeners.finishBroadcast();
        }
    }

    /** Returns the clock instance of the currently selected clock for the given user. */
    @RequiresNoPermission
    @Nullable
    @Override
    public ClockInstance getClockInstance(int userId) {
        // Validate the user ID against the caller's credentials
        final int resolvedUserId =
                ActivityManager.handleIncomingUser(
                        Binder.getCallingPid(),
                        Binder.getCallingUid(),
                        userId,
                        false /* allowAll */,
                        true /* requireFull */,
                        "getClockInstance",
                        null /* callerPackage */);

        AtomicFile atomicFile = getClockDescriptionAtomicFile(resolvedUserId);

        ClockDescription clockDescription = getClockDescriptionFromXml(atomicFile);
        if (clockDescription == null) {
            return null;
        }

        Map<String, ParcelFileDescriptor> assets = new ArrayMap<>();
        List<String> assetNames = clockDescription.getAssetNames();

        if (assetNames != null && !assetNames.isEmpty()) {
            File clockDir = getClockAssetsDirectory(resolvedUserId);
            for (String assetName : assetNames) {
                File assetFile = new File(clockDir, assetName);
                if (assetFile.exists()) {
                    try {
                        ParcelFileDescriptor pfd =
                                ParcelFileDescriptor.open(
                                        assetFile, ParcelFileDescriptor.MODE_READ_ONLY);
                        assets.put(assetName, pfd);
                    } catch (FileNotFoundException e) {
                        Slog.w(TAG, "Clock asset not found: " + assetName, e);
                    }
                }
            }
        }

        return new ClockInstance(clockDescription, assets);
    }

    @RequiresNoPermission
    @Nullable
    @Override
    public ParcelFileDescriptor getClockDescriptionFile(int userId) {
        final int resolvedUserId =
                ActivityManager.handleIncomingUser(
                        Binder.getCallingPid(),
                        Binder.getCallingUid(),
                        userId,
                        false /* allowAll */,
                        true /* requireFull */,
                        "getClockDescriptionFile",
                        null /* callerPackage */);

        synchronized (mLock) {
            try {
                File dir = Environment.getDataSystemDeDirectory(resolvedUserId);
                File file = new File(dir, CLOCK_DESCRIPTION_FILE_NAME);

                if (!file.exists()) {
                    return null;
                }

                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            } catch (FileNotFoundException e) {
                Slog.w(TAG, "Error getting clock description file", e);
            }
            return null;
        }
    }

    @RequiresNoPermission
    @Nullable
    @Override
    public ClockDescription getClockDescription(int userId) {
        final int resolvedUserId =
                ActivityManager.handleIncomingUser(
                        Binder.getCallingPid(),
                        Binder.getCallingUid(),
                        userId,
                        false /* allowAll */,
                        true /* requireFull */,
                        "getClockDescription",
                        null /* callerPackage */);

        AtomicFile atomicFile = getClockDescriptionAtomicFile(resolvedUserId);
        return getClockDescriptionFromXml(atomicFile);
    }

    /**
     * Sets the clock with the given description and assets for the given user.
     *
     * <p>Returns a map of asset names to writable ParcelFileDescriptors, which is used for writing
     * the assets to the clock directory.
     */
    @EnforcePermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    @Override
    public Map<String, ParcelFileDescriptor> setClockWithAssets(
            ClockDescription description,
            Bundle extras,
            IClockManagerCallback completion,
            int userId) {
        setClockWithAssets_enforcePermission();

        final int resolvedUserId =
                ActivityManager.handleIncomingUser(
                        Binder.getCallingPid(),
                        Binder.getCallingUid(),
                        userId,
                        false /* allowAll */,
                        true /* requireFull */,
                        "setClockWithAssets",
                        null /* callerPackage */);

        Map<String, ParcelFileDescriptor> assetPipes = new ArrayMap<>();
        List<String> assetNames = description.getAssetNames();
        if (assetNames != null) {
            for (String assetName : assetNames) {
                if (!isValidAssetName(assetName)) {
                    throw new SecurityException(
                            "Attempted path traversal in asset name: " + assetName);
                }
            }
        }

        File clockDir = getClockAssetsDirectory(resolvedUserId);
        boolean isEmptyAssets = (assetNames == null || assetNames.isEmpty());
        List<AssetTransferTask> transferTasks = new ArrayList<>();
        final long myUpdateToken;

        synchronized (mLock) {
            if (!clockDir.exists()) {
                clockDir.mkdirs();
            }

            // Generate a unique token for this request
            myUpdateToken = SystemClock.elapsedRealtime();
            mUpdateTokens.put(resolvedUserId, myUpdateToken);

            if (isEmptyAssets) {
                setClockDescription(description, resolvedUserId);
            } else {
                for (String assetName : assetNames) {
                    try {
                        File finalFile = new File(clockDir, assetName);
                        File tempFile = File.createTempFile("clock_assets_", ".tmp", clockDir);

                        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
                        ParcelFileDescriptor readEnd = pipe[0];
                        ParcelFileDescriptor writeEnd = pipe[1];

                        transferTasks.add(
                                new AssetTransferTask(readEnd, tempFile, finalFile, assetName));
                        assetPipes.put(assetName, writeEnd);
                    } catch (IOException e) {
                        Slog.e(TAG, "Failed to create temp file for clock asset: " + assetName, e);
                    }
                }
            }
        }

        // Empty assets case
        if (isEmptyAssets) {
            maybeCleanupOldAssets(clockDir, new ArrayList<>());
            notifyClockChangedListeners(resolvedUserId);
            if (completion != null) {
                try {
                    completion.onClockChanged();
                } catch (RemoteException e) {
                    Slog.w(TAG, "Failed to notify completion callback", e);
                }
            }
            return assetPipes;
        }

        // Non-empty assets case
        // Start a background thread to process all file transfers.
        new Thread(() -> {
            boolean allTransfersSuccessful = true;

            // Read from pipe to temporary files
            for (AssetTransferTask task : transferTasks) {
                try (AutoCloseInputStream is = new AutoCloseInputStream(task.readEnd);
                     FileOutputStream os = new FileOutputStream(task.tempFile)) {

                    FileUtils.copy(is, os);
                    os.getFD().sync();

                } catch (IOException e) {
                    Slog.e(TAG, "Failed to write clock asset from pipe: " + task.assetName, e);
                    allTransfersSuccessful = false;
                }
            }

            boolean committed = false;

            // Synchronized commit the files
            synchronized (mLock) {
                // Check if the current job is the latest request
                Long currentActiveToken = mUpdateTokens.get(resolvedUserId);
                if (currentActiveToken == null || currentActiveToken != myUpdateToken) {
                    Slog.w(TAG, "Aborting obsolete clock update for user " + resolvedUserId);
                    for (AssetTransferTask task : transferTasks) {
                        task.tempFile.delete();
                    }
                    return;
                }

                if (allTransfersSuccessful) {
                    for (AssetTransferTask task : transferTasks) {
                        task.tempFile.renameTo(task.finalFile);
                    }
                    setClockDescription(description, resolvedUserId);
                    committed = true;
                }
            }

            // Cleanup and notify listeners
            if (committed) {
                maybeCleanupOldAssets(clockDir, assetNames);
                notifyClockChangedListeners(resolvedUserId);
                if (completion != null) {
                    try {
                        completion.onClockChanged();
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Failed to notify completion callback", e);
                    }
                }
            } else {
                Slog.e(TAG, "Clock assets failed to transfer. Aborting description update.");
                // Cleanup failed temp files
                for (AssetTransferTask task : transferTasks) {
                    task.tempFile.delete();
                }
            }
        }, "ClockAssetWriter_UserId_" + resolvedUserId).start();

        return assetPipes;
    }

    private void setClockDescription(ClockDescription clockDescription, int userId) {
        AtomicFile atomicFile = getClockDescriptionAtomicFile(userId);
        FileOutputStream fileOutputStream = null;

        try {
            fileOutputStream = atomicFile.startWrite();
            TypedXmlSerializer out = Xml.resolveSerializer(fileOutputStream);

            out.startDocument(null, true);
            out.startTag(null, CLOCK_DESCRIPTION_TAG);

            clockDescription.saveToXml(out);

            out.endTag(null, CLOCK_DESCRIPTION_TAG);
            out.endDocument();

            atomicFile.finishWrite(fileOutputStream);
        } catch (IOException | XmlPullParserException e) {
            Slog.e(TAG, "Failed to write clock description", e);
            if (fileOutputStream != null) {
                atomicFile.failWrite(fileOutputStream);
            }
        }
    }

    private AtomicFile getClockDescriptionAtomicFile(int userId) {
        File dir = Environment.getDataSystemDeDirectory(userId);
        File file = new File(dir, CLOCK_DESCRIPTION_FILE_NAME);
        return new AtomicFile(file);
    }

    private File getClockAssetsDirectory(int userId) {
        File dir = Environment.getDataSystemDeDirectory(userId);
        return new File(dir, CLOCK_DIR_NAME);
    }

    /**
     * Deletes files in the clock assets directory unless they are in the 'assetsToKeep' list or
     * temp files.
     */
    private void maybeCleanupOldAssets(File clockDir, List<String> assetsToKeep) {
        synchronized (mLock) {
            if (clockDir.exists()) {
                File[] existingFiles = clockDir.listFiles();
                if (existingFiles != null) {
                    for (File file : existingFiles) {
                        // Ignore active temporary files downloading in the background
                        if (file.getName().endsWith(".tmp")) {
                            continue;
                        }
                        // Delete the files if they are not in the list of assets to keep.
                        if (assetsToKeep == null || !assetsToKeep.contains(file.getName())) {
                            if (!file.delete()) {
                                Slog.w(TAG, "Failed to delete old clock asset: " + file.getName());
                            }
                        }
                    }
                }
            }
        }
    }

    private ClockDescription getClockDescriptionFromXml(AtomicFile atomicFile) {
        try (FileInputStream fileInputStream = atomicFile.openRead()) {
            TypedXmlPullParser parser = Xml.resolvePullParser(fileInputStream);
            int type;
            do {
                type = parser.next();
                if (type == XmlPullParser.START_TAG) {
                    return ClockDescription.restoreFromXml(parser);
                }
            } while (type != XmlPullParser.END_DOCUMENT);
        } catch (FileNotFoundException e) {
            Slog.w(TAG, "no current clock -- first boot?");
        } catch (NullPointerException
                | NumberFormatException
                | XmlPullParserException
                | IOException
                | IndexOutOfBoundsException e) {
            Slog.w(TAG, "failed parsing " + atomicFile.getBaseFile().getName() + " " + e);
        }
        return null;
    }

    /** Prevent path traversal vulnerabilities by enforcing simple file names. */
    private boolean isValidAssetName(String assetName) {
        return assetName != null
                && !assetName.isEmpty()
                && !assetName.contains("..")
                && !assetName.contains("/")
                && !assetName.contains("\\");
    }

    /** Helper class to keep track of pipes and files for the background transfer thread. */
    private static class AssetTransferTask {
        final ParcelFileDescriptor readEnd;
        final File tempFile;
        final File finalFile;
        final String assetName;

        AssetTransferTask(
                ParcelFileDescriptor readEnd, File tempFile, File finalFile, String assetName) {
            this.readEnd = readEnd;
            this.tempFile = tempFile;
            this.finalFile = finalFile;
            this.assetName = assetName;
        }
    }
}
