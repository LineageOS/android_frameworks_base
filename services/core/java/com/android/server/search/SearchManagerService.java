/*
 * Copyright (C) 2007 The Android Open Source Project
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

package com.android.server.search;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.IOnSearchEngineRoleAvailabilityChangedListener;
import android.app.ISearchManager;
import android.app.SearchManager;
import android.app.SearchableInfo;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.permission.flags.Flags;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.content.PackageMonitor;
import com.android.internal.util.CollectionUtils;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.IndentingPrintWriter;
import com.android.internal.util.Preconditions;
import com.android.server.FgThread;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.pm.UserManagerInternal;
import com.android.server.statusbar.StatusBarManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * The search manager service handles the search UI, and maintains a registry of
 * searchable activities.
 */
public class SearchManagerService extends ISearchManager.Stub {
    private static final String TAG = "SearchManagerService";

    private static final String SETTING_SELECTED_SEARCH_ENGINE = "selected_search_engine";

    private final MyPackageMonitor mMyPackageMonitor;

    public static class Lifecycle extends SystemService {
        private SearchManagerService mService;

        public Lifecycle(Context context) {
            super(context);
        }

        @Override
        public void onStart() {
            mService = new SearchManagerService(getContext());
            publishBinderService(Context.SEARCH_SERVICE, mService);
        }

        @Override
        public void onBootPhase(int phase) {
            if (phase == SystemService.PHASE_BOOT_COMPLETED) {
                mService.onBootCompleted();
            }
        }

        @Override
        public void onUserStopped(@NonNull TargetUser user) {
            mService.onCleanupUser(user.getUserIdentifier());
        }
    }

    // Context that the service is running in.
    private final Context mContext;

    // This field is initialized lazily in getSearchables(), and then never modified.
    @GuardedBy("mSearchables")
    private final SparseArray<Searchables> mSearchables = new SparseArray<>();

    @NonNull
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener>>
            mSearchEngineRoleListeners = new SparseArray<>();

    private final UserManagerInternal mUserManagerInternal;

    /**
     * Initializes the Search Manager service in the provided system context.
     * Only one instance of this object should be created!
     *
     * @param context to use for accessing DB, window manager, etc.
     */
    public SearchManagerService(Context context) {
        mContext = context;
        mMyPackageMonitor = new MyPackageMonitor();
        mMyPackageMonitor.register(context, null, UserHandle.ALL, true);
        new GlobalSearchProviderObserver(context.getContentResolver());
        new SearchRoleAvailabilityObserver(FgThread.getHandler());
        mUserManagerInternal = LocalServices.getService(UserManagerInternal.class);
        registerUserRemovedReceiver();
    }

    private void registerUserRemovedReceiver() {
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(Intent.ACTION_USER_REMOVED);
        mContext.registerReceiverForAllUsers(new BroadcastReceiver() {
            @Override
            public void onReceive(@NonNull Context context, @NonNull Intent intent) {
                if (TextUtils.equals(intent.getAction(), Intent.ACTION_USER_REMOVED)) {
                    UserHandle user = intent.getParcelableExtra(
                            Intent.EXTRA_USER, UserHandle.class);
                    onUserRemoved(user.getIdentifier());
                }
            }
        }, intentFilter, null, null);
    }

    private void onUserRemoved(@UserIdInt int userId) {
        synchronized (mLock) {
            RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> listeners =
                    mSearchEngineRoleListeners.get(userId);
            if (listeners != null) {
                listeners.kill();
                mSearchEngineRoleListeners.remove(userId);
            }
        }
    }

    private Searchables getSearchables(int userId) {
        final long token = Binder.clearCallingIdentity();
        try {
            final UserManager um = mContext.getSystemService(UserManager.class);
            if (um.getUserInfo(userId) == null) {
                throw new IllegalStateException("User " + userId + " doesn't exist");
            }
            if (!um.isUserUnlockingOrUnlocked(userId)) {
                throw new IllegalStateException("User " + userId + " isn't unlocked");
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        synchronized (mSearchables) {
            Searchables searchables = mSearchables.get(userId);
            if (searchables == null) {
                searchables = new Searchables(mContext, userId);
                mSearchables.put(userId, searchables);
            }

            searchables.updateSearchableListIfNeeded();
            return searchables;
        }
    }

    private void onCleanupUser(int userId) {
        synchronized (mSearchables) {
            mSearchables.remove(userId);
        }
    }

    /**
     * Refreshes the "searchables" list when packages are added/removed.
     */
    class MyPackageMonitor extends PackageMonitor {
        /**
         * Packages that are appeared, disappeared, or modified for whatever reason.
         */
        private final ArrayList<String> mChangedPackages = new ArrayList<>();

        /**
         * {@code true} if one or more packages that contain {@link SearchableInfo} appeared.
         */
        private boolean mSearchablePackageAppeared = false;

        @Override
        public void onBeginPackageChanges() {
            clearPackageChangeState();
        }

        @Override
        public void onPackageAppeared(String packageName, int reason) {
            if (!mSearchablePackageAppeared) {
                // Check if the new appeared package contains SearchableInfo.
                mSearchablePackageAppeared =
                        hasSearchableForPackage(packageName, getChangingUserId());
            }
            mChangedPackages.add(packageName);
        }

        @Override
        public void onPackageDisappeared(String packageName, int reason) {
            mChangedPackages.add(packageName);
        }

        @Override
        public void onPackageModified(String packageName) {
            mChangedPackages.add(packageName);
        }

        @Override
        public void onFinishPackageChanges() {
            onFinishPackageChangesInternal();
            clearPackageChangeState();
        }

        private void clearPackageChangeState() {
            mChangedPackages.clear();
            mSearchablePackageAppeared = false;
        }

        private boolean hasSearchableForPackage(String packageName, int userId) {
            final List<ResolveInfo> searchList = querySearchableActivities(mContext,
                    new Intent(Intent.ACTION_SEARCH).setPackage(packageName), userId);
            if (!searchList.isEmpty()) {
                return true;
            }

            final List<ResolveInfo> webSearchList = querySearchableActivities(mContext,
                    new Intent(Intent.ACTION_WEB_SEARCH).setPackage(packageName), userId);
            if (!webSearchList.isEmpty()) {
                return true;
            }

            final List<ResolveInfo> globalSearchList = querySearchableActivities(mContext,
                    new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(packageName),
                    userId);
            return !globalSearchList.isEmpty();
        }

        private boolean shouldRebuildSearchableList(@UserIdInt int changingUserId) {
            // This method is guaranteed to be called only on getRegisteredHandler()
            if (mSearchablePackageAppeared) {
                return true;
            }

            ArraySet<String> knownSearchablePackageNames = new ArraySet<>();
            synchronized (mSearchables) {
                Searchables searchables = mSearchables.get(changingUserId);
                if (searchables != null) {
                    knownSearchablePackageNames = searchables.getKnownSearchablePackageNames();
                }
            }

            final int numOfPackages = mChangedPackages.size();
            for (int i = 0; i < numOfPackages; i++) {
                final String packageName = mChangedPackages.get(i);
                if (knownSearchablePackageNames.contains(packageName)) {
                    return true;
                }
            }

            return false;
        }

        private void onFinishPackageChangesInternal() {
            final int changingUserId = getChangingUserId();
            if (!shouldRebuildSearchableList(changingUserId)) {
                return;
            }
            synchronized (mSearchables) {
                // Invalidate the searchable list.
                Searchables searchables = mSearchables.get(changingUserId);
                if (searchables != null) {
                    searchables.invalidateSearchableList();
                }
            }

            // Inform all listeners that the list of searchables has been updated.
            Intent intent = new Intent(SearchManager.INTENT_ACTION_SEARCHABLES_CHANGED);
            intent.addFlags(Intent.FLAG_RECEIVER_REPLACE_PENDING
                    | Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT);
            mContext.sendBroadcastAsUser(intent, new UserHandle(changingUserId));
        }
    }

    @NonNull
    static List<ResolveInfo> querySearchableActivities(Context context, Intent searchIntent,
            @UserIdInt int userId) {
        final List<ResolveInfo> activities = context.getPackageManager()
                .queryIntentActivitiesAsUser(searchIntent, PackageManager.GET_META_DATA
                        | PackageManager.MATCH_INSTANT
                        | PackageManager.MATCH_DEBUG_TRIAGED_MISSING, userId);
        return activities;
    }

    class GlobalSearchProviderObserver extends ContentObserver {
        private final ContentResolver mResolver;

        public GlobalSearchProviderObserver(ContentResolver resolver) {
            super(null);
            mResolver = resolver;
            mResolver.registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.SEARCH_GLOBAL_SEARCH_ACTIVITY),
                    false /* notifyDescendants */,
                    this);
        }

        @Override
        public void onChange(boolean selfChange) {
            synchronized (mSearchables) {
                for (int i = 0; i < mSearchables.size(); i++) {
                    mSearchables.valueAt(i).invalidateSearchableList();
                }
            }
            Intent intent = new Intent(SearchManager.INTENT_GLOBAL_SEARCH_ACTIVITY_CHANGED);
            intent.addFlags(Intent.FLAG_RECEIVER_REPLACE_PENDING);
            mContext.sendBroadcastAsUser(intent, UserHandle.ALL);
        }
    }

    private final class SearchRoleAvailabilityObserver extends ContentObserver {
        private final Uri mSearchEngineRoleAvailableUri = Settings.Secure.getUriFor(
                Settings.Secure.SEARCH_ENGINE_ROLE_AVAILABLE);

        SearchRoleAvailabilityObserver(Handler handler) {
            super(handler);
            mContext.getContentResolver().registerContentObserver(
                    mSearchEngineRoleAvailableUri,
                    false /* notifyDescendants */,
                    this,
                    UserHandle.USER_ALL);
        }

        @Override
        public void onChange(boolean selfChange, @NonNull Collection<Uri> uris, int flags,
                @UserIdInt int userId) {
            for (Uri uri : uris) {
                if (Objects.equals(mSearchEngineRoleAvailableUri, uri)) {
                    notifySearchEngineRoleAvailabilityChanged(userId);
                    break;
                }
            }
        }
    }

    //
    // Searchable activities API
    //

    /**
     * Returns the SearchableInfo for a given activity.
     *
     * @param launchActivity The activity from which we're launching this search.
     * @return Returns a SearchableInfo record describing the parameters of the search,
     * or null if no searchable metadata was available.
     */
    @Override
    public SearchableInfo getSearchableInfo(final ComponentName launchActivity) {
        if (launchActivity == null) {
            Log.e(TAG, "getSearchableInfo(), activity == null");
            return null;
        }
        return getSearchables(UserHandle.getCallingUserId()).getSearchableInfo(launchActivity);
    }

    /**
     * Returns a list of the searchable activities that can be included in global search.
     */
    @Override
    public List<SearchableInfo> getSearchablesInGlobalSearch() {
        return getSearchables(UserHandle.getCallingUserId()).getSearchablesInGlobalSearchList();
    }

    @Override
    public List<ResolveInfo> getGlobalSearchActivities() {
        return getSearchables(UserHandle.getCallingUserId()).getGlobalSearchActivities();
    }

    /**
     * Gets the name of the global search activity.
     */
    @Override
    public ComponentName getGlobalSearchActivity() {
        return getSearchables(UserHandle.getCallingUserId()).getGlobalSearchActivity();
    }

    /**
     * Gets the name of the web search activity.
     */
    @Override
    public ComponentName getWebSearchActivity() {
        return getSearchables(UserHandle.getCallingUserId()).getWebSearchActivity();
    }

    @Override
    public void launchAssist(int userHandle, Bundle args) {
        // Currently, visible background users are not allowed to launch assist.(b/332222893)
        // TODO(b/368715893): Consider indirect calls from system service when checking the
        // calling user.
        final int callingUserId = UserHandle.getCallingUserId();
        if (mUserManagerInternal.isVisibleBackgroundFullUser(callingUserId)) {
            throw new SecurityException("Visible background user(u" + callingUserId
                    + ") is not permitted to launch assist.");
        }
        StatusBarManagerInternal statusBarManager =
                LocalServices.getService(StatusBarManagerInternal.class);
        if (statusBarManager != null) {
            statusBarManager.startAssist(args);
        }
    }

    @EnforcePermission(android.Manifest.permission.MANAGE_DEFAULT_SEARCH_ENGINE)
    @Override
    public void setSearchEngineRoleAvailable(boolean available, @UserIdInt int userId) {
        setSearchEngineRoleAvailable_enforcePermission();
        enforceCrossUserPermission(userId, false, "setSearchEngineRoleAvailable");

        final long token = Binder.clearCallingIdentity();
        try {
            boolean currentValue = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.SEARCH_ENGINE_ROLE_AVAILABLE, 0, userId) != 0;
            if (currentValue != available) {
                Settings.Secure.putIntForUser(mContext.getContentResolver(),
                        Settings.Secure.SEARCH_ENGINE_ROLE_AVAILABLE, available ? 1 : 0, userId);
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @EnforcePermission(anyOf = {
            android.Manifest.permission.OBSERVE_ROLE_HOLDERS,
            android.Manifest.permission.MANAGE_ROLE_HOLDERS
    })
    @Override
    public boolean isSearchEngineRoleAvailable(@UserIdInt int userId) {
        isSearchEngineRoleAvailable_enforcePermission();
        enforceCrossUserPermission(userId, false, "isSearchEngineRoleAvailable");

        final long token = Binder.clearCallingIdentity();
        try {
            return Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.SEARCH_ENGINE_ROLE_AVAILABLE, 0, userId) != 0;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @EnforcePermission(android.Manifest.permission.MANAGE_ROLE_HOLDERS)
    @Override
    public String getUserSetupSearchEngineRoleHolder(@UserIdInt int userId) {
        getUserSetupSearchEngineRoleHolder_enforcePermission();
        enforceCrossUserPermission(userId, false, "getUserSetupSearchEngineRoleHolder");

        final long token = Binder.clearCallingIdentity();
        try {
            return Settings.Secure.getStringForUser(mContext.getContentResolver(),
                    Settings.Secure.USER_SETUP_SEARCH_ENGINE, userId);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @EnforcePermission(android.Manifest.permission.MANAGE_DEFAULT_SEARCH_ENGINE)
    @Override
    public void setUserSetupSearchEngineRoleHolder(@Nullable String packageName,
            @UserIdInt int userId) {
        setUserSetupSearchEngineRoleHolder_enforcePermission();
        enforceCrossUserPermission(userId, false, "setUserSetupSearchEngineRoleHolder");

        final long token = Binder.clearCallingIdentity();
        try {
            // If the selected search engine is not in Settings.Secure or the value is different
            // from the provided package, reset the value to the provided package.
            String searchEngine = getUserSetupSearchEngineRoleHolder(userId);
            if (!Objects.equals(searchEngine, packageName)) {
                Slog.i(TAG, "Settings.Secure.USER_SETUP_SEARCH_ENGINE is set to " + packageName);
                Settings.Secure.putStringForUser(mContext.getContentResolver(),
                        Settings.Secure.USER_SETUP_SEARCH_ENGINE, packageName, userId);
            }

            if (!TextUtils.isEmpty(packageName)) {
                RoleManager roleManager = mContext.getSystemService(RoleManager.class);
                roleManager.addRoleHolderAsUser(RoleManager.ROLE_SEARCH_ENGINE, packageName, 0,
                        UserHandle.of(userId), mContext.getMainExecutor(), successful -> {
                            if (successful) {
                                Slog.i(TAG, "Search Engine role holder is set to " + packageName
                                        + " for user " + userId);
                            } else {
                                Slog.w(TAG, "Search Engine role holder failed to be set to "
                                        + packageName + " for user " + userId);
                            }
                        });
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @EnforcePermission(anyOf = {
            android.Manifest.permission.OBSERVE_ROLE_HOLDERS,
            android.Manifest.permission.MANAGE_ROLE_HOLDERS
    })
    @Override
    public void addOnSearchEngineRoleAvailabilityChangedListener(
            @NonNull IOnSearchEngineRoleAvailabilityChangedListener listener,
            @UserIdInt int userId) {
        addOnSearchEngineRoleAvailabilityChangedListener_enforcePermission();
        Objects.requireNonNull(listener, "listener cannot be null");
        enforceCrossUserPermission(userId, true,
                "addOnSearchEngineRoleAvailabilityChangedListener");

        synchronized (mLock) {
            RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> listeners =
                    mSearchEngineRoleListeners.get(userId);
            if (listeners == null) {
                listeners = new RemoteCallbackList<>();
                mSearchEngineRoleListeners.put(userId, listeners);
            }
            listeners.register(listener);
        }
    }

    @EnforcePermission(anyOf = {
            android.Manifest.permission.OBSERVE_ROLE_HOLDERS,
            android.Manifest.permission.MANAGE_ROLE_HOLDERS
    })
    @Override
    public void removeOnSearchEngineRoleAvailabilityChangedListener(
            @NonNull IOnSearchEngineRoleAvailabilityChangedListener listener,
            @UserIdInt int userId) {
        removeOnSearchEngineRoleAvailabilityChangedListener_enforcePermission();
        Objects.requireNonNull(listener, "listener cannot be null");
        enforceCrossUserPermission(userId, true,
                "removeOnSearchEngineRoleAvailabilityChangedListener");

        synchronized (mLock) {
            RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> listeners =
                    mSearchEngineRoleListeners.get(userId);
            if (listeners == null) {
                return;
            }
            listeners.unregister(listener);
        }
    }

    private void notifySearchEngineRoleAvailabilityChanged(@UserIdInt int userId) {
        RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> listeners;
        RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> allUsersListeners;

        synchronized (mLock) {
            listeners = mSearchEngineRoleListeners.get(userId);
            allUsersListeners = mSearchEngineRoleListeners.get(UserHandle.USER_ALL);
        }

        if (listeners != null) {
            notifySearchEngineRoleAvailabilityChangedForListeners(listeners, userId);
        }
        if (allUsersListeners != null) {
            notifySearchEngineRoleAvailabilityChangedForListeners(allUsersListeners, userId);
        }
    }

    private void notifySearchEngineRoleAvailabilityChangedForListeners(
            @NonNull RemoteCallbackList<IOnSearchEngineRoleAvailabilityChangedListener> listeners,
            @UserIdInt int userId) {
        int broadcastCount = listeners.beginBroadcast();
        try {
            for (int i = 0; i < broadcastCount; i++) {
                try {
                    listeners.getBroadcastItem(i).onSearchEngineRoleAvailabilityChanged(userId);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Error calling OnSearchEngineRoleAvailabilityChangedListener", e);
                }
            }
        } finally {
            listeners.finishBroadcast();
        }
    }

    private void enforceCrossUserPermission(@UserIdInt int userId, boolean allowAll,
            @NonNull String message) {
        Preconditions.checkArgument(
                userId >= UserHandle.USER_SYSTEM || (allowAll && userId == UserHandle.USER_ALL),
                "Invalid user %d", userId);
        int callingUid = Binder.getCallingUid();
        int callingUserId = UserHandle.getUserId(callingUid);

        if (callingUserId != userId) {
            mContext.enforceCallingOrSelfPermission(
                    android.Manifest.permission.INTERACT_ACROSS_USERS_FULL, message);
        }
    }

    @Override
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, TAG, pw)) return;

        IndentingPrintWriter ipw = new IndentingPrintWriter(pw, "  ");
        synchronized (mSearchables) {
            for (int i = 0; i < mSearchables.size(); i++) {
                ipw.print("\nUser: ");
                ipw.println(mSearchables.keyAt(i));
                ipw.increaseIndent();
                mSearchables.valueAt(i).dump(fd, ipw, args);
                ipw.decreaseIndent();
            }
        }
    }

    private void onBootCompleted() {
        if (Flags.searchEngineRoleEnabled()) {
            migrateSearchEngineRoleIfNeeded();
            removeUnqualifiedSearchEngineRoleHolder();
            registerAllowlistListenerForSearchEngineRole();
        }
    }

    private void migrateSearchEngineRoleIfNeeded() {
        PackageManager packageManager = mContext.getPackageManager();
        if (!packageManager.isDeviceUpgrading()) {
            return;
        }

        UserManager userManager = mContext.getSystemService(UserManager.class);
        List<UserHandle> users = userManager.getUserHandles(true);

        for (int i = 0; i < users.size(); i++) {
            UserHandle user = users.get(i);
            int userId = user.getIdentifier();
            migrateSearchEngineRoleForUser(userId);
        }
    }

    private void migrateSearchEngineRoleForUser(int userId) {
        boolean alreadyMigrated = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.SEARCH_ENGINE_ROLE_MIGRATED, 0, userId) != 0;
        if (alreadyMigrated) {
            return;
        }

        String selectedSearchEngine = Settings.Secure.getStringForUser(
                mContext.getContentResolver(), SETTING_SELECTED_SEARCH_ENGINE, userId);
        if (!TextUtils.isEmpty(selectedSearchEngine)) {
            Slog.i(TAG, "Migrating selected_search_engine " + selectedSearchEngine
                    + " to Search Engine role for user " + userId);
            // Set USER_SETUP_SEARCH_ENGINE to selectedSearchEngine so we can bypass allowlist
            // restriction and SearchEngineRoleBehavior can use it as the default role holder.
            String searchEngine = getUserSetupSearchEngineRoleHolder(userId);
            if (!Objects.equals(searchEngine, selectedSearchEngine)) {
                Slog.i(TAG, "Settings.Secure.USER_SETUP_SEARCH_ENGINE is set to "
                        + selectedSearchEngine);
                Settings.Secure.putStringForUser(mContext.getContentResolver(),
                        Settings.Secure.USER_SETUP_SEARCH_ENGINE, selectedSearchEngine, userId);
            }

            // If selected_search_engine is set in Settings, unconditionally enable the search
            // engine role.
            setSearchEngineRoleAvailable(true, userId);
        }

        Settings.Secure.putIntForUser(mContext.getContentResolver(),
                Settings.Secure.SEARCH_ENGINE_ROLE_MIGRATED, 1, userId);
    }

    private void registerAllowlistListenerForSearchEngineRole() {
        AllowlistManager allowlistManager = mContext.getSystemService(AllowlistManager.class);
        AllowlistRequest allowlistRequest =
                new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE, Bundle.EMPTY);

        allowlistManager.addOnAllowlistChangedListener(allowlistRequest, FgThread.getExecutor(),
                request -> {
                    if (request.getAllowlistId() != AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE) {
                        return;
                    }
                    removeUnqualifiedSearchEngineRoleHolder();
                });
    }

    private void removeUnqualifiedSearchEngineRoleHolder() {
        AllowlistManager allowlistManager = mContext.getSystemService(AllowlistManager.class);
        RoleManager roleManager = mContext.getSystemService(RoleManager.class);
        UserManager userManager = mContext.getSystemService(UserManager.class);
        List<UserHandle> users = userManager.getUserHandles(true);

        for (int i = 0; i < users.size(); i++) {
            UserHandle user = users.get(i);
            int userId = user.getIdentifier();
            String userSetupRoleHolder = getUserSetupSearchEngineRoleHolder(userId);
            String roleHolder = CollectionUtils.firstOrNull(roleManager.getRoleHoldersAsUser(
                    RoleManager.ROLE_SEARCH_ENGINE, user));

            // Remove current role holder if it's no longer in the allowlist, unless it's the same
            // as the user setup role holder.
            if (roleHolder == null || Objects.equals(roleHolder, userSetupRoleHolder)) {
                continue;
            }

            Bundle requestData = new Bundle();
            requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
            requestData.putParcelable(AllowlistManager.REQUEST_KEY_USER, user);

            ArrayList<SignedPackage> filterPackages = new ArrayList<>();
            filterPackages.add(new SignedPackage(roleHolder, null));
            requestData.putParcelableArrayList(AllowlistManager.REQUEST_KEY_FILTER_PACKAGES,
                    filterPackages);
            AllowlistRequest request = new AllowlistRequest(
                    AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE, requestData);

            allowlistManager.queryAllowlist(request, FgThread.getExecutor(), response -> {
                if (response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                    Slog.w(TAG, "Failed to query AllowlistManager: " + response.getStatus());
                    return;
                }
                ArrayList<SignedPackageWithMetadata> allowedPackages =
                        response.getData().getParcelableArrayList(
                                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                                SignedPackageWithMetadata.class);

                if (CollectionUtils.isEmpty(allowedPackages)) {
                    roleManager.removeRoleHolderAsUser(RoleManager.ROLE_SEARCH_ENGINE, roleHolder,
                            0, user, FgThread.getExecutor(), successful -> {
                                if (successful) {
                                    Slog.i(TAG, "Removed search engine role holder "
                                            + roleHolder
                                            + " for user " + userId
                                            + " as it is not in allowlist");
                                } else {
                                    Slog.w(TAG,
                                            "Failed to remove search engine role "
                                                    + "holder "
                                                    + roleHolder + " for user "
                                                    + userId);
                                }
                            });
                }
            });
        }
    }
}
