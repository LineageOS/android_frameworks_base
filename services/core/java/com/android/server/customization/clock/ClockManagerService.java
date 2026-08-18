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
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.ActivityManager;
import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.IClockManagerCallback;
import android.app.customization.clock.IClockManagerService;
import android.content.Context;
import android.content.pm.UserInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ParcelFileDescriptor.AutoCloseInputStream;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.AtomicFile;
import android.util.IndentingPrintWriter;
import android.util.IntArray;
import android.util.Slog;
import android.util.SparseArray;
import android.util.Xml;

import com.android.internal.util.DumpUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.SystemService;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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

    // Max time allowed for a client to finish writing assets (10 seconds).
    private static final long ASSET_TRANSFER_TIMEOUT_MS = Duration.ofSeconds(10).toMillis();

    // Bound the threads with max 4 threads.
    private final ExecutorService mIoExecutor = Executors.newFixedThreadPool(4);
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    public static class Lifecycle extends SystemService {
        private ClockManagerService mService;

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            try {
                mService = new ClockManagerService(getContext());
                publishBinderService(Context.CLOCK_MANAGER_SERVICE, mService);
            } catch (Exception exp) {
                Slog.wtf(TAG, "Failed to instantiate ClockManagerService", exp);
            }
        }
    }

    private final Context mContext;

    // Lock for synchronizing access to the clock description and assets files.
    private final Object mLock = new Object();

    // Maps each User ID to its own list of active IPC listeners
    private final SparseArray<RemoteCallbackList<IClockManagerCallback>> mListeners =
            new SparseArray<>();

    // Tracks the latest update request token for each user to prevent out-of-order race conditions
    private final SparseArray<Long> mUpdateTokens = new SparseArray<>();

    public ClockManagerService() {
        this(null);
    }

    public ClockManagerService(Context context) {
        mContext = context;
    }

    @Override
    @RequiresNoPermission
    public void registerClockChangedListener(IClockManagerCallback listener, int userId) {
        if (listener == null) return;

        final int resolvedUserId = getResolvedUserId(userId, "registerClockChangedListener");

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

        final int resolvedUserId = getResolvedUserId(userId, "unregisterClockChangedListener");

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
        final int resolvedUserId = getResolvedUserId(userId, "getClockInstance");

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
        final int resolvedUserId = getResolvedUserId(userId, "getClockDescriptionFile");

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
        final int resolvedUserId = getResolvedUserId(userId, "getClockDescription");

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

        final int resolvedUserId = getResolvedUserId(userId, "setClockWithAssets");

        Map<String, ParcelFileDescriptor> assetPipes = new ArrayMap<>();
        Map<String, File> verifiedAssetFiles = new ArrayMap<>();

        List<String> assetNames = description.getAssetNames();
        boolean isEmptyAssets = (assetNames == null || assetNames.isEmpty());
        File clockDir = getClockAssetsDirectory(resolvedUserId);
        if (!clockDir.exists()) {
            clockDir.mkdirs();
        }
        if (!isEmptyAssets) {
            for (String assetName : assetNames) {
                // If this is malicious, it throws SecurityException/IllegalArgumentException.
                File verifiedFile = getVerifiedAssetFile(clockDir, assetName);
                verifiedAssetFiles.put(assetName, verifiedFile);
            }
        }

        List<AssetTransferTask> transferTasks = new ArrayList<>();
        final long myUpdateToken;

        synchronized (mLock) {

            // Generate a unique token for this request
            myUpdateToken = SystemClock.elapsedRealtime();
            mUpdateTokens.put(resolvedUserId, myUpdateToken);

            if (isEmptyAssets) {
                setClockDescription(description, resolvedUserId);
            } else {
                for (String assetName : assetNames) {
                    try {
                        File finalFile = verifiedAssetFiles.get(assetName);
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
        mIoExecutor.execute(
                () -> {
                    boolean allTransfersSuccessful = true;

                    // Setup timeout, if the client hangs, this runnable will execute and close the
                    // read pipes
                    Runnable watchdogTask =
                            () -> {
                                Slog.e(TAG, "Asset transfer timed out! Force closing pipes.");
                                for (AssetTransferTask task : transferTasks) {
                                    try {
                                        // Closing the readEnd forces FileUtils.copy() to unblock
                                        // and throw an IOException
                                        task.readEnd.close();
                                    } catch (IOException ignored) {
                                    }
                                }
                            };

                    // Start the countdown
                    mMainHandler.postDelayed(watchdogTask, ASSET_TRANSFER_TIMEOUT_MS);

                    try {
                        for (AssetTransferTask task : transferTasks) {
                            try (AutoCloseInputStream is = new AutoCloseInputStream(task.readEnd);
                                    FileOutputStream os = new FileOutputStream(task.tempFile)) {

                                // If the client hangs, the watchdog closes readEnd,
                                // causing this to instantly throw an IOException.
                                FileUtils.copy(is, os);
                                os.getFD().sync();

                            } catch (IOException e) {
                                Slog.e(
                                        TAG,
                                        "Failed to write clock asset from pipe: " + task.assetName,
                                        e);
                                allTransfersSuccessful = false;
                            }
                        }
                    } finally {
                        // If we finished successfully or failed normally, cancel the timeout
                        mMainHandler.removeCallbacks(watchdogTask);
                    }

                    boolean committed = false;
                    synchronized (mLock) {
                        Long currentActiveToken = mUpdateTokens.get(resolvedUserId);
                        if (currentActiveToken == null || currentActiveToken != myUpdateToken) {
                            Slog.w(
                                    TAG,
                                    "Aborting obsolete clock update for user " + resolvedUserId);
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
                        Slog.e(
                                TAG,
                                "Clock assets failed to transfer. Aborting description update.");
                        for (AssetTransferTask task : transferTasks) {
                            task.tempFile.delete();
                        }
                    }
                });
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

    private int getResolvedUserId(int userId, String methodName) {
        // Validate the user ID against the caller's credentials
        return ActivityManager.handleIncomingUser(
                Binder.getCallingPid(),
                Binder.getCallingUid(),
                userId,
                false /* allowAll */,
                true /* requireFull */,
                methodName,
                null /* callerPackage */);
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

    @Override
    @PermissionManuallyEnforced
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (mContext != null && !DumpUtils.checkDumpPermission(mContext, TAG, pw)) {
            return;
        }

        final IndentingPrintWriter ipw = new IndentingPrintWriter(pw, "  ");
        ipw.println("ClockManagerService State:");
        ipw.increaseIndent();

        synchronized (mLock) {
            ipw.println("Registered Listeners (" + mListeners.size() + " user(s)):");
            ipw.increaseIndent();
            for (int i = 0; i < mListeners.size(); i++) {
                int userId = mListeners.keyAt(i);
                RemoteCallbackList<IClockManagerCallback> list = mListeners.valueAt(i);
                ipw.println(
                        "User "
                                + userId
                                + ": "
                                + (list != null ? list.getRegisteredCallbackCount() : 0)
                                + " listener(s)");
            }
            ipw.decreaseIndent();

            ipw.println("Update Tokens (" + mUpdateTokens.size() + " user(s)):");
            ipw.increaseIndent();
            for (int i = 0; i < mUpdateTokens.size(); i++) {
                ipw.println(
                        "User " + mUpdateTokens.keyAt(i) + ": token=" + mUpdateTokens.valueAt(i));
            }
            ipw.decreaseIndent();

            List<UserInfo> users = null;
            if (mContext != null) {
                UserManager um = mContext.getSystemService(UserManager.class);
                if (um != null) {
                    users = um.getAliveUsers();
                }
            }

            IntArray userIdsToDump = new IntArray();
            if (users != null) {
                for (UserInfo user : users) {
                    userIdsToDump.add(user.id);
                }
            } else {
                userIdsToDump.add(0);
                for (int i = 0; i < mListeners.size(); i++) {
                    int uid = mListeners.keyAt(i);
                    if (!userIdsToDump.contains(uid)) userIdsToDump.add(uid);
                }
                for (int i = 0; i < mUpdateTokens.size(); i++) {
                    int uid = mUpdateTokens.keyAt(i);
                    if (!userIdsToDump.contains(uid)) userIdsToDump.add(uid);
                }
            }

            for (int i = 0; i < userIdsToDump.size(); i++) {
                int userId = userIdsToDump.get(i);
                ipw.println("User " + userId + ":");
                ipw.increaseIndent();

                AtomicFile atomicFile = getClockDescriptionAtomicFile(userId);
                ClockDescription desc = getClockDescriptionFromXml(atomicFile);
                if (desc != null) {
                    ipw.println("Clock ID: " + desc.getId());
                    ipw.println("Component: " + desc.getComponentName());
                    ipw.println("Title: " + desc.getTitle());
                    ipw.println("Description: " + desc.getDescription());
                    ipw.println("Seed Color: " + desc.getSeedColor());
                    List<String> assetNames = desc.getAssetNames();
                    ipw.println("Declared Assets: " + (assetNames != null ? assetNames : "[]"));
                } else {
                    ipw.println("Clock Description: None");
                }

                File clockDir = getClockAssetsDirectory(userId);
                if (clockDir.exists()) {
                    File[] files = clockDir.listFiles();
                    if (files != null && files.length > 0) {
                        ipw.println("Stored Asset Files (" + files.length + "):");
                        ipw.increaseIndent();
                        for (File f : files) {
                            ipw.println(
                                    f.getName()
                                            + " [size="
                                            + f.length()
                                            + " bytes, lastModified="
                                            + Instant.ofEpochMilli(f.lastModified())
                                            + "]");
                        }
                        ipw.decreaseIndent();
                    } else {
                        ipw.println("Stored Asset Files: empty");
                    }
                } else {
                    ipw.println("Stored Asset Directory: not found");
                }

                ipw.decreaseIndent();
            }
        }

        ipw.decreaseIndent();
    }
}
