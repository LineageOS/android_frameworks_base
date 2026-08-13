/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.people.prediction.linkage;

import static com.android.server.people.prediction.utils.Constants.MAX_CONTACTS_TO_FETCH;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.EntityId;
import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.pm.ShortcutInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.DeletedContacts;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LongSparseArray;
import android.util.Patterns;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.utils.Cursor;
import com.android.server.people.prediction.utils.Normalizer;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manages synchronizing Contacts and Launcher Shortcuts to the Entity Linkage database for a
 * specific user.
 *
 * <p>This should be initialized with a user-specific context (e.g. created via {@link
 * Context#createContextAsUser(UserHandle, int)}) to ensure proper user isolation.
 */
public final class EntityLinkageSyncManager {

    private static final String TAG = "EntityLinkageSyncManager";
    private static final Pattern EMAIL_DELIMITER_PATTERN = Pattern.compile("\\.\\.");
    private static final long DEBOUNCE_DELAY_MS = 5000L; // 5 seconds quiet period
    private static final int CONTACT_BATCH_SIZE = 900;

    private static final String[] CONTACT_ID_PROJECTION =
            new String[] {ContactsContract.Contacts._ID};
    private static final String[] CONTACT_PROJECTION =
            new String[] {
                Data.CONTACT_ID, Data.DISPLAY_NAME, Data.MIMETYPE, Phone.NUMBER, Email.ADDRESS
            };
    private static final String[] DELETED_CONTACT_PROJECTION =
            new String[] {DeletedContacts.CONTACT_ID};

    private static final String CONTACTS_SORT_ORDER =
            ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP + " DESC";
    private static final String DATA_SORT_ORDER = Data.CONTACT_ID + " ASC";

    /** Tracks package names whose shortcut snapshots have changed and need synchronization. */
    @GuardedBy("mPendingShortcutPackages")
    private final ArraySet<String> mPendingShortcutPackages = new ArraySet<>();

    private final Context mContext;
    private final Handler mHandler;
    private final EntityLinkageManager mLinkageManager;
    private final Normalizer mNormalizer;
    private final ContactSyncObserver mContactObserver;
    private final ShortcutSyncCallback mShortcutCallback;

    // TODO(b/535313458): Create separate metadata table for tracking last update timestamps.
    // Declared volatile to ensure thread-safe cross-thread visibility
    private volatile long mLastQueryTimestamp;
    private boolean mStarted;

    private final Runnable mContactSyncRunnable;
    private final Runnable mShortcutSyncRunnable;

    public EntityLinkageSyncManager(@NonNull Context context, @NonNull Handler handler) {
        this(context, handler, System.currentTimeMillis());
    }

    public EntityLinkageSyncManager(
            @NonNull Context context, @NonNull Handler handler, long lastQueryTimestamp) {
        this(
                context,
                handler,
                EntityLinkageManager.getInstance(context),
                Normalizer.getInstance(context),
                lastQueryTimestamp);
    }

    @VisibleForTesting
    EntityLinkageSyncManager(
            @NonNull Context context,
            @NonNull Handler handler,
            @NonNull EntityLinkageManager linkageManager,
            @NonNull Normalizer normalizer,
            long lastQueryTimestamp) {
        mContext = context;
        mHandler = handler;
        mLinkageManager = linkageManager;
        mNormalizer = normalizer;
        mContactObserver = new ContactSyncObserver(handler);
        mShortcutCallback = new ShortcutSyncCallback();
        mLastQueryTimestamp = lastQueryTimestamp;

        mContactSyncRunnable =
                () -> {
                    long currentRunTime = System.currentTimeMillis();
                    queryChangedContactsSince(mLastQueryTimestamp);
                    queryDeletedContactsSince(mLastQueryTimestamp);
                    mLastQueryTimestamp = currentRunTime;
                };

        mShortcutSyncRunnable =
                () -> {
                    ArraySet<String> packagesToSync;
                    synchronized (mPendingShortcutPackages) {
                        if (mPendingShortcutPackages.isEmpty()) {
                            return;
                        }
                        packagesToSync = new ArraySet<>(mPendingShortcutPackages);
                        mPendingShortcutPackages.clear();
                    }

                    LauncherApps launcherApps = mContext.getSystemService(LauncherApps.class);
                    if (launcherApps == null) {
                        return;
                    }

                    ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> updatesToWrite =
                            new ArrayMap<>(packagesToSync.size());
                    UserHandle callingUser = UserHandle.of(mContext.getUserId());

                    for (int i = 0; i < packagesToSync.size(); i++) {
                        String packageName = packagesToSync.valueAt(i);
                        ShortcutQuery query = new ShortcutQuery();
                        query.setPackage(packageName);
                        query.setQueryFlags(
                                ShortcutQuery.FLAG_MATCH_DYNAMIC
                                        | ShortcutQuery.FLAG_MATCH_CACHED
                                        | ShortcutQuery.FLAG_MATCH_PINNED
                                        | ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER);

                        List<ShortcutInfo> shortcuts = null;
                        try {
                            shortcuts = launcherApps.getShortcuts(query, callingUser);
                        } catch (Exception e) {
                            Slog.e(TAG, "Failed to query shortcuts for " + packageName, e);
                        }

                        ArrayMap<String, ArraySet<EntityId>> parsedPkgMap = null;
                        if (shortcuts != null && !shortcuts.isEmpty()) {
                            parsedPkgMap = new ArrayMap<>(shortcuts.size());
                            for (ShortcutInfo shortcut : shortcuts) {
                                if (!isValidShortcut(shortcut)) {
                                    continue;
                                }
                                ArraySet<EntityId> memberIds = new ArraySet<>();
                                extractShortcutMemberIds(shortcut, memberIds);
                                if (!memberIds.isEmpty()) {
                                    parsedPkgMap.put(shortcut.getId(), memberIds);
                                }
                            }
                        }
                        updatesToWrite.put(packageName, parsedPkgMap);
                    }

                    mLinkageManager.updateShortcuts(updatesToWrite);
                };
    }

    /**
     * Starts monitoring contact and shortcut updates. This should only be called after the full
     * population
     */
    public void start() {
        if (mStarted) {
            return;
        }

        // Register Contacts observer for this specific user
        mContext.getContentResolver()
                .registerContentObserver(
                        ContactsContract.Contacts.CONTENT_URI,
                        /* notifyForDescendants= */ true,
                        mContactObserver,
                        mContext.getUserId());

        // Register LauncherApps callback
        LauncherApps launcherApps = mContext.getSystemService(LauncherApps.class);
        if (launcherApps != null) {
            launcherApps.registerCallback(mShortcutCallback, mHandler);
        } else {
            Slog.w(TAG, "LauncherApps service not found. Shortcuts will not be synchronized.");
        }

        mStarted = true;
        Slog.i(TAG, "EntityLinkageSyncManager started for user " + mContext.getUserId());
    }

    /** Stops monitoring contact and shortcut updates. */
    public void stop() {
        if (!mStarted) {
            return;
        }
        mContext.getContentResolver().unregisterContentObserver(mContactObserver);

        LauncherApps launcherApps = mContext.getSystemService(LauncherApps.class);
        if (launcherApps != null) {
            launcherApps.unregisterCallback(mShortcutCallback);
        }

        // Cancel any pending runnable callbacks
        mHandler.removeCallbacks(mContactSyncRunnable);
        mHandler.removeCallbacks(mShortcutSyncRunnable);

        // Clear pending shortcut packages
        synchronized (mPendingShortcutPackages) {
            mPendingShortcutPackages.clear();
        }

        mStarted = false;
        Slog.i(TAG, "EntityLinkageSyncManager stopped for user " + mContext.getUserId());
    }

    @VisibleForTesting
    long getLastQueryTimestamp() {
        return mLastQueryTimestamp;
    }

    /** Extracts all member EntityIds from a ShortcutInfo's fields. */
    private void extractShortcutMemberIds(ShortcutInfo shortcut, Set<EntityId> outMemberIds) {

        // 1. Extract from Shortcut ID
        String shortcutId = sanitize(shortcut.getId());
        extractContactMethods(shortcutId, outMemberIds);

        // 2. Extract from Short Label (fall back to Long Label if empty)
        String label = sanitize(shortcut.getShortLabel());
        if (TextUtils.isEmpty(label)) {
            label = sanitize(shortcut.getLongLabel());
        }
        extractContactMethods(label, outMemberIds);

        // 3. Name fallback using labels
        if (!TextUtils.isEmpty(label)) {
            outMemberIds.add(EntityId.name(label));
        }
    }

    /** Parses email addresses and phone numbers out of a source text. */
    private void extractContactMethods(String source, Set<EntityId> outMemberIds) {
        if (TextUtils.isEmpty(source)) {
            return;
        }

        // Split composite shortcut IDs if delimiter matches
        String[] parts = EMAIL_DELIMITER_PATTERN.split(source);
        if (parts.length > 1) {
            for (int i = 1; i < parts.length; i++) {
                String email = mNormalizer.normalizeEmailAddress(parts[i]);
                if (email != null) {
                    outMemberIds.add(EntityId.emailAddress(email));
                }
            }
            return;
        }

        // Regex scan for Emails (first match only)
        Matcher emailMatcher = Patterns.EMAIL_ADDRESS.matcher(source);
        if (emailMatcher.find()) {
            String email = mNormalizer.normalizeEmailAddress(emailMatcher.group());
            if (!TextUtils.isEmpty(email)) {
                outMemberIds.add(EntityId.emailAddress(email));
            }
        }

        // Regex scan for Phone Numbers (first match only)
        Matcher phoneMatcher = Patterns.PHONE.matcher(source);
        if (phoneMatcher.find()) {
            String phone = mNormalizer.normalizePhoneNumberOrUseRaw(phoneMatcher.group());
            if (!TextUtils.isEmpty(phone)) {
                outMemberIds.add(EntityId.phoneNumber(phone));
            }
        }
    }

    private String sanitize(@Nullable CharSequence cs) {
        if (TextUtils.isEmpty(cs)) {
            return "";
        }
        return cs.toString().trim();
    }

    private void queryChangedContactsSince(long sinceTimestamp) {
        // Step 1: Query Contacts table to get IDs of recently updated contacts
        Uri contactsUri = ContactsContract.Contacts.CONTENT_URI;
        String contactsSelection =
                ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP + " >= ?";
        String[] contactsSelectionArgs = new String[] {String.valueOf(sinceTimestamp)};
        Uri contactsUriWithLimit =
                contactsUri
                        .buildUpon()
                        .appendQueryParameter(
                                ContactsContract.LIMIT_PARAM_KEY,
                                String.valueOf(MAX_CONTACTS_TO_FETCH))
                        .build();

        ArraySet<Long> contactIds = new ArraySet<>();

        try (Cursor cursor =
                new Cursor(
                        mContext.getContentResolver()
                                .query(
                                        contactsUriWithLimit,
                                        CONTACT_ID_PROJECTION,
                                        contactsSelection,
                                        contactsSelectionArgs,
                                        CONTACTS_SORT_ORDER))) {
            while (cursor != null && cursor.moveToNext()) {
                Long contactId = cursor.getLongOrNull(ContactsContract.Contacts._ID);
                if (contactId != null) {
                    contactIds.add(contactId);
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query changed contact IDs since " + sinceTimestamp, e);
            return;
        }

        if (contactIds.isEmpty()) {
            return;
        }

        // Step 2: Query Data table and write to DB in batches to bound memory footprint
        int totalContacts = contactIds.size();
        for (int i = 0; i < totalContacts; i += CONTACT_BATCH_SIZE) {
            int batchEnd = Math.min(i + CONTACT_BATCH_SIZE, totalContacts);
            queryAndWriteContactBatch(contactIds, i, batchEnd);
        }
    }

    private void queryAndWriteContactBatch(
            @NonNull ArraySet<Long> contactIds, int startIndex, int endIndex) {
        StringBuilder selectionBuilder = new StringBuilder();
        selectionBuilder.append(Data.CONTACT_ID).append(" IN (");
        for (int i = startIndex; i < endIndex; i++) {
            selectionBuilder.append(contactIds.valueAt(i));
            if (i < endIndex - 1) {
                selectionBuilder.append(",");
            }
        }
        selectionBuilder.append(") AND ").append(Data.DISPLAY_NAME).append(" IS NOT NULL");

        LongSparseArray<ArraySet<EntityId>> batchUpdates = new LongSparseArray<>();

        try (Cursor cursor =
                new Cursor(
                        mContext.getContentResolver()
                                .query(
                                        Data.CONTENT_URI,
                                        CONTACT_PROJECTION,
                                        selectionBuilder.toString(),
                                        /* selectionArgs= */ null,
                                        DATA_SORT_ORDER))) {
            long lastContactId = -1;
            ArraySet<EntityId> fields = null;
            while (cursor != null && cursor.moveToNext()) {
                Long contactId = cursor.getLongOrNull(Data.CONTACT_ID);
                if (contactId == null) {
                    continue;
                }
                if (fields == null || contactId != lastContactId) {
                    fields =
                            batchUpdates.compute(
                                    contactId,
                                    (key, oldValue) ->
                                            oldValue == null ? new ArraySet<>() : oldValue);
                    lastContactId = contactId;
                }

                // Add Display Name
                String name = cursor.getStringOrNull(Data.DISPLAY_NAME);
                if (!TextUtils.isEmpty(name)) {
                    fields.add(EntityId.name(name));
                }

                // Parse MimeType specifics
                String mimetype = cursor.getStringOrNull(Data.MIMETYPE);
                if (Phone.CONTENT_ITEM_TYPE.equals(mimetype)) {
                    String phone =
                            mNormalizer.normalizePhoneNumberOrUseRaw(
                                    cursor.getStringOrNull(Phone.NUMBER));
                    if (phone != null) {
                        fields.add(EntityId.phoneNumber(phone));
                    }
                } else if (Email.CONTENT_ITEM_TYPE.equals(mimetype)) {
                    String email =
                            mNormalizer.normalizeEmailAddress(
                                    cursor.getStringOrNull(Email.ADDRESS));
                    if (email != null) {
                        fields.add(EntityId.emailAddress(email));
                    }
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query changed contact data rows", e);
        }

        if (batchUpdates.size() > 0) {
            mLinkageManager.updateContacts(batchUpdates);
        }
    }

    private void queryDeletedContactsSince(long sinceTimestamp) {
        String selection = DeletedContacts.CONTACT_DELETED_TIMESTAMP + " >= ?";
        String[] selectionArgs = new String[] {String.valueOf(sinceTimestamp)};

        LongSparseArray<ArraySet<EntityId>> deletedContacts = new LongSparseArray<>();
        try (Cursor cursor =
                new Cursor(
                        mContext.getContentResolver()
                                .query(
                                        DeletedContacts.CONTENT_URI,
                                        DELETED_CONTACT_PROJECTION,
                                        selection,
                                        selectionArgs,
                                        /* sortOrder= */ null))) {
            while (cursor != null && cursor.moveToNext()) {
                Long contactId = cursor.getLongOrNull(DeletedContacts.CONTACT_ID);
                if (contactId != null) {
                    deletedContacts.put(contactId, null);
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to query deleted contacts since " + sinceTimestamp, e);
        }

        if (deletedContacts.size() > 0) {
            mLinkageManager.updateContacts(deletedContacts);
        }
    }

    private static boolean isValidShortcut(ShortcutInfo shortcut) {
        return shortcut.isDynamic() || shortcut.isPinned() || shortcut.isCached();
    }

    /** ContentObserver to track modifications/deletes in CP2. */
    private final class ContactSyncObserver extends ContentObserver {

        ContactSyncObserver(Handler handler) {
            super(handler);
        }

        @Override
        public void onChange(boolean selfChange, @Nullable Uri uri, int userId) {
            if (userId != mContext.getUserId()) {
                return;
            }
            mHandler.removeCallbacks(mContactSyncRunnable);
            mHandler.postDelayed(mContactSyncRunnable, DEBOUNCE_DELAY_MS);
        }
    }

    /** Callback helper to track added/updated/removed Shortcuts. */
    private final class ShortcutSyncCallback extends LauncherApps.Callback {

        @Override
        public void onShortcutsChanged(
                @NonNull String packageName,
                @NonNull List<ShortcutInfo> shortcuts,
                @NonNull UserHandle user) {
            if (user.getIdentifier() != mContext.getUserId() || TextUtils.isEmpty(packageName)) {
                return;
            }
            synchronized (mPendingShortcutPackages) {
                mPendingShortcutPackages.add(packageName);
            }
            mHandler.removeCallbacks(mShortcutSyncRunnable);
            mHandler.postDelayed(mShortcutSyncRunnable, DEBOUNCE_DELAY_MS);
        }

        @Override
        public void onPackageRemoved(String packageName, UserHandle user) {
            if (user.getIdentifier() != mContext.getUserId() || TextUtils.isEmpty(packageName)) {
                return;
            }
            synchronized (mPendingShortcutPackages) {
                mPendingShortcutPackages.add(packageName);
            }
            mHandler.removeCallbacks(mShortcutSyncRunnable);
            mHandler.postDelayed(mShortcutSyncRunnable, DEBOUNCE_DELAY_MS);
        }

        @Override
        public void onPackageAdded(String packageName, UserHandle user) {}

        @Override
        public void onPackageChanged(String packageName, UserHandle user) {}

        @Override
        public void onPackagesAvailable(
                String[] packageNames, UserHandle user, boolean replacing) {}

        @Override
        public void onPackagesUnavailable(
                String[] packageNames, UserHandle user, boolean replacing) {}
    }
}
