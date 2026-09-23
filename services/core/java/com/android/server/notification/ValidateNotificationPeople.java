/*
* Copyright (C) 2014 The Android Open Source Project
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

package com.android.server.notification;

import static com.android.server.notification.NotificationRecord.CONTACT_LEVEL_NONE;
import static com.android.server.notification.NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT;
import static com.android.server.notification.NotificationRecord.DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS;
import static com.android.server.notification.NotificationRecord.DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.app.Notification;
import android.app.Person;
import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.ContactsContract;
import android.provider.ContactsContract.Contacts;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.LruCache;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import libcore.util.EmptyArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * This {@link NotificationSignalExtractor} attempts to validate
 * people references. Also elevates the priority of real people.
 */
@Hide
public class ValidateNotificationPeople implements NotificationSignalExtractor {
    // Using a shorter log tag since setprop has a limit of 32chars on variable name.
    private static final String TAG = "ValidateNoPeople";
    private static final boolean VERBOSE = Log.isLoggable(TAG, Log.VERBOSE);
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private static final boolean ENABLE_PEOPLE_VALIDATOR = true;
    private static final String SETTING_ENABLE_PEOPLE_VALIDATOR =
            "validate_notification_people_enabled";
    private static final String[] LOOKUP_PROJECTION_NO_COLOR = {
            Contacts._ID, Contacts.LOOKUP_KEY, Contacts.STARRED, Contacts.HAS_PHONE_NUMBER
    };
    private static final String[] LOOKUP_PROJECTION_NO_COLOR_FLAGS = {
            Contacts._ID, Contacts.LOOKUP_KEY, Contacts.STARRED, Contacts.HAS_PHONE_NUMBER,
            Contacts.COLOR
    };
    private static final String[] LOOKUP_PROJECTION_ONLY_COLOR_FLAGS = {
            Contacts._ID, Contacts.LOOKUP_KEY, Contacts.STARRED, Contacts.HAS_PHONE_NUMBER,
            Contacts.COLOR_FLAGS
    };
    private static final String[] LOOKUP_PROJECTION = {
            Contacts._ID, Contacts.LOOKUP_KEY, Contacts.STARRED, Contacts.HAS_PHONE_NUMBER,
            Contacts.COLOR, Contacts.COLOR_FLAGS
    };

    private static final int DEFAULT_COLOR_FLAGS =
            ContactsContract.FLAG_COLOR_ENABLED_FOR_CALLS
                    | ContactsContract.FLAG_COLOR_ENABLED_FOR_MESSAGES;

    @VisibleForTesting
    static String[] getLookupProjection() {
        if (android.app.Flags.messagingLights()) {
            return android.app.Flags.enableIncomingCallLightColors()
                    ? LOOKUP_PROJECTION
                    : LOOKUP_PROJECTION_ONLY_COLOR_FLAGS;
        }
        return android.app.Flags.enableIncomingCallLightColors()
                ? LOOKUP_PROJECTION_NO_COLOR_FLAGS
                : LOOKUP_PROJECTION_NO_COLOR;
    }

    private static final int MAX_PEOPLE = 10;
    private static final int PEOPLE_CACHE_SIZE = 200;

    /** Columns used to look up phone numbers for contacts. */
    @VisibleForTesting
    static final String[] PHONE_LOOKUP_PROJECTION =
            { ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                    ContactsContract.CommonDataKinds.Phone.NUMBER };

    protected boolean mEnabled;
    private Context mBaseContext;

    // maps raw person handle to resolved person object
    private LruCache<String, LookupResult> mPeopleCache;
    private Map<Integer, Context> mUserToContextMap;
    private Handler mHandler;
    private ContentObserver mObserver;
    private int mEvictionCount;
    private NotificationUsageStats mUsageStats;

    @Override
    public void initialize(Context context, NotificationUsageStats usageStats) {
        if (DEBUG) Slog.d(TAG, "Initializing  " + getClass().getSimpleName() + ".");
        mUserToContextMap = new ArrayMap<>();
        mBaseContext = context;
        mUsageStats = usageStats;
        mPeopleCache = new LruCache<>(PEOPLE_CACHE_SIZE);
        mEnabled = ENABLE_PEOPLE_VALIDATOR && 1 == Settings.Global.getInt(
                mBaseContext.getContentResolver(), SETTING_ENABLE_PEOPLE_VALIDATOR, 1);
        if (mEnabled) {
            mHandler = new Handler();
            mObserver = new ContentObserver(mHandler) {
                @Override
                public void onChange(boolean selfChange, Uri uri, int userId) {
                    super.onChange(selfChange, uri, userId);
                    if (DEBUG || mEvictionCount % 100 == 0) {
                        if (VERBOSE) Slog.i(TAG, "mEvictionCount: " + mEvictionCount);
                    }
                    mPeopleCache.evictAll();
                    mEvictionCount++;
                }
            };
            mBaseContext.getContentResolver().registerContentObserver(Contacts.CONTENT_URI, true,
                    mObserver, UserHandle.USER_ALL);
        }
    }

    // For tests: just do the setting of various local variables without actually doing work
    @VisibleForTesting
    protected void initForTests(Context context, NotificationUsageStats usageStats,
            LruCache<String, LookupResult> peopleCache) {
        mUserToContextMap = new ArrayMap<>();
        mBaseContext = context;
        mUsageStats = usageStats;
        mPeopleCache = peopleCache;
        mEnabled = true;
    }

    @Override
    public RankingReconsideration process(NotificationRecord old, NotificationRecord record) {
        if (!mEnabled) {
            if (VERBOSE) Slog.i(TAG, "disabled");
            return null;
        }
        if (record == null || record.getNotification() == null) {
            if (VERBOSE) Slog.i(TAG, "skipping empty notification");
            return null;
        }
        if (record.getUserId() == UserHandle.USER_ALL) {
            if (VERBOSE) Slog.i(TAG, "skipping global notification");
            return null;
        }
        Context context = getContextAsUser(record.getUser());
        if (context == null) {
            if (VERBOSE) Slog.i(TAG, "skipping notification that lacks a context");
            return null;
        }
        return validatePeople(context, record);
    }

    @Override
    public void setConfig(RankingConfig config) {
        // ignore: config has no relevant information yet.
    }

    /**
     * @param extras extras of the notification with EXTRA_PEOPLE populated
     * @param timeoutMs timeout in milliseconds to wait for contacts response
     * @param timeoutAffinity affinity to return when the timeout specified via
     *                        <code>timeoutMs</code> is hit
     */
    public float getContactAffinity(UserHandle userHandle, Bundle extras, int timeoutMs,
            float timeoutAffinity) {
        if (DEBUG) Slog.d(TAG, "checking affinity for " + userHandle);
        if (extras == null) return CONTACT_LEVEL_NONE;
        final String key = Long.toString(System.nanoTime());
        final float[] affinityOut = new float[1];
        Context context = getContextAsUser(userHandle);
        if (context == null) {
            return CONTACT_LEVEL_NONE;
        }
        final PeopleRankingReconsideration prr =
                validatePeople(context, key, extras, null, affinityOut, null, null, null, null);
        float affinity = affinityOut[0];

        if (prr != null) {
            // Perform the heavy work on a background thread so we can abort when we hit the
            // timeout.
            final Semaphore s = new Semaphore(0);
            AsyncTask.THREAD_POOL_EXECUTOR.execute(new Runnable() {
                @Override
                public void run() {
                    prr.work();
                    s.release();
                }
            });

            try {
                if (!s.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
                    Slog.w(TAG, "Timeout while waiting for affinity: " + key + ". "
                            + "Returning timeoutAffinity=" + timeoutAffinity);
                    return timeoutAffinity;
                }
            } catch (InterruptedException e) {
                Slog.w(TAG, "InterruptedException while waiting for affinity: " + key + ". "
                        + "Returning affinity=" + affinity, e);
                return affinity;
            }

            affinity = Math.max(prr.getContactAffinity(), affinity);
        }
        return affinity;
    }

    private Context getContextAsUser(UserHandle userHandle) {
        Context context = mUserToContextMap.get(userHandle.getIdentifier());
        if (context == null) {
            try {
                context = mBaseContext.createPackageContextAsUser("android", 0, userHandle);
                mUserToContextMap.put(userHandle.getIdentifier(), context);
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(TAG, "failed to create package context for lookups", e);
            }
        }
        return context;
    }

    @VisibleForTesting
    protected RankingReconsideration validatePeople(Context context,
            final NotificationRecord record) {
        final String key = record.getKey();
        final Bundle extras = record.getNotification().extras;
        final float[] affinityOut = new float[1];
        final String[] contactColorOut = new String[1];
        final boolean[] enableContactColorForCallsOut = new boolean[1];
        final boolean[] enableContactColorForMessagesOut = new boolean[1];
        ArraySet<String> phoneNumbersOut = new ArraySet<>();
        final PeopleRankingReconsideration rr =
                validatePeople(context, key, extras, record.getPeopleOverride(), affinityOut,
                        contactColorOut, enableContactColorForCallsOut,
                        enableContactColorForMessagesOut, phoneNumbersOut);

        final float affinity = affinityOut[0];
        record.setContactAffinity(affinity);
        record.setContactColor(contactColorOut[0]);
        record.setEnableContactColorForCalls(enableContactColorForCallsOut[0]);
        record.setEnableContactColorForMessages(enableContactColorForMessagesOut[0]);
        if (phoneNumbersOut.size() > 0) {
            record.mergePhoneNumbers(phoneNumbersOut);
        }

        if (rr == null) {
            mUsageStats.registerPeopleAffinity(record, affinity > CONTACT_LEVEL_NONE,
                    affinity == NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT,
                    true /* cached */);
        } else {
            rr.setRecord(record);
        }
        return rr;
    }

    private PeopleRankingReconsideration validatePeople(Context context, String key, Bundle extras,
            List<String> peopleOverride, float[] affinityOut, @Nullable String[] contactColorOut,
            @Nullable boolean[] enableContactColorForCallsOut,
            @Nullable boolean[] enableContactColorForMessagesOut,
            @Nullable ArraySet<String> phoneNumbersOut) {
        float affinity = CONTACT_LEVEL_NONE;
        @ContactsContract.ContactColor String contactColor = null; // Default
        boolean enableContactColorForCalls = DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS;
        boolean enableContactColorForMessages =
                android.app.Flags.messagingLights() && DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES;
        boolean hasContactFlags = false;
        if (extras == null) {
            return null;
        }
        final Set<String> people = new ArraySet<>(peopleOverride);
        final String[] notificationPeople = getExtraPeople(extras);
        if (notificationPeople != null ) {
            people.addAll(Arrays.asList(notificationPeople));
        }

        if (VERBOSE) Slog.i(TAG, "Validating: " + key + " for " + context.getUserId());
        final LinkedList<String> pendingLookups = new LinkedList<>();
        int personIdx = 0;
        for (String handle : people) {
            if (TextUtils.isEmpty(handle)) continue;

            synchronized (mPeopleCache) {
                final String cacheKey = getCacheKey(context.getUserId(), handle);
                LookupResult lookupResult = mPeopleCache.get(cacheKey);
                if (lookupResult == null || lookupResult.isExpired()) {
                    pendingLookups.add(handle);
                } else {
                    if (DEBUG) Slog.d(TAG, "using cached lookupResult");
                }
                if (lookupResult != null) {
                    affinity = Math.max(affinity, lookupResult.getAffinity());

                    // add all phone numbers associated with this lookup result, if they exist
                    // and if requested
                    if (phoneNumbersOut != null) {
                        ArraySet<String> phoneNumbers = lookupResult.getPhoneNumbers();
                        if (phoneNumbers != null && phoneNumbers.size() > 0) {
                            phoneNumbersOut.addAll(phoneNumbers);
                        }
                    }

                    // Colors cannot be "merged" so just pick the first non-default one,
                    // or the flags of the first contact if none have an explicit color.
                    if (contactColor == null
                            && (lookupResult.getColor() != null || !hasContactFlags)) {
                        contactColor = lookupResult.getColor();
                        enableContactColorForCalls =
                                lookupResult.getEnableContactColorForCalls();
                        enableContactColorForMessages =
                                lookupResult.getEnableContactColorForMessages();
                        hasContactFlags = true;
                    }
                }
            }
            if (++personIdx == MAX_PEOPLE) {
                break;
            }
        }

        // record the best available data, so far:
        affinityOut[0] = affinity;
        if (contactColorOut != null) {
            contactColorOut[0] = contactColor;
        }
        if (enableContactColorForCallsOut != null) {
            enableContactColorForCallsOut[0] = enableContactColorForCalls;
        }
        if (enableContactColorForMessagesOut != null) {
            enableContactColorForMessagesOut[0] = enableContactColorForMessages;
        }

        if (pendingLookups.isEmpty()) {
            if (VERBOSE) Slog.i(TAG, "final affinity: " + affinity);
            return null;
        }

        if (DEBUG) Slog.d(TAG, "Pending: future work scheduled for: " + key);
        return new PeopleRankingReconsideration(context, key, pendingLookups);
    }

    @VisibleForTesting
    protected static String getCacheKey(int userId, String handle) {
        return Integer.toString(userId) + ":" + handle;
    }

    public static String[] getExtraPeople(Bundle extras) {
        String[] peopleList = getExtraPeopleForKey(extras, Notification.EXTRA_PEOPLE_LIST);
        String[] legacyPeople = getExtraPeopleForKey(extras, Notification.EXTRA_PEOPLE);
        return combineLists(legacyPeople, peopleList);
    }

    private static String[] combineLists(String[] first, String[] second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        ArraySet<String> people = new ArraySet<>(first.length + second.length);
        for (String person: first) {
            people.add(person);
        }
        for (String person: second) {
            people.add(person);
        }
        return people.toArray(EmptyArray.STRING);
    }

    @Nullable
    private static String[] getExtraPeopleForKey(Bundle extras, String key) {
        Object people = extras.get(key);
        if (people instanceof String[]) {
            return (String[]) people;
        }

        if (people instanceof ArrayList) {
            ArrayList arrayList = (ArrayList) people;

            if (arrayList.isEmpty()) {
                return null;
            }

            if (arrayList.get(0) instanceof String) {
                ArrayList<String> stringArray = (ArrayList<String>) arrayList;
                return stringArray.toArray(new String[stringArray.size()]);
            }

            if (arrayList.get(0) instanceof CharSequence) {
                ArrayList<CharSequence> charSeqList = (ArrayList<CharSequence>) arrayList;
                final int N = charSeqList.size();
                String[] array = new String[N];
                for (int i = 0; i < N; i++) {
                    array[i] = charSeqList.get(i).toString();
                }
                return array;
            }

            if (arrayList.get(0) instanceof Person) {
                ArrayList<Person> list = (ArrayList<Person>) arrayList;
                final int N = list.size();
                String[] array = new String[N];
                for (int i = 0; i < N; i++) {
                    array[i] = list.get(i).resolveToLegacyUri();
                }
                return array;
            }

            return null;
        }

        if (people instanceof String) {
            String[] array = new String[1];
            array[0] = (String) people;
            return array;
        }

        if (people instanceof char[]) {
            String[] array = new String[1];
            array[0] = new String((char[]) people);
            return array;
        }

        if (people instanceof CharSequence) {
            String[] array = new String[1];
            array[0] = ((CharSequence) people).toString();
            return array;
        }

        if (people instanceof CharSequence[]) {
            CharSequence[] charSeqArray = (CharSequence[]) people;
            final int N = charSeqArray.length;
            String[] array = new String[N];
            for (int i = 0; i < N; i++) {
                array[i] = charSeqArray[i].toString();
            }
            return array;
        }

        return null;
    }

    @VisibleForTesting
    protected static class LookupResult {
        private static final long CONTACT_REFRESH_MILLIS = 60 * 60 * 1000;  // 1hr

        private final long mExpireMillis;
        private float mAffinity = CONTACT_LEVEL_NONE;
        private boolean mHasPhone = false;
        private String mPhoneLookupKey = null;
        private ArraySet<String> mPhoneNumbers = new ArraySet<>();
        private @Nullable @ContactsContract.ContactColor String mColor;
        private boolean mEnableContactColorForCalls = DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS;
        private boolean mEnableContactColorForMessages =
                android.app.Flags.messagingLights() && DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES;

        public LookupResult() {
            mExpireMillis = System.currentTimeMillis() + CONTACT_REFRESH_MILLIS;
        }

        public void mergeContact(Cursor cursor) {
            mAffinity = Math.max(mAffinity, NotificationRecord.CONTACT_LEVEL_CONTACT);

            // Contact ID
            int id;
            final int idIdx = cursor.getColumnIndex(Contacts._ID);
            if (idIdx >= 0) {
                id = cursor.getInt(idIdx);
                if (DEBUG) Slog.d(TAG, "contact _ID is: " + id);
            } else {
                id = -1;
                Slog.i(TAG, "invalid cursor: no _ID");
            }

            // Lookup key for potentially looking up contact phone number later
            final int lookupKeyIdx = cursor.getColumnIndex(Contacts.LOOKUP_KEY);
            if (lookupKeyIdx >= 0) {
                mPhoneLookupKey = cursor.getString(lookupKeyIdx);
                if (DEBUG) Slog.d(TAG, "contact LOOKUP_KEY is: " + mPhoneLookupKey);
            } else {
                if (DEBUG) Slog.d(TAG, "invalid cursor: no LOOKUP_KEY");
            }

            // Starred
            final int starIdx = cursor.getColumnIndex(Contacts.STARRED);
            if (starIdx >= 0) {
                boolean isStarred = cursor.getInt(starIdx) != 0;
                if (isStarred) {
                    mAffinity = Math.max(mAffinity,
                            NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT);
                }
                if (DEBUG) Slog.d(TAG, "contact STARRED is: " + isStarred);
            } else {
                if (DEBUG) Slog.d(TAG, "invalid cursor: no STARRED");
            }

            // whether a phone number is present
            final int hasPhoneIdx = cursor.getColumnIndex(Contacts.HAS_PHONE_NUMBER);
            if (hasPhoneIdx >= 0) {
                mHasPhone = cursor.getInt(hasPhoneIdx) != 0;
                if (DEBUG) Slog.d(TAG, "contact HAS_PHONE_NUMBER is: " + mHasPhone);
            } else {
                if (DEBUG) Slog.d(TAG, "invalid cursor: no HAS_PHONE_NUMBER");
            }

            if (android.app.Flags.enableIncomingCallLightColors()) {
                final int colorIdx = cursor.getColumnIndex(Contacts.COLOR);
                if (colorIdx >= 0) {
                    mColor = cursor.getString(colorIdx);
                    if (DEBUG) Slog.d(TAG, "contact COLOR is: " + mColor);
                } else {
                    if (DEBUG) Slog.d(TAG, "invalid cursor: no COLOR");
                }
            }

            if (android.app.Flags.messagingLights()) {
                final int colorFlagsIdx = cursor.getColumnIndex(Contacts.COLOR_FLAGS);
                final int flags;
                if (colorFlagsIdx >= 0 && !cursor.isNull(colorFlagsIdx)) {
                    flags = cursor.getInt(colorFlagsIdx);
                } else {
                    flags = DEFAULT_COLOR_FLAGS;
                }
                mEnableContactColorForCalls =
                        (flags & ContactsContract.FLAG_COLOR_ENABLED_FOR_CALLS) != 0;
                mEnableContactColorForMessages =
                        (flags & ContactsContract.FLAG_COLOR_ENABLED_FOR_MESSAGES) != 0;
                if (DEBUG) Slog.d(TAG, "contact COLOR_FLAGS is: " + flags);
            } else {
                mEnableContactColorForCalls = true;
                mEnableContactColorForMessages = false;
            }
        }

        // Returns the phone lookup key that is cached in this result, or null
        // if the contact has no known phone info.
        public String getPhoneLookupKey() {
            if (!mHasPhone) {
                return null;
            }
            return mPhoneLookupKey;
        }

        // Merge phone numbers found in this lookup and store them in mPhoneNumbers.
        public void mergePhoneNumber(Cursor cursor) {
            final int normalizedNumIdx = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER);
            if (normalizedNumIdx >= 0) {
                mPhoneNumbers.add(cursor.getString(normalizedNumIdx));
            } else {
                if (DEBUG) Slog.d(TAG, "cursor data not found: no NORMALIZED_NUMBER");
            }

            final int numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
            if (numIdx >= 0) {
                mPhoneNumbers.add(cursor.getString(numIdx));
            } else {
                if (DEBUG) Slog.d(TAG, "cursor data not found: no NUMBER");
            }
        }

        public ArraySet<String> getPhoneNumbers() {
            return mPhoneNumbers;
        }

        public @Nullable @ContactsContract.ContactColor String getColor() {
            return mColor;
        }

        public boolean getEnableContactColorForCalls() {
            return mEnableContactColorForCalls;
        }

        public boolean getEnableContactColorForMessages() {
            return mEnableContactColorForMessages;
        }

        @VisibleForTesting
        public void setEnableContactColorForCalls(boolean enable) {
            mEnableContactColorForCalls = enable;
        }

        @VisibleForTesting
        public void setEnableContactColorForMessages(boolean enable) {
            mEnableContactColorForMessages = enable;
        }

        @VisibleForTesting
        protected boolean isExpired() {
            return mExpireMillis < System.currentTimeMillis();
        }

        private boolean isInvalid() {
            return mAffinity == CONTACT_LEVEL_NONE || isExpired();
        }

        public float getAffinity() {
            if (isInvalid()) {
                return CONTACT_LEVEL_NONE;
            }
            return mAffinity;
        }
    }

    @VisibleForTesting
    class PeopleRankingReconsideration extends RankingReconsideration {
        private final LinkedList<String> mPendingLookups;
        private final Context mContext;

        private float mContactAffinity = CONTACT_LEVEL_NONE;
        private ArraySet<String> mPhoneNumbers = null;
        private @Nullable @ContactsContract.ContactColor String mColor;
        private boolean mEnableContactColorForCalls = DEFAULT_ENABLE_CONTACT_COLOR_FOR_CALLS;
        private boolean mEnableContactColorForMessages =
                android.app.Flags.messagingLights() && DEFAULT_ENABLE_CONTACT_COLOR_FOR_MESSAGES;
        private boolean mHasContactFlags = false;
        private NotificationRecord mRecord;

        private PeopleRankingReconsideration(Context context, String key,
                LinkedList<String> pendingLookups) {
            super(key);
            mContext = context;
            mPendingLookups = pendingLookups;
        }

        @Override
        public void work() {
            if (VERBOSE) Slog.i(TAG, "Executing: validation for: " + mKey);
            long timeStartMs = System.currentTimeMillis();
            for (final String handle: mPendingLookups) {
                final String cacheKey = getCacheKey(mContext.getUserId(), handle);
                LookupResult lookupResult;
                boolean cacheHit = false;
                synchronized (mPeopleCache) {
                    lookupResult = mPeopleCache.get(cacheKey);
                    if (lookupResult != null && !lookupResult.isExpired()) {
                        // The name wasn't already added to the cache, no need to retry
                        cacheHit = true;
                    }
                }
                if (!cacheHit) {
                    final Uri uri = Uri.parse(handle);
                    if ("tel".equals(uri.getScheme())) {
                        if (DEBUG) Slog.d(TAG, "checking telephone URI: " + handle);
                        lookupResult = resolvePhoneContact(mContext, uri.getSchemeSpecificPart());
                    } else if ("mailto".equals(uri.getScheme())) {
                        if (DEBUG) Slog.d(TAG, "checking mailto URI: " + handle);
                        lookupResult = resolveEmailContact(mContext, uri.getSchemeSpecificPart());
                    } else if (handle.startsWith(Contacts.CONTENT_LOOKUP_URI.toString())) {
                        if (DEBUG) Slog.d(TAG, "checking lookup URI: " + handle);
                        // only look up phone number if this is a contact lookup uri and thus isn't
                        // already directly a phone number.
                        lookupResult = searchContactsAndLookupNumbers(mContext, uri);
                    } else {
                        lookupResult = new LookupResult();  // invalid person for the cache
                        if (!"name".equals(uri.getScheme())) {
                            Slog.w(TAG, "unsupported URI " + handle);
                        }
                    }
                }
                if (lookupResult != null) {
                    if (!cacheHit) {
                        synchronized (mPeopleCache) {
                            mPeopleCache.put(cacheKey, lookupResult);
                        }
                    }
                    if (DEBUG) {
                        Slog.d(TAG, "lookup contactAffinity is " + lookupResult.getAffinity());
                    }
                    mContactAffinity = Math.max(mContactAffinity, lookupResult.getAffinity());
                    // merge any phone numbers found in this lookup result
                    if (lookupResult.getPhoneNumbers() != null) {
                        if (mPhoneNumbers == null) {
                            mPhoneNumbers = new ArraySet<>();
                        }
                        mPhoneNumbers.addAll(lookupResult.getPhoneNumbers());
                    }
                    if (mColor == null
                            && (lookupResult.getColor() != null || !mHasContactFlags)) {
                        mColor = lookupResult.getColor();
                        mEnableContactColorForCalls =
                                lookupResult.getEnableContactColorForCalls();
                        mEnableContactColorForMessages =
                                lookupResult.getEnableContactColorForMessages();
                        mHasContactFlags = true;
                    }
                } else {
                    if (DEBUG) Slog.d(TAG, "lookupResult is null");
                }
            }
            if (DEBUG) {
                Slog.d(TAG, "Validation finished in " + (System.currentTimeMillis() - timeStartMs) +
                        "ms");
            }

            if (mRecord != null) {
                mUsageStats.registerPeopleAffinity(mRecord, mContactAffinity > CONTACT_LEVEL_NONE,
                        mContactAffinity == CONTACT_LEVEL_STARRED_CONTACT, false /* cached */);
            }
        }

        private static LookupResult resolvePhoneContact(Context context, final String number) {
            Uri phoneUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(number));
            return searchContacts(context, phoneUri);
        }

        private static LookupResult resolveEmailContact(Context context, final String email) {
            Uri numberUri = Uri.withAppendedPath(
                    ContactsContract.CommonDataKinds.Email.CONTENT_LOOKUP_URI,
                    Uri.encode(email));
            return searchContacts(context, numberUri);
        }

        @VisibleForTesting
        static LookupResult searchContacts(Context context, Uri lookupUri) {
            LookupResult lookupResult = new LookupResult();
            final Uri corpLookupUri =
                    ContactsContract.Contacts.createCorpLookupUriFromEnterpriseLookupUri(lookupUri);
            if (corpLookupUri == null) {
                addContacts(lookupResult, context, lookupUri);
            } else {
                addWorkContacts(lookupResult, context, corpLookupUri);
            }
            return lookupResult;
        }

        @VisibleForTesting
        // Performs a contacts search using searchContacts, and then follows up by looking up
        // any phone numbers associated with the resulting contact information and merge those
        // into the lookup result as well. Will have no additional effect if the contact does
        // not have any phone numbers.
        static LookupResult searchContactsAndLookupNumbers(Context context, Uri lookupUri) {
            LookupResult lookupResult = searchContacts(context, lookupUri);
            String phoneLookupKey = lookupResult.getPhoneLookupKey();
            if (phoneLookupKey != null) {
                String selection = Contacts.LOOKUP_KEY + " = ?";
                String[] selectionArgs = new String[] { phoneLookupKey };
                try (Cursor cursor = context.getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI, PHONE_LOOKUP_PROJECTION,
                        selection, selectionArgs, /* sortOrder= */ null)) {
                    if (cursor == null) {
                        Slog.w(TAG, "Cursor is null when querying contact phone number.");
                        return lookupResult;
                    }

                    while (cursor.moveToNext()) {
                        lookupResult.mergePhoneNumber(cursor);
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "Problem getting content resolver or querying phone numbers.", t);
                }
            }
            return lookupResult;
        }

        private static void addWorkContacts(LookupResult lookupResult, Context context,
                Uri corpLookupUri) {
            final int workUserId = findWorkUserId(context);
            if (workUserId == -1) {
                Slog.w(TAG, "Work profile user ID not found for work contact: " + corpLookupUri);
                return;
            }
            final Uri corpLookupUriWithUserId =
                    ContentProvider.maybeAddUserId(corpLookupUri, workUserId);
            addContacts(lookupResult, context, corpLookupUriWithUserId);
        }

        /** Returns the user ID of the managed profile or -1 if none is found. */
        private static int findWorkUserId(Context context) {
            final UserManager userManager = context.getSystemService(UserManager.class);
            final int[] profileIds =
                    userManager.getProfileIds(context.getUserId(), /* enabledOnly= */ true);
            for (int profileId : profileIds) {
                if (userManager.isManagedProfile(profileId)) {
                    return profileId;
                }
            }
            return -1;
        }

        /** Modifies the given lookup result to add contacts found at the given URI. */
        private static void addContacts(LookupResult lookupResult, Context context, Uri uri) {
            try (Cursor c = context.getContentResolver().query(
                    uri, getLookupProjection(), null, null, null)) {
                if (c == null) {
                    Slog.w(TAG, "Null cursor from contacts query.");
                    return;
                }
                while (c.moveToNext()) {
                    lookupResult.mergeContact(c);
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Problem getting content resolver or performing contacts query.", t);
            }
        }

        @Override
        public void applyChangesLocked(NotificationRecord operand) {
            float affinityBound = operand.getContactAffinity();
            operand.setContactAffinity(Math.max(mContactAffinity, affinityBound));
            if (VERBOSE) Slog.i(TAG, "final affinity: " + operand.getContactAffinity());
            operand.mergePhoneNumbers(mPhoneNumbers);
            if (mColor != null) {
                operand.setContactColor(mColor);
            }
            if (mHasContactFlags || mColor != null) {
                operand.setEnableContactColorForCalls(mEnableContactColorForCalls);
                operand.setEnableContactColorForMessages(mEnableContactColorForMessages);
            }
        }

        public float getContactAffinity() {
            return mContactAffinity;
        }

        @VisibleForTesting
        public @Nullable @ContactsContract.ContactColor String getColor() {
            return mColor;
        }

        @VisibleForTesting
        public boolean getEnableContactColorForCalls() {
            return mEnableContactColorForCalls;
        }

        @VisibleForTesting
        public boolean getEnableContactColorForMessages() {
            return mEnableContactColorForMessages;
        }

        public void setRecord(NotificationRecord record) {
            mRecord = record;
        }
    }
}
