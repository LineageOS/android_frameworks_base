/*
 * Copyright (C) 2017 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.backup.restore;

import static com.android.server.backup.BackupManagerService.DEBUG;
import static com.android.server.backup.BackupManagerService.TAG;
import static com.android.server.backup.UserBackupManagerService.BACKUP_MANIFEST_FILENAME;
import static com.android.server.backup.UserBackupManagerService.BACKUP_METADATA_FILENAME;
import static com.android.server.backup.UserBackupManagerService.CROSS_PLATFORM_MANIFEST_FILENAME;
import static com.android.server.backup.crossplatform.PlatformConfigParser.PLATFORM_IOS;
import static com.android.server.backup.internal.BackupHandler.MSG_RESTORE_OPERATION_TIMEOUT;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ApplicationThreadConstants;
import android.app.IBackupAgent;
import android.app.backup.BackupAgent;
import android.app.backup.BackupAnnotations;
import android.app.backup.BackupAnnotations.BackupDestination;
import android.app.backup.BackupManagerMonitor;
import android.app.backup.FullBackup;
import android.app.backup.FullBackup.BackupScheme.PlatformSpecificParams;
import android.app.backup.IBackupManagerMonitor;
import android.app.backup.IFullBackupRestoreObserver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.PackageManagerInternal;
import android.content.pm.Signature;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.provider.Settings;
import android.system.OsConstants;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.backup.BackupAgentTimeoutParameters;
import com.android.server.backup.BackupRestoreTask;
import com.android.server.backup.FileMetadata;
import com.android.server.backup.Flags;
import com.android.server.backup.OperationStorage;
import com.android.server.backup.OperationStorage.OpType;
import com.android.server.backup.UserBackupManagerService;
import com.android.server.backup.crossplatform.CrossPlatformManifest;
import com.android.server.backup.utils.BackupEligibilityRules;
import com.android.server.backup.utils.BackupManagerMonitorEventSender;
import com.android.server.backup.utils.BytesReadListener;
import com.android.server.backup.utils.FullBackupRestoreObserverUtils;
import com.android.server.backup.utils.TarBackupReader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Full restore engine, used by transport-based full restore for restoring data for a single app.
 */
public class FullRestoreEngine extends RestoreEngine {

    private final UserBackupManagerService mBackupManagerService;
    private final OperationStorage mOperationStorage;
    private final int mUserId;

    // Task in charge of monitoring timeouts
    private final BackupRestoreTask mMonitorTask;

    private final IBackupManagerMonitor mMonitor;

    private IBackupAgent mAgent;

    private final PackageInfo mPackageInfo;

    private ApplicationInfo mAppInfo;

    private boolean mShouldRestorePackage;

    // Whether the package has been cleared yet.
    private boolean mHasPackageDataBeenCleared;

    // Working buffer
    private final byte[] mBuffer;

    // Pipes for moving data
    private ParcelFileDescriptor[] mPipes = null;
    private final Object mPipesLock = new Object();

    // Widget blob to be restored out-of-band
    private byte[] mWidgetData = null;

    private int mTransportFlags = 0;
    private long mAppVersion;
    private String mContentVersion = "";

    private final int mEphemeralOpToken;

    private final BackupAgentTimeoutParameters mAgentTimeoutParameters;

    @GuardedBy("mPipesLock")
    private boolean mPipesClosed;

    private final BackupEligibilityRules mBackupEligibilityRules;

    private FileMetadata mReadOnlyParent = null;

    private final BackupManagerMonitorEventSender mBackupManagerMonitorEventSender;

    public FullRestoreEngine(
            UserBackupManagerService backupManagerService,
            OperationStorage operationStorage,
            BackupRestoreTask monitorTask,
            IBackupManagerMonitor monitor,
            PackageInfo packageInfo,
            int ephemeralOpToken,
            BackupEligibilityRules backupEligibilityRules) {
        mBackupManagerService = backupManagerService;
        mOperationStorage = operationStorage;
        mEphemeralOpToken = ephemeralOpToken;
        mMonitorTask = monitorTask;
        mMonitor = monitor;
        mBackupManagerMonitorEventSender = new BackupManagerMonitorEventSender(monitor);
        mPackageInfo = Objects.requireNonNull(packageInfo, "Package to restore cannot be null");
        mAgentTimeoutParameters =
                Objects.requireNonNull(
                        backupManagerService.getAgentTimeoutParameters(),
                        "Timeout parameters cannot be null");
        mUserId = backupManagerService.getUserId();
        mBackupEligibilityRules = backupEligibilityRules;
        mAppInfo = mPackageInfo.applicationInfo;

        if (Flags.enableMaxSizeWritesToPipes()) {
            // Linux pipe capacity (buffer size) is 16 pages where each page is 4KB
            mBuffer = new byte[64 * 1024]; // 64KB
        } else {
            mBuffer = new byte[32 * 1024];
        }
    }

    @VisibleForTesting
    FullRestoreEngine(UserBackupManagerService backupManagerService) {
        mBackupManagerService = backupManagerService;

        mEphemeralOpToken = 0;
        mUserId = 0;
        mBackupEligibilityRules = null;
        mAgentTimeoutParameters = null;
        mBuffer = null;
        mOperationStorage = null;
        mMonitor = null;
        mMonitorTask = null;
        mPackageInfo = null;
        mAppInfo = null;
        mBackupManagerMonitorEventSender = null;
    }

    public IBackupAgent getAgent() {
        return mAgent;
    }

    public byte[] getWidgetData() {
        return mWidgetData;
    }

    /** Reads the next file from the TAR stream and attempts to restore it. */
    public void restoreOneFile(InputStream instream) {
        if (!isRunning()) {
            Slog.w(TAG, "Restore engine used after halting");
            return;
        }

        TarBackupReader tarBackupReader = new TarBackupReader(
                instream, bytesRead -> {}, mMonitor);

        FileMetadata info;
        try {
            if (DEBUG) {
                Slog.v(TAG, "Reading tar header for restoring file");
            }
            info = tarBackupReader.readTarHeaders();

            if (info == null) {
                if (DEBUG) {
                    Slog.i(TAG, "No [more] data for this package; tearing down");
                }
                tearDownPipes();
                setRunning(false);
                return;
            }

            if (DEBUG) {
                info.dump();
            }

            final String pkg = info.packageName;
            if (!pkg.equals(mPackageInfo.packageName)) {
                logBMMEvent(
                        BackupManagerMonitor
                                .LOG_EVENT_ID_RESTORE_DATA_DOES_NOT_BELONG_TO_PACKAGE,
                        mPackageInfo);
                Slog.w(TAG, "Expected data for " + mPackageInfo + " but saw " + pkg);
                setResult(RestoreEngine.TRANSPORT_FAILURE);
                setRunning(false);
                return;
            }

            if (info.path.equals(BACKUP_MANIFEST_FILENAME)) {
                Signature[] signatures =
                        tarBackupReader.readAppManifestAndReturnSignatures(info);
                // readAppManifestAndReturnSignatures() will have extracted the version from
                // the manifest; save it to pass to the agent during restore.
                mAppVersion = info.version;
                PackageManagerInternal pmi =
                        LocalServices.getService(PackageManagerInternal.class);
                RestorePolicy restorePolicy = tarBackupReader.chooseRestorePolicy(
                                mBackupManagerService.getPackageManager(),
                                /* allowApks= */ false,
                                info,
                                signatures,
                                pmi,
                                mUserId,
                                mBackupEligibilityRules,
                                mBackupManagerService.getContext());

                // ACCEPT_IF_APK is not a valid policy for full restore.
                if (restorePolicy == null || restorePolicy == RestorePolicy.ACCEPT_IF_APK) {
                    Slog.e(TAG, "Invalid policy from manifest");
                    setResult(RestoreEngine.TRANSPORT_FAILURE);
                    setRunning(false);
                    return;
                }
                if (restorePolicy == RestorePolicy.IGNORE) {
                    setRunning(false);
                    return;
                }
                mShouldRestorePackage = true;
                // We've read only the manifest content itself at this point,
                // so consume the footer before looping around to the next
                // input file
                tarBackupReader.skipTarPadding(info.size);
            } else if (Flags.enableCrossPlatformTransfer()
                    && info.path.equals(CROSS_PLATFORM_MANIFEST_FILENAME)) {
                // We start by reading the manifest content so we consume the data before doing
                // any further checks.
                CrossPlatformManifest manifest =
                        tarBackupReader.readCrossPlatformManifest(info);
                if (mBackupEligibilityRules.getBackupDestination()
                        == BackupDestination.CROSS_PLATFORM_TRANSFER) {
                    PlatformSpecificParams params =
                            findValidPlatformSpecificParams(
                                    info.packageName, manifest, mBackupEligibilityRules);
                    if (params == null) {
                        Slog.w(
                                TAG,
                                "No source declared platform-specific params found that match"
                                        + " the target app");
                    } else {
                        mShouldRestorePackage = true;
                        mTransportFlags |= BackupAgent.FLAG_CROSS_PLATFORM_DATA_TRANSFER_IOS;
                        mContentVersion = params.getContentVersion();
                    }
                }

                // We've read only the manifest content itself at this point,
                // so consume the footer before looping around to the next
                // input file
                tarBackupReader.skipTarPadding(info.size);
            } else if (info.path.equals(BACKUP_METADATA_FILENAME)) {
                // Metadata blobs!
                tarBackupReader.readMetadata(info);

                // The following only exist because we want to keep refactoring as safe as
                // possible, without changing too much.
                // TODO: Refactor, so that there are no funny things like this.
                // This is read during TarBackupReader.readMetadata().
                mWidgetData = tarBackupReader.getWidgetData();

                tarBackupReader.skipTarPadding(info.size);
            } else {

                if (!mShouldRestorePackage) {
                    setRunning(false);
                    return;
                }

                // Non-manifest, so it's actual file data.  Is this a package
                // we're ignoring?
                boolean okay = mAppInfo != null;

                // Is it a *file* we need to drop or is it not a canonical path?
                if (!isRestorableFile(info) || !isCanonicalFilePath(info.path)) {
                    okay = false;
                }

                // If the policy is satisfied, go ahead and set up to pipe the
                // data to the agent.
                if (DEBUG && okay && mAgent != null) {
                    Slog.i(TAG, "Reusing existing agent instance");
                }
                if (okay && mAgent == null) {
                    if (DEBUG) {
                        Slog.d(TAG, "Need to launch agent for " + pkg);
                    }

                    try {
                        // If we haven't sent any data to this app yet, we probably
                        // need to clear it first. Check that.
                        if (!mHasPackageDataBeenCleared) {
                            // Apps with their own backup agents are responsible for coherently
                            // managing a full restore.
                            // In some rare cases they can't, especially in case of deferred
                            // restore. In this case check whether this app should be forced to
                            // clear up.
                            // TODO: Fix this properly with manifest parameter.
                            boolean forceClear =
                                    shouldForceClearAppDataOnFullRestore(
                                            mAppInfo.packageName);
                            if (mAppInfo.backupAgentName == null || forceClear) {
                                Slog.d(TAG, "Clearing app data preparatory to full restore");
                                mBackupManagerService.clearApplicationDataBeforeRestore(pkg);
                            } else {
                                if (DEBUG) {
                                    Slog.d(
                                            TAG,
                                            "backup agent ("
                                                    + mAppInfo.backupAgentName
                                                    + ") => no clear");
                                }
                            }
                            mHasPackageDataBeenCleared = true;
                        } else {
                            if (DEBUG) {
                                Slog.d(
                                        TAG,
                                        "We've initialized this app already; no clear "
                                                + "required");
                            }
                        }

                        // All set; now set up the IPC and launch the agent
                        setUpPipes();
                        mAgent = bindToAgent();
                    } catch (IOException e) {
                        // fall through to error handling
                    }

                    if (mAgent == null) {
                        logBMMEvent(
                                BackupManagerMonitor
                                        .LOG_EVENT_ID_UNABLE_TO_CREATE_AGENT_FOR_RESTORE,
                                mPackageInfo);
                        Slog.e(TAG, "Unable to create agent for " + pkg);
                        okay = false;
                        tearDownPipes();

                        setResult(RestoreEngine.TARGET_FAILURE);
                        setRunning(false);
                        return;
                    }
                }

                if (shouldSkipReadOnlyDir(info)) {
                    // b/194894879: We don't support restore of read-only dirs.
                    okay = false;
                }

                // At this point we have an agent ready to handle the full
                // restore data as well as a pipe for sending data to
                // that agent.  Tell the agent to start reading from the
                // pipe.
                if (okay) {
                    boolean agentSuccess = true;
                    long toCopy = info.size;
                    final long timeout =
                        mAgentTimeoutParameters.getRestoreAgentTimeoutMillis(mAppInfo.uid);
                    try {
                        mBackupManagerService.prepareOperationTimeout(
                                mEphemeralOpToken, timeout, mMonitorTask, OpType.RESTORE_WAIT);

                        if (DEBUG) {
                            Slog.d(TAG, "Invoking agent to restore file " + info.path);
                        }

                        // fire up the app's agent listening on the socket.  If
                        // the agent is running in the system process we can't
                        // just invoke it asynchronously, so we provide a thread
                        // for it here.
                        if (mAppInfo.processName.equals("system")) {
                            Slog.d(TAG, "system process agent - spinning a thread");
                            RestoreFileRunnable runner =
                                    new RestoreFileRunnable(
                                            mBackupManagerService,
                                            mAgent,
                                            info,
                                            mPipes[0],
                                            mEphemeralOpToken);
                            new Thread(runner, "restore-sys-runner").start();
                        } else {
                            mAgent.doRestoreFile(
                                    mPipes[0],
                                    info.size,
                                    info.type,
                                    info.domain,
                                    info.path,
                                    info.mode,
                                    info.mtime,
                                    mEphemeralOpToken,
                                    mBackupManagerService.getBackupManagerBinder(),
                                    mAppVersion,
                                    mTransportFlags,
                                    mContentVersion);
                        }
                    } catch (RemoteException e) {
                        // whoops, remote entity went away.  We'll eat the content
                        // ourselves, then, and not copy it over.
                        logBMMEvent(
                                BackupManagerMonitor
                                        .LOG_EVENT_ID_AGENT_CRASHED_BEFORE_RESTORE_DATA_IS_SENT,
                                mPackageInfo);
                        Slog.e(TAG, "Agent crashed during full restore");
                        agentSuccess = false;
                        okay = false;
                    }

                    // Copy over the data if the agent is still good
                    if (okay) {
                        if (DEBUG) {
                            Slog.v(TAG, "  copying to restore agent: " + toCopy + " bytes");
                        }
                        boolean pipeOkay = true;
                        FileOutputStream pipe =
                                new FileOutputStream(mPipes[1].getFileDescriptor());
                        while (toCopy > 0) {
                            int toRead =
                                    (toCopy > mBuffer.length) ? mBuffer.length : (int) toCopy;
                            int nRead = instream.read(mBuffer, 0, toRead);
                            if (nRead <= 0) {
                                break;
                            }
                            toCopy -= nRead;

                            // send it to the output pipe as long as things
                            // are still good
                            if (pipeOkay) {
                                try {
                                    pipe.write(mBuffer, 0, nRead);
                                } catch (IOException e) {
                                    Slog.e(
                                            TAG,
                                            "Failed to write to restore pipe: "
                                                    + e.getMessage());
                                    logBMMEvent(
                                            BackupManagerMonitor.LOG_EVENT_ID_FAILED_TO_SEND_DATA_TO_AGENT_DURING_RESTORE,
                                            mPackageInfo);
                                    pipeOkay = false;
                                }
                            }
                        }

                        // done sending that file!  Now we just need to consume
                        // the delta from info.size to the end of block.
                        tarBackupReader.skipTarPadding(info.size);

                        // and now that we've sent it all, wait for the remote
                        // side to acknowledge receipt
                        agentSuccess = mBackupManagerService.waitUntilOperationComplete(
                                mEphemeralOpToken);
                    }

                    // okay, if the remote end failed at any point, deal with
                    // it by ignoring the rest of the restore on it
                    if (!agentSuccess) {
                        logBMMEvent(
                                BackupManagerMonitor.LOG_EVENT_ID_AGENT_FAILURE_DURING_RESTORE,
                                mPackageInfo);
                        Slog.w(TAG, "Agent failure restoring " + pkg + "; ending restore");
                        mBackupManagerService
                                .getBackupHandler()
                                .removeMessages(MSG_RESTORE_OPERATION_TIMEOUT);
                        tearDownPipes();
                        tearDownAgent(mAppInfo);

                        setResult(RestoreEngine.TARGET_FAILURE);
                        setRunning(false);
                        return;
                    }
                }

                // an explicitly dropped file: skip to the next stream entry by reading and
                // discarding this file.
                if (!okay) {
                    if (DEBUG) {
                        Slog.d(TAG, "[discarding file content]");
                    }
                    long bytesToConsume = (info.size + 511) & ~511;
                    while (bytesToConsume > 0) {
                        int toRead =
                                (bytesToConsume > mBuffer.length)
                                        ? mBuffer.length
                                        : (int) bytesToConsume;
                        long nRead = instream.read(mBuffer, 0, toRead);
                        if (nRead <= 0) {
                            break;
                        }
                        bytesToConsume -= nRead;
                    }
                }
            }
        } catch (IOException e) {
            Slog.w(TAG, "io exception on restore socket read: " + e.getMessage());
            logBMMEvent(
                    BackupManagerMonitor.LOG_EVENT_ID_FAILED_TO_READ_DATA_FROM_TRANSPORT,
                    mPackageInfo);
            setResult(RestoreEngine.TRANSPORT_FAILURE);
            tearDownPipes();
            setRunning(false);
        }
    }

    @VisibleForTesting
    boolean shouldSkipReadOnlyDir(FileMetadata info) {
        if (isValidParent(mReadOnlyParent, info)) {
            // This file has a read-only parent directory, we shouldn't
            // restore it.
            return true;
        } else {
            // We're now in a different branch of the file tree, update the parent
            // value.
            if (isReadOnlyDir(info)) {
                // Current directory is read-only. Remember it so that we can skip all
                // of its contents.
                mReadOnlyParent = info;
                Slog.w(
                        TAG,
                        "Skipping restore of "
                                + info.path
                                + " and its contents as "
                                + "read-only dirs are currently not supported.");
                return true;
            } else {
                mReadOnlyParent = null;
            }
        }

        return false;
    }

    private void logBMMEvent(int eventId, PackageInfo pkgInfo) {
        if (Flags.enableIncreasedBmmLoggingForRestoreAtInstall()) {
            mBackupManagerMonitorEventSender.monitorEvent(
                    eventId,
                    pkgInfo,
                    BackupManagerMonitor.LOG_EVENT_CATEGORY_BACKUP_MANAGER_POLICY,
                    mBackupManagerMonitorEventSender.putMonitoringExtra(
                            /* extras= */ null,
                            BackupManagerMonitor.EXTRA_LOG_OPERATION_TYPE,
                            BackupAnnotations.OperationType.RESTORE));
        }
    }

    private static boolean isValidParent(FileMetadata parentDir, @NonNull FileMetadata childDir) {
        return parentDir != null
                && childDir.packageName.equals(parentDir.packageName)
                && childDir.domain.equals(parentDir.domain)
                && childDir.path.startsWith(getPathWithTrailingSeparator(parentDir.path));
    }

    private static String getPathWithTrailingSeparator(String path) {
        return path.endsWith(File.separator) ? path : path + File.separator;
    }

    private static boolean isReadOnlyDir(FileMetadata file) {
        // Check if owner has 'write' bit in the file's mode value (see 'man -7 inode' for details).
        return file.type == BackupAgent.TYPE_DIRECTORY && (file.mode & OsConstants.S_IWUSR) == 0;
    }

    private void setUpPipes() throws IOException {
        synchronized (mPipesLock) {
            mPipes = ParcelFileDescriptor.createPipe();
            mPipesClosed = false;
        }
    }

    private void tearDownPipes() {
        // Teardown might arise from the inline restore processing or from the asynchronous
        // timeout mechanism, and these might race.  Make sure we don't try to close and
        // null out the pipes twice.
        synchronized (mPipesLock) {
            if (!mPipesClosed && mPipes != null) {
                try {
                    mPipes[0].close();
                    mPipes[1].close();

                    mPipesClosed = true;
                } catch (IOException e) {
                    Slog.w(TAG, "Couldn't close agent pipes", e);
                }
            }
        }
    }

    private void tearDownAgent(ApplicationInfo app) {
        if (mAgent != null) {
            mBackupManagerService
                    .getBackupAgentConnectionManager()
                    .unbindAgent(app, /* allowKill= */ true);
            mAgent = null;
        }
    }

    void handleTimeout() {
        tearDownPipes();
        setResult(RestoreEngine.TARGET_FAILURE);
        setRunning(false);
    }

    private boolean isRestorableFile(FileMetadata info) {
        if (mBackupEligibilityRules.getBackupDestination() == BackupDestination.DEVICE_TRANSFER) {
            // Everything is eligible for device-to-device migration.
            return true;
        } else if (Flags.enableCrossPlatformTransfer()
                && mBackupEligibilityRules.getBackupDestination()
                        == BackupDestination.CROSS_PLATFORM_TRANSFER) {
            // Everything is eligible for cross platform transfers.
            return true;
        }

        if (FullBackup.CACHE_TREE_TOKEN.equals(info.domain)) {
            if (DEBUG) {
                Slog.i(TAG, "Dropping cache file path " + info.path);
            }
            return false;
        }

        if (FullBackup.ROOT_TREE_TOKEN.equals(info.domain)) {
            // It's possible this is "no-backup" dir contents in an archive stream
            // produced on a device running a version of the OS that predates that
            // API.  Respect the no-backup intention and don't let the data get to
            // the app.
            if (info.path.startsWith("no_backup/")) {
                if (DEBUG) {
                    Slog.i(TAG, "Dropping no_backup file path " + info.path);
                }
                return false;
            }
        }

        // Otherwise we think this file is good to go
        return true;
    }

    private static boolean isCanonicalFilePath(String path) {
        if (path.contains("..") || path.contains("//")) {
            if (DEBUG) {
                Slog.w(TAG, "Dropping invalid path " + path);
            }
            return false;
        }

        return true;
    }

    /**
     * Returns whether the package is in the list of the packages for which clear app data should be
     * called despite the fact that they have backup agent.
     *
     * <p>The list is read from {@link Settings.Secure#PACKAGES_TO_CLEAR_DATA_BEFORE_FULL_RESTORE}.
     */
    private boolean shouldForceClearAppDataOnFullRestore(String packageName) {
        String packageListString =
                Settings.Secure.getStringForUser(
                        mBackupManagerService.getContext().getContentResolver(),
                        Settings.Secure.PACKAGES_TO_CLEAR_DATA_BEFORE_FULL_RESTORE,
                        mUserId);
        if (TextUtils.isEmpty(packageListString)) {
            return false;
        }

        List<String> packages = Arrays.asList(packageListString.split(";"));
        return packages.contains(packageName);
    }

    private IBackupAgent bindToAgent() {
        return mBackupManagerService
                .getBackupAgentConnectionManager()
                .bindToAgentSynchronous(
                        mAppInfo,
                        ApplicationThreadConstants.BACKUP_MODE_RESTORE_FULL,
                        mBackupEligibilityRules.getBackupDestination());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    PlatformSpecificParams findValidPlatformSpecificParams(
            String pkg,
            @Nullable CrossPlatformManifest manifest,
            BackupEligibilityRules backupEligibilityRules) {
        if (manifest == null) {
            Slog.d(TAG, "No cross-platform manifest found.");
            return null;
        }

        ApplicationInfo targetApp;
        try {
            targetApp = mBackupManagerService
                    .getPackageManager()
                    .getApplicationInfoAsUser(
                            pkg,
                            PackageManager.GET_SIGNING_CERTIFICATES,
                            mUserId);
        } catch (NameNotFoundException e) {
            Slog.d(TAG, "Unable to fetch cross-platform configuration for target app", e);
            return null;
        }

        // Both source and target may specify multiple platform specific params. For us to continue
        // restoring, there should be at least one combination that matches.
        for (PlatformSpecificParams sourceParams : manifest.getPlatformSpecificParams()) {
            for (PlatformSpecificParams targetParams :
                    backupEligibilityRules.getPlatformSpecificParams(targetApp, PLATFORM_IOS)) {
                if (TextUtils.equals(sourceParams.getBundleId(), targetParams.getBundleId())
                        && TextUtils.equals(sourceParams.getTeamId(), targetParams.getTeamId())) {
                    return sourceParams;
                }
            }
        }
        return null;
    }
}
