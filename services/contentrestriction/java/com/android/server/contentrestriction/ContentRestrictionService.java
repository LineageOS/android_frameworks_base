/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.contentrestriction;

import static android.Manifest.permission.BYPASS_ROLE_QUALIFICATION;
import static android.Manifest.permission.INTERACT_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_ROLE_HOLDERS;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static com.android.internal.util.Preconditions.checkCallAuthorization;

import static android.app.contentsafety.ContentClassificationResult.TYPE_ALLOWED;
import static android.app.contentsafety.ContentClassificationResult.TYPE_BLOCKED;
import static android.app.contentsafety.ContentClassificationResult.TYPE_UNCLASSIFIED;
import static android.app.contentsafety.ContentClassificationResult.TYPE_WARNING;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.UserIdInt;
import android.app.contentsafety.ClassifiableContent;
import android.app.contentsafety.ContentClassificationResult;
import android.app.contentsafety.ContentSafetyManager;
import android.app.contentsafety.IContentRestrictionService;
import android.app.contentsafety.IContentSafetyCallback;
import android.app.role.OnRoleHoldersChangedListener;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.LocusId;
import android.content.pm.UserInfo;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.contentsafety.IContentSafetyAppService;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LruCache;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.ContentSafetyDialogActivity;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.IndentingPrintWriter;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.appbinding.AppBindingService;
import com.android.server.appbinding.AppServiceConnection;
import com.android.server.appbinding.finders.ContentSafetyAppServiceFinder;
import com.android.server.pm.UserManagerInternal;

import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import libcore.io.IoUtils;

/** System service for handling content restrictions. */
public class ContentRestrictionService extends IContentRestrictionService.Stub {

    private static final String TAG = "ContentRestrictionService";
    private static final long TOTAL_CLASSIFICATION_TIMEOUT_MS = 5000;
    @VisibleForTesting static final long CONNECTION_TIMEOUT_MS = 1000;
    private static final int MAX_CACHE_SIZE = 100;
    private static final int MULTIPLEXING_READ_BUFFER_SIZE = 1024;
    private static final int MAX_CONCURRENT_MULTIPLEX_TASKS = 100;

    private final Executor mStreamCopyExecutor = Executors.newCachedThreadPool();

    @GuardedBy("mLock")
    @VisibleForTesting
    final List<StreamMultiplexer> mActiveMultiplexers = new ArrayList<>();

    private final Context mContext;
    private final AppBindingService mAppBindingService;
    private final RoleManager mRoleManager;
    private final UserManagerInternal mUserManagerInternal;
    private final RoleObserver mRoleObserver;
    private final ContentRestrictionSettings mContentRestrictionSettings;
    private final Injector mInjector;

    @GuardedBy("mLock")
    private final LruCache<ClassificationKey, ArrayMap<String, ContentClassificationResult>>
            mClassificationCache = new LruCache<>(MAX_CACHE_SIZE);

    private boolean mAllowBypassingContentSafetySandboxing;
    private boolean mAllowBypassingContentSafetyRoleQualification;

    final ContentRestrictionManagerInternal mInternal = new ContentRestrictionManagerInternalImpl();

    private final Object mLock = new Object();

    @VisibleForTesting
    static class Injector {
        int getCallingUid() {
            return Binder.getCallingUid();
        }
    }

    public ContentRestrictionService(Context context) {
        this(
                context,
                LocalServices.getService(AppBindingService.class),
                context.getSystemService(RoleManager.class),
                LocalServices.getService(UserManagerInternal.class));
    }

    @VisibleForTesting
    ContentRestrictionService(
            Context context,
            AppBindingService appBindingService,
            RoleManager roleManager,
            UserManagerInternal userManagerInternal) {
        this(context, appBindingService, roleManager, userManagerInternal, new Injector());
    }

    @VisibleForTesting
    ContentRestrictionService(
            Context context,
            AppBindingService appBindingService,
            RoleManager roleManager,
            UserManagerInternal userManagerInternal,
            Injector injector) {
        mContext = context;
        mAppBindingService = appBindingService;
        mRoleManager = roleManager;
        mUserManagerInternal = userManagerInternal;
        mInjector = injector;
        mUserManagerInternal.addUserLifecycleListener(new UserLifecycleListener());
        mRoleObserver = new RoleObserver();
        mRoleObserver.register();
        mContentRestrictionSettings = new ContentRestrictionSettings();
        mAllowBypassingContentSafetySandboxing =
                mContext.getResources()
                        .getBoolean(
                                com.android.internal.R.bool
                                        .config_allowBypassingContentSafetySandboxing);
    }

    @Override
    @PermissionManuallyEnforced
    public boolean isContentRestrictionEnabledForUser(@UserIdInt int userId) {
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }
        synchronized (mLock) {
            return mContentRestrictionSettings.getUserData(userId).contentRestrictionEnabled;
        }
    }

    @Override
    @PermissionManuallyEnforced
    public void requestClassification(
            @UserIdInt int userId, ClassifiableContent content, IContentSafetyCallback callback) {
        if (content == null) {
            throw new IllegalArgumentException("Content is null");
        }

        boolean closeFd = true;
        try {
            content.validate();
            if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
                enforcePermission(INTERACT_ACROSS_USERS);
            }
            if (callback == null) {
                return;
            }
            if (!isContentRestrictionEnabledForUser(userId)) {
                dispatchIsContentAllowedCallback(
                        callback,
                        new ContentClassificationResult(
                                content.getId(), ContentClassificationResult.TYPE_UNCLASSIFIED));
                return;
            }

            final String originatingPackageName =
                    mContext.getPackageManager().getNameForUid(Binder.getCallingUid());
            content.setOriginatingPackageName(originatingPackageName);

            Binder.withCleanCallingIdentity(
                    () -> requestClassificationInternal(userId, content, callback));
            closeFd = false;
        } finally {
            if (closeFd) {
                IoUtils.closeQuietly(content.getData());
            }
        }
    }

    private void requestClassificationInternal(
            @UserIdInt int userId, ClassifiableContent content, IContentSafetyCallback callback) {
        final ArraySet<String> holders = new ArraySet<>();
        final List<String> roleHolders =
                mRoleManager.getRoleHoldersAsUser(
                        RoleManager.ROLE_CONTENT_SAFETY, UserHandle.of(userId));
        if (roleHolders != null) {
            holders.addAll(roleHolders);
        }

        if (holders.isEmpty()) {
            dispatchIsContentAllowedCallback(
                    callback, new ContentClassificationResult(content.getId(), TYPE_UNCLASSIFIED));
            IoUtils.closeQuietly(content.getData());
            return;
        }

        final Map<String, ClassifiableContent> packageContentMap;
        if (content.requiresMultiplexing()) {
            StreamMultiplexer multiplexer = new StreamMultiplexer(content, holders, this);
            packageContentMap = multiplexer.multiplex();
        } else {
            packageContentMap = null;
        }

        final Map<String, CompletableFuture<ContentClassificationResult>> packageFutureMap =
                new HashMap<>();
        final List<CompletableFuture<ContentClassificationResult>> futures =
                createTimedFutures(holders, packageFutureMap);

        classifyAsync(userId, content, packageContentMap, packageFutureMap);

        aggregateAndRespond(
                userId, holders, packageFutureMap, futures, content, packageContentMap, callback);
    }

    boolean startMultiplexing(StreamMultiplexer multiplexer) {
        synchronized (mLock) {
            if (mActiveMultiplexers.size() >= MAX_CONCURRENT_MULTIPLEX_TASKS) {
                Slog.w(TAG, "Max concurrent multiplexing tasks reached. Skipping multiplexing.");
                return false;
            }
            mActiveMultiplexers.add(multiplexer);
            try {
                mStreamCopyExecutor.execute(multiplexer);
                return true;
            } catch (Exception e) {
                Slog.e(TAG, "Failed to execute multiplexing task", e);
                mActiveMultiplexers.remove(multiplexer);
                return false;
            }
        }
    }

    void stopMultiplexing(StreamMultiplexer multiplexer) {
        synchronized (mLock) {
            mActiveMultiplexers.remove(multiplexer);
        }
    }

    @VisibleForTesting
    void addActiveMultiplexerForTesting(StreamMultiplexer multiplexer) {
        synchronized (mLock) {
            mActiveMultiplexers.add(multiplexer);
        }
    }

    @VisibleForTesting
    void clearActiveMultiplexersForTesting() {
        synchronized (mLock) {
            mActiveMultiplexers.clear();
        }
    }

    static final class StreamMultiplexer implements Runnable {
        private final ClassifiableContent mOriginalContent;
        private final String mLocusId;
        private final ParcelFileDescriptor mOriginalPfd;
        private final ArraySet<String> mHolders;
        private final ContentRestrictionService mService;
        private final Map<String, ParcelFileDescriptor> mWritePfdMap = new HashMap<>();
        private final List<ParcelFileDescriptor> mReadPfds = new ArrayList<>();
        private final List<ParcelFileDescriptor> mWritePfds = new ArrayList<>();

        StreamMultiplexer(
                ClassifiableContent content,
                ArraySet<String> holders,
                ContentRestrictionService service) {
            mOriginalContent = content;
            mLocusId = content.getId().getId();
            mOriginalPfd = content.getData();
            mHolders = holders;
            mService = service;
        }

        @Nullable
        Map<String, ClassifiableContent> multiplex() {
            final int numHolders = mHolders.size();
            try {
                for (int i = 0; i < numHolders; i++) {
                    ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                    mReadPfds.add(pipe[0]);
                    mWritePfds.add(pipe[1]);
                }
            } catch (IOException e) {
                Slog.e(TAG, "Failed to create pipes for multiplexing");
                cleanupPipes();
                return null;
            }

            final Map<String, ClassifiableContent> packageContentMap = new HashMap<>();
            int idx = 0;
            for (String holder : mHolders) {
                ParcelFileDescriptor readPfd = mReadPfds.get(idx);
                ParcelFileDescriptor writePfd = mWritePfds.get(idx);
                idx++;

                ClassifiableContent.Builder builder =
                        new ClassifiableContent.Builder(
                                mOriginalContent.getId(), mOriginalContent.getMimeType());
                if (mOriginalContent.getUri() != null) {
                    builder.setUri(mOriginalContent.getUri());
                }
                builder.setData(readPfd);
                ClassifiableContent customContent = builder.build();
                customContent.setOriginatingPackageName(
                        mOriginalContent.getOriginatingPackageName());
                packageContentMap.put(holder, customContent);
                mWritePfdMap.put(holder, writePfd);
            }

            if (!mService.startMultiplexing(this)) {
                cleanupPipes();
                IoUtils.closeQuietly(mOriginalPfd);
                return null;
            }

            return packageContentMap;
        }

        private void cleanupPipes() {
            for (ParcelFileDescriptor pfd : mReadPfds) IoUtils.closeQuietly(pfd);
            for (ParcelFileDescriptor pfd : mWritePfds) IoUtils.closeQuietly(pfd);
        }

        @Override
        public void run() {
            try (ParcelFileDescriptor.AutoCloseInputStream is =
                    new ParcelFileDescriptor.AutoCloseInputStream(mOriginalPfd)) {
                Map<String, ParcelFileDescriptor.AutoCloseOutputStream> osMap = new HashMap<>();
                for (Map.Entry<String, ParcelFileDescriptor> entry : mWritePfdMap.entrySet()) {
                    osMap.put(
                            entry.getKey(),
                            new ParcelFileDescriptor.AutoCloseOutputStream(entry.getValue()));
                }
                try {
                    byte[] buffer = new byte[MULTIPLEXING_READ_BUFFER_SIZE];
                    int bytesRead;
                    while ((bytesRead = is.read(buffer)) != -1) {
                        for (var it = osMap.entrySet().iterator(); it.hasNext(); ) {
                            var entry = it.next();
                            try {
                                entry.getValue().write(buffer, 0, bytesRead);
                            } catch (IOException e) {
                                Slog.w(
                                        TAG,
                                        "Failed to write to multiplexed pipe for"
                                                + " package: "
                                                + entry.getKey());
                                IoUtils.closeQuietly(entry.getValue());
                                it.remove();
                            }
                        }
                    }
                } finally {
                    for (var os : osMap.values()) {
                        IoUtils.closeQuietly(os);
                    }
                }
            } catch (IOException e) {
                Slog.e(TAG, "Error in pipe multiplexer loop for locus: " + mLocusId);
            } finally {
                mService.stopMultiplexing(this);
            }
        }

        @Override
        public String toString() {
            return "StreamMultiplexer{locus=" + mLocusId + ", dests=" + mWritePfdMap.keySet() + "}";
        }
    }

    /** Creates a list of futures for tracking classification results from role holders. */
    private List<CompletableFuture<ContentClassificationResult>> createTimedFutures(
            ArraySet<String> holders,
            Map<String, CompletableFuture<ContentClassificationResult>> packageFutureMap) {
        final List<CompletableFuture<ContentClassificationResult>> futures = new ArrayList<>();
        for (String holder : holders) {
            CompletableFuture<ContentClassificationResult> baseFuture = new CompletableFuture<>();
            CompletableFuture<ContentClassificationResult> future =
                    baseFuture
                            .orTimeout(TOTAL_CLASSIFICATION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            .exceptionally(
                                    ex -> {
                                        if (ex instanceof TimeoutException) {
                                            Slog.w(
                                                    TAG,
                                                    "Classification timed out for holder: "
                                                            + holder);
                                        } else {
                                            Slog.e(TAG, "Exception for holder " + holder, ex);
                                        }
                                        return null;
                                    });
            futures.add(future);
            packageFutureMap.put(holder, baseFuture);
        }
        return futures;
    }

    /** Dispatches classification requests to all active role holders asynchronously. */
    private void classifyAsync(
            int userId,
            ClassifiableContent content,
            @Nullable Map<String, ClassifiableContent> packageContentMap,
            Map<String, CompletableFuture<ContentClassificationResult>> packageFutureMap) {
        dispatchContentSafetyAppServiceEvent(
                userId,
                connection -> {
                    if (connection == null) {
                        // No services found.
                        for (CompletableFuture<ContentClassificationResult> f :
                                packageFutureMap.values()) {
                            f.complete(null);
                        }
                        return;
                    }
                    if (!connection.isConnected()) {
                        // AppBindingService timed out waiting for connection.
                        String packageName = connection.getPackageName();
                        CompletableFuture<ContentClassificationResult> f =
                                packageFutureMap.get(packageName);
                        if (f != null) {
                            f.complete(null);
                        }
                        return;
                    }

                    String packageName = connection.getPackageName();
                    CompletableFuture<ContentClassificationResult> future =
                            packageFutureMap.get(packageName);
                    if (future == null) {
                        return;
                    }

                    IContentSafetyAppService service =
                            (IContentSafetyAppService) connection.getServiceBinder();
                    if (service == null) {
                        future.complete(null);
                        return;
                    }

                    ClassifiableContent appContent = content;
                    if (packageContentMap != null) {
                        ClassifiableContent customContent = packageContentMap.get(packageName);
                        if (customContent != null) {
                            appContent = customContent;
                        }
                    }

                    try {
                        service.onClassifyContent(
                                appContent,
                                new IContentSafetyCallback.Stub() {
                                    @Override
                                    @RequiresNoPermission
                                    public void onResult(ContentClassificationResult result) {
                                        future.complete(result);
                                    }

                                    @Override
                                    @RequiresNoPermission
                                    public void onError(int error, String message) {
                                        Slog.w(
                                                TAG,
                                                "App "
                                                        + packageName
                                                        + " failed with error: "
                                                        + message);
                                        future.complete(null);
                                    }
                                });
                    } catch (RemoteException e) {
                        future.complete(null);
                    }
                });
    }

    /** Waits for all futures to complete, aggregates the results, and responds to the callback. */
    private void aggregateAndRespond(
            int userId,
            ArraySet<String> holders,
            Map<String, CompletableFuture<ContentClassificationResult>> packageFutureMap,
            List<CompletableFuture<ContentClassificationResult>> futures,
            ClassifiableContent content,
            @Nullable Map<String, ClassifiableContent> packageContentMap,
            IContentSafetyCallback callback) {
        var unused =
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                        .thenRunAsync(
                                () -> {
                                    final ArrayMap<String, ContentClassificationResult> resultMap =
                                            new ArrayMap<>();
                                    final LocusId locusId = content.getId();
                                    final String callerPackage =
                                            content.getOriginatingPackageName();

                                    int mostRestrictiveResult = TYPE_ALLOWED;

                                    for (String packageName : holders) {
                                        CompletableFuture<ContentClassificationResult> future =
                                                packageFutureMap.get(packageName);
                                        if (future != null) {
                                            ContentClassificationResult result =
                                                    future.getNow(null);
                                            if (result == null) {
                                                result =
                                                        new ContentClassificationResult(
                                                                locusId,
                                                                ContentClassificationResult
                                                                        .TYPE_UNCLASSIFIED);
                                            }
                                            resultMap.put(packageName, result);

                                            if (result.isMoreRestrictiveThan(
                                                    mostRestrictiveResult)) {
                                                mostRestrictiveResult = result.getType();
                                            }
                                        }
                                    }

                                    synchronized (mLock) {
                                        mClassificationCache.put(
                                                new ClassificationKey(
                                                        userId, callerPackage, locusId),
                                                resultMap);
                                    }

                                    dispatchIsContentAllowedCallback(
                                            callback,
                                            new ContentClassificationResult(
                                                    locusId, mostRestrictiveResult));
                                },
                                BackgroundThread.getExecutor())
                        .exceptionally(
                                throwable -> {
                                    Slog.e(
                                            TAG,
                                            "Exception in classification resolution",
                                            throwable);
                                    dispatchIsContentAllowedCallback(
                                            callback,
                                            new ContentClassificationResult(
                                                    content.getId(), TYPE_UNCLASSIFIED));
                                    return null;
                                })
                        .whenComplete(
                                (v, throwable) -> {
                                    IoUtils.closeQuietly(content.getData());
                                    if (packageContentMap != null) {
                                        for (ClassifiableContent cc : packageContentMap.values()) {
                                            IoUtils.closeQuietly(cc.getData());
                                        }
                                    }
                                });
    }

    @Override
    @PermissionManuallyEnforced
    public boolean shouldAllowBypassingContentSafetySandboxingForUser(@UserIdInt int userId) {
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }

        return mAllowBypassingContentSafetySandboxing;
    }

    @Override
    @PermissionManuallyEnforced
    public void setShouldAllowBypassingContentSafetySandboxingForUser(
            @UserIdInt int userId, boolean enabled) {
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }

        enforcePermission(BYPASS_ROLE_QUALIFICATION);
        mAllowBypassingContentSafetySandboxing = enabled;
    }

    @Override
    @EnforcePermission(MANAGE_ROLE_HOLDERS)
    public boolean shouldAllowBypassingContentSafetyRoleQualification() {
        shouldAllowBypassingContentSafetyRoleQualification_enforcePermission();

        if (hasNonTestDefaultUsers()) {
            return false;
        }

        synchronized (mLock) {
            return mAllowBypassingContentSafetyRoleQualification;
        }
    }

    @Override
    @EnforcePermission(BYPASS_ROLE_QUALIFICATION)
    public void setShouldAllowBypassingContentSafetyRoleQualification(boolean enabled) {
        setShouldAllowBypassingContentSafetyRoleQualification_enforcePermission();

        synchronized (mLock) {
            mAllowBypassingContentSafetyRoleQualification = enabled;
        }
    }

    /**
     * Returns true if there are any non-default non-test users.
     *
     * <p>This excludes the system and main user(s) as those users are created by default.
     */
    private boolean hasNonTestDefaultUsers() {
        // Headless system user mode has two default users: system and main/primary users.
        int numOfDefaultUsers = mUserManagerInternal.isHeadlessSystemUserMode() ? 2 : 1;
        List<UserInfo> users =
                mUserManagerInternal.getUsers(
                        UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS);
        return users.stream().filter(user -> !user.isForTesting()).count() > numOfDefaultUsers;
    }

    @Override
    @RequiresNoPermission
    public Intent createContentRestrictedIntent(LocusId locusId) {
        final String callerPackage =
                mContext.getPackageManager().getNameForUid(Binder.getCallingUid());

        return ContentSafetyDialogActivity.createIntent(callerPackage, locusId);
    }

    private boolean isCallerSystem() {
        return UserHandle.isSameApp(mInjector.getCallingUid(), Process.SYSTEM_UID);
    }

    private void enforceCallerIsSystem() {
        checkCallAuthorization(isCallerSystem());
    }

    @Override
    @RequiresNoPermission
    public String getClassifyingPackage(int userId, String callerPackage, LocusId locusId) {
        enforceCallerIsSystem();

        synchronized (mLock) {
            final ArrayMap<String, ContentClassificationResult> results =
                    mClassificationCache.get(new ClassificationKey(userId, callerPackage, locusId));

            if (results != null) {
                String warningPackage = null;
                for (int i = 0; i < results.size(); i++) {
                    ContentClassificationResult result = results.valueAt(i);
                    if (result != null) {
                        int type = result.getType();
                        if (type == TYPE_BLOCKED) {
                            return results.keyAt(i);
                        } else if (type == TYPE_WARNING && warningPackage == null) {
                            warningPackage = results.keyAt(i);
                        }
                    }
                }
                return warningPackage;
            }
        }
        return null;
    }

    private void dispatchIsContentAllowedCallback(
            IContentSafetyCallback callback, ContentClassificationResult result) {
        if (callback == null) {
            return;
        }
        BackgroundThread.getExecutor()
                .execute(
                        () -> {
                            try {
                                callback.onResult(result);
                            } catch (RemoteException e) {
                                // Client died, the service should have logged it.
                            }
                        });
    }

    private void dispatchContentSafetyAppServiceEvent(
            @UserIdInt int userId, @NonNull Consumer<AppServiceConnection> action) {
        mAppBindingService.dispatchAppServiceEvent(
                ContentSafetyAppServiceFinder.class, userId, action, CONNECTION_TIMEOUT_MS);
    }

    private void setContentRestrictionPackagesInternal(
            @UserIdInt int userId,
            @Nullable List<String> packageNames,
            @NonNull String systemEntity) {
        synchronized (mLock) {
            ContentRestrictionUserData data = mContentRestrictionSettings.getUserData(userId);
            if (packageNames == null || packageNames.isEmpty()) {
                data.contentRestrictionPackages.remove(systemEntity);
            } else {
                data.contentRestrictionPackages.put(systemEntity, new ArrayList<>(packageNames));
            }
            data.contentRestrictionEnabled = !data.contentRestrictionPackages.isEmpty();
            mContentRestrictionSettings.saveUserData();
        }
        updateContentRestrictionRoleHolders(userId);
    }

    private void updateContentRestrictionRoleHolders(@UserIdInt int userId) {
        Set<String> allPackages = new HashSet<>();
        synchronized (mLock) {
            ContentRestrictionUserData data = mContentRestrictionSettings.getUserData(userId);
            for (List<String> packages : data.contentRestrictionPackages.values()) {
                allPackages.addAll(packages);
            }
        }

        final UserHandle userHandle = UserHandle.of(userId);
        final List<String> currentPackages =
                mRoleManager.getRoleHoldersAsUser(RoleManager.ROLE_CONTENT_SAFETY, userHandle);

        final Set<String> packagesToAdd = new HashSet<>(allPackages);
        packagesToAdd.removeAll(currentPackages);

        final Set<String> packagesToRemove = new HashSet<>(currentPackages);
        packagesToRemove.removeAll(allPackages);

        for (String packageName : packagesToAdd) {
            mRoleManager.addRoleHolderAsUser(
                    RoleManager.ROLE_CONTENT_SAFETY,
                    packageName,
                    RoleManager.MANAGE_HOLDERS_FLAG_DONT_KILL_APP,
                    userHandle,
                    mContext.getMainExecutor(),
                    successful -> {
                        if (!successful) {
                            Slog.w(TAG, "Failed to add " + packageName + " as role holder");
                        }
                    });
        }

        for (String packageName : packagesToRemove) {
            mRoleManager.removeRoleHolderAsUser(
                    RoleManager.ROLE_CONTENT_SAFETY,
                    packageName,
                    RoleManager.MANAGE_HOLDERS_FLAG_DONT_KILL_APP,
                    userHandle,
                    mContext.getMainExecutor(),
                    successful -> {
                        if (!successful) {
                            Slog.w(TAG, "Failed to remove " + packageName + " as role holder");
                        }
                    });
        }
    }

    private void enforcePermission(String permission) {
        checkCallAuthorization(hasCallingPermission(permission));
    }

    @PermissionManuallyEnforced
    private boolean hasCallingPermission(String permission) {
        return mContext.checkCallingOrSelfPermission(permission) == PERMISSION_GRANTED;
    }

    public static class Lifecycle extends SystemService {
        private final ContentRestrictionService mContentRestrictionService;

        public Lifecycle(@NonNull Context context) {
            super(context);
            mContentRestrictionService = new ContentRestrictionService(context);
        }

        @VisibleForTesting
        Lifecycle(Context context, ContentRestrictionService service) {
            super(context);
            mContentRestrictionService = service;
        }

        @Override
        public void onStart() {
            publishLocalService(
                    ContentRestrictionManagerInternal.class, mContentRestrictionService.mInternal);
            publishBinderService(Context.CONTENT_RESTRICTION_SERVICE, mContentRestrictionService);
        }
    }

    /** Implementation of the local service, API used by other services. */
    private final class ContentRestrictionManagerInternalImpl
            extends ContentRestrictionManagerInternal {
        @Override
        public boolean isContentRestrictionEnabledForUser(@UserIdInt int userId) {
            return ContentRestrictionService.this.isContentRestrictionEnabledForUser(userId);
        }

        @Override
        public void setContentRestrictionPackages(
                @UserIdInt int userId,
                @Nullable List<String> packageNames,
                @NonNull String systemEntity) {
            ContentRestrictionService.this.setContentRestrictionPackagesInternal(
                    userId, packageNames, systemEntity);
        }
    }

    private final class RoleObserver implements OnRoleHoldersChangedListener {
        RoleObserver() {}

        void register() {
            mRoleManager.addOnRoleHoldersChangedListenerAsUser(
                    BackgroundThread.getExecutor(), this, UserHandle.ALL);
        }

        @Override
        public void onRoleHoldersChanged(@NonNull String roleName, @NonNull UserHandle user) {
            if (RoleManager.ROLE_CONTENT_SAFETY.equals(roleName)) {
                updateContentRestrictionRoleHolders(user.getIdentifier());
            }
        }
    }

    /** Deletes content restriction data when the user gets removed. */
    private final class UserLifecycleListener implements UserManagerInternal.UserLifecycleListener {
        @Override
        public void onUserRemoved(UserInfo user) {
            synchronized (mLock) {
                mContentRestrictionSettings.removeUserData(user.id);

                final Map<ClassificationKey, ArrayMap<String, ContentClassificationResult>>
                        snapshot = mClassificationCache.snapshot();
                for (ClassificationKey key : snapshot.keySet()) {
                    if (key.mUserId == user.id) {
                        mClassificationCache.remove(key);
                    }
                }
            }
        }
    }

    @Override
    @PermissionManuallyEnforced
    protected void dump(
            @NonNull FileDescriptor fd, @NonNull PrintWriter printWriter, @Nullable String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, TAG, printWriter)) {
            return;
        }

        try (var pw = new IndentingPrintWriter(printWriter, "  ")) {
            pw.println("ContentRestrictionService state:");
            pw.increaseIndent();

            pw.println(
                    "allowBypassingContentSafetySandboxing: "
                            + mAllowBypassingContentSafetySandboxing);
            pw.println();

            synchronized (mLock) {
                mContentRestrictionSettings.dump(pw);
                pw.println();
                pw.println("Active multiplexing copy tasks (" + mActiveMultiplexers.size() + "):");
                pw.increaseIndent();
                for (StreamMultiplexer multiplexer : mActiveMultiplexers) {
                    pw.println(multiplexer);
                }
                pw.decreaseIndent();
            }
        }
    }

    private static final class ClassificationKey {
        private final int mUserId;
        private final String mCallerPackage;
        private final LocusId mLocusId;

        ClassificationKey(int userId, String callerPackage, LocusId locusId) {
            mUserId = userId;
            mCallerPackage = callerPackage;
            mLocusId = locusId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ClassificationKey)) return false;
            ClassificationKey that = (ClassificationKey) o;
            return mUserId == that.mUserId
                    && Objects.equals(mCallerPackage, that.mCallerPackage)
                    && Objects.equals(mLocusId, that.mLocusId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mUserId, mCallerPackage, mLocusId);
        }
    }
}
