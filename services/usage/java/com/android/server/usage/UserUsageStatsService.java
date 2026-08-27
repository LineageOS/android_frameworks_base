/**
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy
 * of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */

package com.android.server.usage;

import static android.Manifest.permission.MANAGE_USERS;
import static android.Manifest.permission.QUERY_USERS;
import static android.app.supervision.flags.Flags.enableSupervisionPackageUsageApis;
import static android.app.usage.UsageEvents.Event.DEVICE_SHUTDOWN;
import static android.app.usage.UsageEvents.Event.DEVICE_STARTUP;
import static android.app.usage.UsageEvents.HIDE_LOCUS_EVENTS;
import static android.app.usage.UsageEvents.HIDE_SHORTCUT_EVENTS;
import static android.app.usage.UsageEvents.OBFUSCATE_INSTANT_APPS;
import static android.app.usage.UsageEvents.OBFUSCATE_NOTIFICATION_EVENTS;
import static android.app.usage.UsageStatsManager.INTERVAL_BEST;
import static android.app.usage.UsageStatsManager.INTERVAL_COUNT;
import static android.app.usage.UsageStatsManager.INTERVAL_DAILY;
import static android.app.usage.UsageStatsManager.INTERVAL_MONTHLY;
import static android.app.usage.UsageStatsManager.INTERVAL_WEEKLY;
import static android.app.usage.UsageStatsManager.INTERVAL_YEARLY;
import static android.app.usage.UsageStatsManager.MAX_QUERY_AGE_DAYS;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.supervision.SupervisionManager;
import android.app.usage.AppUsageDuration;
import android.app.usage.AppUsageDurationQuery;
import android.app.usage.ConfigurationStats;
import android.app.usage.EventList;
import android.app.usage.EventStats;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEvents.Event;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.os.UserHandle;
import android.text.format.DateUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.AtomicFile;
import android.util.LongSparseArray;
import android.util.Slog;
import android.util.SparseArrayMap;
import android.util.SparseIntArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.CollectionUtils;
import com.android.internal.util.IndentingPrintWriter;
import com.android.server.usage.UsageStatsDatabase.StatCombiner;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.WeekFields;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/**
 * A per-user UsageStatsService. All methods are meant to be called with the main lock held
 * in UsageStatsService.
 */
class UserUsageStatsService {
    private static final String TAG = UsageStatsService.TAG;
    private static final boolean DEBUG = UsageStatsService.DEBUG;
    private static final SimpleDateFormat sDateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private static final int sDateFormatFlags =
            DateUtils.FORMAT_SHOW_DATE
            | DateUtils.FORMAT_SHOW_TIME
            | DateUtils.FORMAT_SHOW_YEAR
            | DateUtils.FORMAT_NUMERIC_DATE;
    public static final int SUPERVISED_DAILY_STAT_RETENTION_DAYS = 30;

    private final Context mContext;
    private final UsageStatsDatabase mDatabase;
    @VisibleForTesting
    final IntervalStats[] mCurrentStats;
    @VisibleForTesting
    boolean mStatsChanged = false;
    @VisibleForTesting
    final UnixCalendar mDailyExpiryDate;
    private final StatsUpdatedListener mListener;
    private final String mLogPrefix;
    private String mLastBackgroundedPackage;
    private final int mUserId;
    private long mRealTimeSnapshot;
    private long mSystemTimeSnapshot;

    private final SupervisionManager.SupervisionListener mSupervisionListener =
            new SupervisionManager.SupervisionListener() {
                @Override
                public void onSupervisionEnabled(int userId) {
                    if (userId == mUserId) {
                        UserUsageStatsService.this.mListener.onSupervisionChanged(mUserId, true);
                    } else {
                        Slog.wtf(
                                TAG, "Received onSupervisionEnabled for unexpected user " + userId);
                    }
                }

                @Override
                public void onSupervisionDisabled(int userId) {
                    if (userId == mUserId) {
                        UserUsageStatsService.this.mListener.onSupervisionChanged(mUserId, false);
                    } else {
                        Slog.wtf(
                                TAG,
                                "Received onSupervisionDisabled for unexpected user " + userId);
                    }
                }
            };

    void onSupervisionChanged(boolean enabled) {
        if (enabled) {
            mDatabase.setDailyRetentionDays(SUPERVISED_DAILY_STAT_RETENTION_DAYS);
        } else {
            mDatabase.setDailyRetentionDays(
                    UsageStatsDatabase.DEFAULT_DAILY_STAT_RETENTION_DAYS);
            // Immediately prune the database to respect the new, shorter retention
            // period for the unsupervised user and clear the cache of early events.
            mCachedEarlyEvents.clear();
            mDatabase.prune(checkAndGetTimeLocked());
        }
    }

    private static final long[] INTERVAL_LENGTH = new long[] {
            UnixCalendar.DAY_IN_MILLIS, UnixCalendar.WEEK_IN_MILLIS,
            UnixCalendar.MONTH_IN_MILLIS, UnixCalendar.YEAR_IN_MILLIS
    };

    interface StatsUpdatedListener {
        void onStatsUpdated();
        void onStatsReloaded();
        /**
         * Callback that a system update was detected
         * @param mUserId user that needs to be initialized
         */
        void onNewUpdate(int mUserId);
        /**
         * Callback that indicates supervision status changed for a user.
         * @param userId user whose supervision status changed
         * @param enabled whether the user is now supervised or unsupervised
         */
        void onSupervisionChanged(int userId, boolean enabled);
    }

    private static final class CachedEarlyEvents {
        public long searchBeginTime;

        public long eventTime;

        @Nullable
        public List<UsageEvents.Event> events;
    }

    /**
     * Mapping of {@link UsageEvents.Event} event value to packageName-cached early usage event.
     * This is used to reduce how much we need to interact with the underlying database to get the
     * earliest event for a specific package.
     */
    private final SparseArrayMap<String, CachedEarlyEvents> mCachedEarlyEvents =
            new SparseArrayMap<>();

    UserUsageStatsService(Context context, int userId, File usageStatsDir,
            StatsUpdatedListener listener) {
        mContext = context;
        mDailyExpiryDate = new UnixCalendar(0);
        mDatabase = new UsageStatsDatabase(usageStatsDir);
        mCurrentStats = new IntervalStats[INTERVAL_COUNT];
        mListener = listener;
        mLogPrefix = "User[" + Integer.toString(userId) + "] ";
        mUserId = userId;
        mRealTimeSnapshot = SystemClock.elapsedRealtime();
        mSystemTimeSnapshot = System.currentTimeMillis();
    }

    @RequiresPermission(anyOf = {MANAGE_USERS, QUERY_USERS})
    void init(final long currentTimeMillis, HashMap<String, Long> installedPackages,
            boolean deleteObsoleteData) {
        readPackageMappingsLocked(installedPackages, deleteObsoleteData);

        boolean isSupervised = false;
        if (enableSupervisionPackageUsageApis()) {
            final SupervisionManager sm = mContext.getSystemService(SupervisionManager.class);
            if (sm != null) {
                isSupervised = sm.isSupervisionEnabledForUser(mUserId);
                sm.registerSupervisionListenerForUser(mUserId, mSupervisionListener);
            }
        }

        mDatabase.setDailyRetentionDays(
                isSupervised
                        ? SUPERVISED_DAILY_STAT_RETENTION_DAYS
                        : UsageStatsDatabase.DEFAULT_DAILY_STAT_RETENTION_DAYS);

        mDatabase.init(currentTimeMillis);
        if (mDatabase.wasUpgradePerformed()) {
            mDatabase.prunePackagesDataOnUpgrade(installedPackages);
        }

        int nullCount = 0;
        for (int i = 0; i < mCurrentStats.length; i++) {
            mCurrentStats[i] = mDatabase.getLatestUsageStats(i);
            if (mCurrentStats[i] == null) {
                // Find out how many intervals we don't have data for.
                // Ideally it should be all or none.
                nullCount++;
            }
        }

        if (enableSupervisionPackageUsageApis()) {
            ZoneId zone = ZoneId.systemDefault();
            rebuildIntervalIfNeeded(Instant.ofEpochMilli(currentTimeMillis)
                        .atZone(zone)
                        .toLocalDate()
                        .atStartOfDay(zone)
                        .toInstant(), currentTimeMillis);
        }

        if (nullCount > 0) {
            if (nullCount != mCurrentStats.length) {
                // This is weird, but we shouldn't fail if something like this
                // happens.
                Slog.w(TAG, mLogPrefix + "Some stats have no latest available");
            } else {
                // This must be first boot.
            }

            // By calling loadActiveStats, we will
            // generate new stats for each bucket.
            loadActiveStats(currentTimeMillis);
        } else {
            // Set up the expiry date to be one day from the latest daily stat.
            // This may actually be today and we will rollover on the first event
            // that is reported.
            updateRolloverDeadline();
        }

        // During system reboot, add a DEVICE_SHUTDOWN event to the end of event list, the timestamp
        // is last time UsageStatsDatabase is persisted to disk or the last event's time whichever
        // is higher (because the file system timestamp is round down to integral seconds).
        // Also add a DEVICE_STARTUP event with current system timestamp.
        final IntervalStats currentDailyStats = mCurrentStats[INTERVAL_DAILY];
        if (currentDailyStats != null) {
            final Event shutdownEvent = new Event(DEVICE_SHUTDOWN,
                    Math.max(currentDailyStats.lastTimeSaved, currentDailyStats.endTime));
            shutdownEvent.mPackage = Event.DEVICE_EVENT_PACKAGE_NAME;
            currentDailyStats.addEvent(shutdownEvent);
            final Event startupEvent = new Event(DEVICE_STARTUP, System.currentTimeMillis());
            startupEvent.mPackage = Event.DEVICE_EVENT_PACKAGE_NAME;
            currentDailyStats.addEvent(startupEvent);
        }

        if (mDatabase.isNewUpdate()) {
            notifyNewUpdate();
        }
    }

    private void injectRollover(
            IntervalStats dummyStats, IntervalStats todayStats, long todayMidnightMillis) {
        if (dummyStats.activeConfiguration != null) {
            todayStats.updateConfigurationStats(
                    dummyStats.activeConfiguration, todayMidnightMillis);
        }
        int pkgCount = dummyStats.packageStats.size();
        for (int i = 0; i < pkgCount; i++) {
            UsageStats pkgStats = dummyStats.packageStats.valueAt(i);
            if (pkgStats.mActivities.size() > 0
                    || !pkgStats.mForegroundServices.isEmpty()) {
                if (pkgStats.mActivities.size() > 0) {
                    dummyStats.update(pkgStats.mPackageName, null,
                            todayMidnightMillis - 1, Event.END_OF_DAY, 0);

                    // Synthesize END_OF_DAY event inside the closing bucket for query integrity
                    Event endOfDayEvent = new Event(Event.END_OF_DAY, todayMidnightMillis - 1);
                    endOfDayEvent.mPackage = pkgStats.mPackageName;
                    dummyStats.addEvent(endOfDayEvent);
                }
                if (!pkgStats.mForegroundServices.isEmpty()) {
                    dummyStats.update(pkgStats.mPackageName, null,
                            todayMidnightMillis - 1, Event.ROLLOVER_FOREGROUND_SERVICE, 0);

                    // Synthesize ROLLOVER_FOREGROUND_SERVICE event inside the closing bucket
                    Event rolloverFsEvent =
                            new Event(Event.ROLLOVER_FOREGROUND_SERVICE, todayMidnightMillis - 1);
                    rolloverFsEvent.mPackage = pkgStats.mPackageName;
                    dummyStats.addEvent(rolloverFsEvent);
                }
            }

            int activityCount = pkgStats.mActivities.size();
            for (int j = 0; j < activityCount; j++) {
                final int activityEvent = pkgStats.mActivities.valueAt(j);
                final int instanceId = pkgStats.mActivities.keyAt(j);

                todayStats.update(
                        pkgStats.mPackageName,
                        null,
                        todayMidnightMillis,
                        activityEvent,
                        instanceId);

                // Synthesize the resuming activity event inside the opening bucket
                Event resumeEvent = new Event(activityEvent, todayMidnightMillis);
                resumeEvent.mPackage = pkgStats.mPackageName;
                resumeEvent.mInstanceId = instanceId;
                todayStats.addEvent(resumeEvent);
            }
            int fsCount = pkgStats.mForegroundServices.size();
            for (int j = 0; j < fsCount; j++) {
                final int fsEvent = pkgStats.mForegroundServices.valueAt(j);
                final String className = pkgStats.mForegroundServices.keyAt(j);

                todayStats.update(
                        pkgStats.mPackageName,
                        className,
                        todayMidnightMillis,
                        fsEvent,
                        0);

                // Synthesize the resuming foreground service event inside the opening bucket
                Event resumeFsEvent = new Event(fsEvent, todayMidnightMillis);
                resumeFsEvent.mPackage = pkgStats.mPackageName;
                resumeFsEvent.mClass = className;
                todayStats.addEvent(resumeFsEvent);
            }
        }
    }

    private void processEventForStats(IntervalStats stats, Event event, Configuration fullConfig,
            boolean shouldIncrementLaunch) {
        switch (event.mEventType) {
            case Event.CONFIGURATION_CHANGE:
                if (fullConfig != null) {
                    stats.updateConfigurationStats(fullConfig, event.mTimeStamp);
                }
                break;
            case Event.CHOOSER_ACTION:
                stats.updateChooserCounts(event.mPackage, event.mContentType, event.mAction);
                final String[] annotations = event.mContentAnnotations;
                if (annotations != null) {
                    for (String annotation : annotations) {
                        stats.updateChooserCounts(event.mPackage, annotation, event.mAction);
                    }
                }
                break;
            case Event.SCREEN_INTERACTIVE:
                stats.updateScreenInteractive(event.mTimeStamp);
                break;
            case Event.SCREEN_NON_INTERACTIVE:
                stats.updateScreenNonInteractive(event.mTimeStamp);
                break;
            case Event.KEYGUARD_SHOWN:
                stats.updateKeyguardShown(event.mTimeStamp);
                break;
            case Event.KEYGUARD_HIDDEN:
                stats.updateKeyguardHidden(event.mTimeStamp);
                break;
            default:
                stats.update(event.mPackage, event.getClassName(),
                        event.mTimeStamp, event.mEventType, event.mInstanceId);
                if (shouldIncrementLaunch) {
                    stats.incrementAppLaunchCount(event.mPackage);
                }
                break;
        }
    }

    private void copyRunningState(IntervalStats source, IntervalStats target) {
        if (source == null || target == null) {
            return;
        }
        target.activeConfiguration =
                source.activeConfiguration != null
                        ? new Configuration(source.activeConfiguration)
                        : null;
        if (source.configurations != null) {
            final int configCount = source.configurations.size();
            for (int i = 0; i < configCount; i++) {
                final Configuration configKey = source.configurations.keyAt(i);
                final ConfigurationStats sourceConfigStats = source.configurations.valueAt(i);
                if (sourceConfigStats != null) {
                    final ConfigurationStats targetConfigStats =
                            target.getOrCreateConfigurationStats(new Configuration(configKey));
                    targetConfigStats.mLastTimeActive = sourceConfigStats.mLastTimeActive;
                    targetConfigStats.mTotalTimeActive = sourceConfigStats.mTotalTimeActive;
                    targetConfigStats.mActivationCount = sourceConfigStats.mActivationCount;
                }
            }
        }
        if (source.packageStats == null) {
            return;
        }
        final int pkgCount = source.packageStats.size();
        for (int i = 0; i < pkgCount; i++) {
            final UsageStats sourcePkgStats = source.packageStats.valueAt(i);
            if (sourcePkgStats != null && (sourcePkgStats.mActivities.size() > 0
                    || !sourcePkgStats.mForegroundServices.isEmpty())) {
                final UsageStats targetPkgStats =
                        target.getOrCreateUsageStats(sourcePkgStats.mPackageName);

                // Copy activities
                final int actCount = sourcePkgStats.mActivities.size();
                for (int j = 0; j < actCount; j++) {
                    targetPkgStats.mActivities.put(
                            sourcePkgStats.mActivities.keyAt(j),
                            sourcePkgStats.mActivities.valueAt(j));
                }

                // Copy foreground services
                final int fsCount = sourcePkgStats.mForegroundServices.size();
                for (int j = 0; j < fsCount; j++) {
                    targetPkgStats.mForegroundServices.put(
                            sourcePkgStats.mForegroundServices.keyAt(j),
                            sourcePkgStats.mForegroundServices.valueAt(j));
                }
            }
        }
    }

    private List<Event> queryEventsAndCollectOldBeginTimes(
            long startTime, long endTime, List<Long> outOldFileBeginTimes) {
        final List<Event> events = mDatabase.queryUsageStats(
                INTERVAL_DAILY,
                startTime,
                endTime,
                new StatCombiner<Event>() {
                    @Override
                    public boolean combine(
                            IntervalStats stats, boolean mutable, List<Event> accumulatedResult) {
                        outOldFileBeginTimes.add(stats.beginTime);
                        if (stats.events != null) {
                            final int size = stats.events.size();
                            for (int i = 0; i < size; i++) {
                                accumulatedResult.add(stats.events.get(i));
                            }
                        }
                        return true;
                    }
                },
                false);
        return events != null ? events : new ArrayList<>();
    }

    private void addEventToBucket(IntervalStats bucket, Event event) {
        if (event.mPackage != null) {
            bucket.getOrCreateUsageStats(event.mPackage);
        }
        switch (event.mEventType) {
            case Event.SYSTEM_INTERACTION:
            case Event.ACTIVITY_DESTROYED:
            case Event.FLUSH_TO_DISK:
            case Event.DEVICE_SHUTDOWN:
            case Event.APP_COMPONENT_USED:
                // Do not add these event types to the bucket's event list.
                break;
            default:
                bucket.addEvent(event);
                break;
        }
    }

    private void reconstructBuckets(List<Event> events, IntervalStats[] buckets,
            boolean allowFirstBucketLaunches) {
        boolean[] rolloverInjected = new boolean[buckets.length];
        // The first bucket (dummyStats) doesn't need a rollover injected from anything before it
        rolloverInjected[0] = true;

        String lastBackgroundedPackage = null;
        Configuration currentFullConfig = new Configuration();

        int bucketIdx = 0;

        for (Event event : events) {
            Configuration configToSend = currentFullConfig;
            if (event.mEventType == Event.CONFIGURATION_CHANGE && event.mConfiguration != null) {
                currentFullConfig.updateFrom(event.mConfiguration);
                configToSend = new Configuration(currentFullConfig);
            }

            final int prevBucketIdx = bucketIdx;

            // Find the appropriate bucket for this event
            // Using a monotonic pointer since events and buckets are both chronologically sorted
            while (bucketIdx < buckets.length - 1
                    && event.mTimeStamp >= buckets[bucketIdx + 1].beginTime) {
                bucketIdx++;
            }

            IntervalStats bucket = buckets[bucketIdx];

            // Ensure all intermediate buckets are rolled over sequentially
            if (bucketIdx > prevBucketIdx) {
                for (int i = prevBucketIdx + 1; i <= bucketIdx; i++) {
                    if (!rolloverInjected[i]) {
                        injectRollover(buckets[i - 1], buckets[i], buckets[i].beginTime);
                        rolloverInjected[i] = true;
                    }
                }
            }

            addEventToBucket(bucket, event);

            boolean incrementAppLaunch = false;
            if (event.mEventType == Event.ACTIVITY_RESUMED) {
                if (event.mPackage != null && !event.mPackage.equals(lastBackgroundedPackage)) {
                    incrementAppLaunch = true;
                }
            } else if (event.mEventType == Event.ACTIVITY_PAUSED) {
                if (event.mPackage != null) {
                    lastBackgroundedPackage = event.mPackage;
                }
            }

            // We should only increment app launch count for positive transitions (not in
            // dummyStats)
            boolean shouldIncrementLaunch =
                    incrementAppLaunch && (allowFirstBucketLaunches || bucketIdx > 0);

            processEventForStats(bucket, event, configToSend, shouldIncrementLaunch);
        }

        // Ensure any remaining rollovers that weren't triggered by events are injected
        for (int i = 1; i < buckets.length; i++) {
            if (!rolloverInjected[i]) {
                injectRollover(buckets[i - 1], buckets[i], buckets[i].beginTime);
                rolloverInjected[i] = true;
            }
        }
    }

    void userStopped() {
        if (enableSupervisionPackageUsageApis()) {
            final SupervisionManager sm = mContext.getSystemService(SupervisionManager.class);
            if (sm != null) {
                sm.unregisterSupervisionListener(mSupervisionListener);
            }
        }
        // Flush events to disk immediately to guarantee persistence.
        persistActiveStats();
        mCachedEarlyEvents.clear();
    }

    int onPackageRemoved(String packageName, long timeRemoved) {
        for (int i = mCachedEarlyEvents.numMaps() - 1; i >= 0; --i) {
            final int eventType = mCachedEarlyEvents.keyAt(i);
            mCachedEarlyEvents.delete(eventType, packageName);
        }
        return mDatabase.onPackageRemoved(packageName, timeRemoved);
    }

    private void readPackageMappingsLocked(HashMap<String, Long> installedPackages,
            boolean deleteObsoleteData) {
        mDatabase.readMappingsLocked();
        // Package mappings for the system user are updated after 24 hours via a job scheduled by
        // UsageStatsIdleService to ensure restored data is not lost on first boot. Additionally,
        // this makes user service initialization a little quicker on subsequent boots.
        if (mUserId != UserHandle.USER_SYSTEM && deleteObsoleteData) {
            updatePackageMappingsLocked(installedPackages);
        }
    }

    /**
     * Compares the package mappings on disk with the ones currently installed and removes the
     * mappings for those packages that have been uninstalled.
     * This will only happen once per device boot, when the user is unlocked for the first time.
     * If the user is the system user (user 0), this is delayed to ensure data for packages
     * that were restored isn't removed before the restore is complete.
     *
     * @param installedPackages map of installed packages (package_name:package_install_time)
     * @return {@code true} on a successful mappings update, {@code false} otherwise.
     */
    boolean updatePackageMappingsLocked(HashMap<String, Long> installedPackages) {
        if (ArrayUtils.isEmpty(installedPackages)) {
            return true;
        }

        final long timeNow = System.currentTimeMillis();
        final ArrayList<String> removedPackages = new ArrayList<>();
        // populate list of packages that are found in the mappings but not in the installed list
        for (int i = mDatabase.mPackagesTokenData.packagesToTokensMap.size() - 1; i >= 0; i--) {
            final String packageName = mDatabase.mPackagesTokenData.packagesToTokensMap.keyAt(i);
            if (!installedPackages.containsKey(packageName)) {
                removedPackages.add(packageName);
            }
        }
        if (removedPackages.isEmpty()) {
            return true;
        }

        // remove packages in the mappings that are no longer installed and persist to disk
        for (int i = removedPackages.size() - 1; i >= 0; i--) {
            mDatabase.mPackagesTokenData.removePackage(removedPackages.get(i), timeNow);
        }
        try {
            mDatabase.writeMappingsLocked();
        } catch (Exception e) {
            Slog.w(TAG, "Unable to write updated package mappings file on service initialization.");
            return false;
        }
        return true;
    }

    boolean pruneUninstalledPackagesData() {
        return mDatabase.pruneUninstalledPackagesData();
    }

    private void onTimeChanged(long oldTime, long newTime) {
        mCachedEarlyEvents.clear();
        persistActiveStats();

        boolean isSupervised = false;
        if (enableSupervisionPackageUsageApis()) {
            final SupervisionManager sm = mContext.getSystemService(SupervisionManager.class);
            if (sm != null) {
                isSupervised = sm.isSupervisionEnabledForUser(mUserId);
            }
        }

        // We unconditionally shift the database files (which adjusts WEEKLY, MONTHLY, and YEARLY
        // stats to sync with the new time). The database natively skips altering DAILY files
        // when the user is supervised to preserve their midnight-aligned filenames.
        mDatabase.onTimeChanged(newTime - oldTime, isSupervised);

        loadActiveStats(newTime);
        if (enableSupervisionPackageUsageApis()) {
            final ZoneId zone = ZoneId.systemDefault();
            rebuildIntervalIfNeeded(Instant.ofEpochMilli(newTime)
                    .atZone(zone)
                    .toLocalDate()
                    .atStartOfDay(zone)
                    .toInstant(), newTime);
        }
    }

    void onTimeZoneChanged(long newTime) {
        if (!enableSupervisionPackageUsageApis()) {
            return;
        }

        final IntervalStats latestDailyStat = mCurrentStats[INTERVAL_DAILY];
        if (latestDailyStat == null) {
            return;
        }

        // Ensure that any active stats are persisted to disk before we start
        // querying and modifying historical stats.
        persistActiveStats();

        Instant todayStart = getStartOfDay(newTime, /* daysOffset= */ 0);
        Instant tomorrowStart = getStartOfDay(newTime, /* daysOffset= */ 1);

        long globalSearchStart = getStartOfDay(newTime, /* daysOffset= */ -2).toEpochMilli();
        long globalSearchEnd = getStartOfDay(newTime, /* daysOffset= */ 3).toEpochMilli();

        final List<Long> oldFileBeginTimes = new ArrayList<>();
        final IntervalStats oldestStats =
                mDatabase.getLatestUsageStatsBefore(INTERVAL_DAILY, globalSearchStart);
        final List<Event> allHistoricalEvents = queryEventsAndCollectOldBeginTimes(
                globalSearchStart,
                globalSearchEnd,
                oldFileBeginTimes
        );

        // Sort events chronologically to ensure reconstruction and rollover are correct
        sortEventsChronologically(allHistoricalEvents);

        // Determine the start time for the sequence of buckets to realign
        long minBeginTime = latestDailyStat.beginTime;
        for (long oldTime : oldFileBeginTimes) {
            minBeginTime = Math.min(minBeginTime, oldTime);
        }

        // Reconstruct a proper sequence of midnight-aligned daily buckets
        Instant startAligned = getStartOfDay(minBeginTime, /* daysOffset= */ 0);
        List<IntervalStats> bucketsList = new ArrayList<>();
        Instant currentStart = startAligned;
        while (currentStart.isBefore(todayStart)) {
            IntervalStats bucket = new IntervalStats();
            bucket.beginTime = currentStart.toEpochMilli();
            Instant nextStart = getStartOfDay(currentStart.toEpochMilli(), /* daysOffset= */ 1);
            bucket.endTime = nextStart.toEpochMilli();
            bucketsList.add(bucket);
            currentStart = nextStart;
        }

        IntervalStats todayBucket = new IntervalStats();
        todayBucket.beginTime = todayStart.toEpochMilli();
        todayBucket.endTime = Math.min(newTime, tomorrowStart.toEpochMilli());
        bucketsList.add(todayBucket);

        if (!bucketsList.isEmpty()) {
            copyRunningState(oldestStats, bucketsList.get(0));
        }

        reconstructBuckets(allHistoricalEvents, bucketsList.toArray(new IntervalStats[0]), true);

        try {
            mDatabase.replaceUsageStats(INTERVAL_DAILY, bucketsList, oldFileBeginTimes);
        } catch (IOException e) {
            Slog.e(TAG, "Failed to save newly aligned interval stats", e);
            return;
        }

        mCurrentStats[INTERVAL_DAILY] = todayBucket;
        mStatsChanged = true;
        updateRolloverDeadline();
        notifyStatsChanged();
        mListener.onStatsReloaded();
    }

    private static void sortEventsChronologically(List<Event> events) {
        events.sort(Comparator.comparingLong(e -> e.mTimeStamp));
    }

    private Instant getStartOfDay(long referenceTimeMillis, int daysOffset) {
        ZoneId zone = ZoneId.systemDefault();
        return Instant.ofEpochMilli(referenceTimeMillis)
                .atZone(zone)
                .toLocalDate()
                .plusDays(daysOffset)
                .atStartOfDay(zone)
                .toInstant();
    }

    private boolean rebuildIntervalIfNeeded(Instant targetMidnight, long currentTimeMillis) {
        IntervalStats latestDailyStat = mCurrentStats[INTERVAL_DAILY];
        if (latestDailyStat == null) return false;

        long targetMidnightMillis = targetMidnight.toEpochMilli();

        if (latestDailyStat.beginTime == targetMidnightMillis) {
            return false; // Already aligned
        }

        Instant nextMidnight = getStartOfDay(targetMidnight.toEpochMilli(), /* daysOffset= */ 1);

        // We define a 3-day search window (yesterday, today, tomorrow) relative to the newly
        // aligned target midnight. Because the clock may have jumped or timezone shifted
        // (including across the international date line), the currently active but misaligned
        // stats files might fall anywhere within this generous vicinity. Capturing this wider net
        // ensures we scoop up all adjacent disjointed events that need to be replayed and snapped
        // to the new boundaries.
        long searchStartTime =
                getStartOfDay(targetMidnight.toEpochMilli(), /* daysOffset= */ -1).toEpochMilli();
        long queryEndTime =
                getStartOfDay(targetMidnight.toEpochMilli(), /* daysOffset= */ 2).toEpochMilli();

        final List<Long> oldFileBeginTimes = new ArrayList<>();
        final IntervalStats oldestStats =
                mDatabase.getLatestUsageStatsBefore(INTERVAL_DAILY, searchStartTime);
        final List<Event> rawEventsList = queryEventsAndCollectOldBeginTimes(
                searchStartTime,
                queryEndTime,
                oldFileBeginTimes
        );

        if (!oldFileBeginTimes.contains(latestDailyStat.beginTime)
                && latestDailyStat.beginTime >= searchStartTime
                && latestDailyStat.events != null) {
            final int size = latestDailyStat.events.size();
            for (int i = 0; i < size; i++) {
                rawEventsList.add(latestDailyStat.events.get(i));
            }
        }

        // Sort events chronologically to ensure reconstruction and rollover are correct
        sortEventsChronologically(rawEventsList);

        IntervalStats dummyStats = new IntervalStats();
        dummyStats.beginTime = searchStartTime;
        dummyStats.endTime = targetMidnightMillis;
        copyRunningState(oldestStats, dummyStats);

        IntervalStats targetStats = new IntervalStats();
        targetStats.beginTime = targetMidnightMillis;
        targetStats.endTime = Math.min(currentTimeMillis, nextMidnight.toEpochMilli());

        reconstructBuckets(rawEventsList, new IntervalStats[]{dummyStats, targetStats}, true);

        try {
            mDatabase.replaceUsageStats(INTERVAL_DAILY,
                    Arrays.asList(dummyStats, targetStats), oldFileBeginTimes);
        } catch (IOException e) {
            Slog.e(TAG, "Failed to save rebuilt interval stats", e);
            return false;
        }

        if (targetMidnight.equals(getStartOfDay(currentTimeMillis, /* daysOffset= */ 0))) {
            mCurrentStats[INTERVAL_DAILY] = targetStats;
            mStatsChanged = true;
            mListener.onStatsReloaded();
        }

        return true;
    }

    /**
     * Calculates the expected system time using current elapsed realtime and snapshots, or returns
     * current system time if time change correction is disabled.
     */
    private long getExpectedSystemTimeLocked() {
        if (!UsageStatsService.ENABLE_TIME_CHANGE_CORRECTION) {
            return System.currentTimeMillis();
        }
        return getExpectedSystemTimeLocked(SystemClock.elapsedRealtime());
    }

    /**
     * Calculates the expected system time corresponding to the given elapsed realtime timestamp.
     */
    private long getExpectedSystemTimeLocked(long elapsedRealtime) {
        return Math.max(0, elapsedRealtime - mRealTimeSnapshot) + mSystemTimeSnapshot;
    }

    /**
     * This should be the only way to get the time from the system.
     */
    private long checkAndGetTimeLocked() {
        final long actualSystemTime = System.currentTimeMillis();
        if (!UsageStatsService.ENABLE_TIME_CHANGE_CORRECTION) {
            return actualSystemTime;
        }
        final long actualRealtime = SystemClock.elapsedRealtime();
        final long expectedSystemTime = getExpectedSystemTimeLocked(actualRealtime);
        final long diffSystemTime = actualSystemTime - expectedSystemTime;
        if (Math.abs(diffSystemTime) > UsageStatsService.TIME_CHANGE_THRESHOLD_MILLIS) {
            // The time has changed.
            Slog.i(TAG, mLogPrefix + "Time changed in by " + (diffSystemTime / 1000) + " seconds");
            onTimeChanged(expectedSystemTime, actualSystemTime);
            mRealTimeSnapshot = actualRealtime;
            mSystemTimeSnapshot = actualSystemTime;
        }
        return actualSystemTime;
    }

    /**
     * Assuming the event's timestamp is measured in milliseconds since boot,
     * convert it to a system wall time.
     */
    private void convertToSystemTimeLocked(Event event) {
        event.mTimeStamp = getExpectedSystemTimeLocked(event.mTimeStamp);
    }

    void reportEvent(Event event) {
        if (DEBUG) {
            Slog.d(TAG, mLogPrefix + "Got usage event for " + event.mPackage
                    + "[" + event.mTimeStamp + "]: "
                    + eventToString(event.mEventType));
        }

        checkAndGetTimeLocked();
        convertToSystemTimeLocked(event);

        if (event.mTimeStamp >= mDailyExpiryDate.getTimeInMillis()) {
            // Need to rollover
            rolloverStats(event.mTimeStamp);
        }

        final IntervalStats currentDailyStats = mCurrentStats[INTERVAL_DAILY];

        final Configuration newFullConfig = event.mConfiguration;
        if (event.mEventType == Event.CONFIGURATION_CHANGE
                && currentDailyStats.activeConfiguration != null) {
            // Make the event configuration a delta.
            event.mConfiguration = Configuration.generateDelta(
                    currentDailyStats.activeConfiguration, newFullConfig);
        }

        if (event.mEventType != Event.SYSTEM_INTERACTION
                // ACTIVITY_DESTROYED is a private event. If there is preceding ACTIVITY_STOPPED
                // ACTIVITY_DESTROYED will be dropped. Otherwise it will be converted to
                // ACTIVITY_STOPPED.
                && event.mEventType != Event.ACTIVITY_DESTROYED
                // FLUSH_TO_DISK is a private event.
                && event.mEventType != Event.FLUSH_TO_DISK
                // DEVICE_SHUTDOWN is added to event list after reboot.
                && event.mEventType != Event.DEVICE_SHUTDOWN
                // We aren't interested in every instance of the APP_COMPONENT_USED event.
                && event.mEventType != Event.APP_COMPONENT_USED) {
            currentDailyStats.addEvent(event);
        }

        boolean incrementAppLaunch = false;
        if (event.mEventType == Event.ACTIVITY_RESUMED) {
            if (event.mPackage != null && !event.mPackage.equals(mLastBackgroundedPackage)) {
                incrementAppLaunch = true;
            }
        } else if (event.mEventType == Event.ACTIVITY_PAUSED) {
            if (event.mPackage != null) {
                mLastBackgroundedPackage = event.mPackage;
            }
        }

        for (IntervalStats stats : mCurrentStats) {
            switch (event.mEventType) {
                case Event.CONFIGURATION_CHANGE: {
                    stats.updateConfigurationStats(newFullConfig, event.mTimeStamp);
                } break;
                case Event.CHOOSER_ACTION: {
                    stats.updateChooserCounts(event.mPackage, event.mContentType, event.mAction);
                    String[] annotations = event.mContentAnnotations;
                    if (annotations != null) {
                        for (String annotation : annotations) {
                            stats.updateChooserCounts(event.mPackage, annotation, event.mAction);
                        }
                    }
                } break;
                case Event.SCREEN_INTERACTIVE: {
                    stats.updateScreenInteractive(event.mTimeStamp);
                } break;
                case Event.SCREEN_NON_INTERACTIVE: {
                    stats.updateScreenNonInteractive(event.mTimeStamp);
                } break;
                case Event.KEYGUARD_SHOWN: {
                    stats.updateKeyguardShown(event.mTimeStamp);
                } break;
                case Event.KEYGUARD_HIDDEN: {
                    stats.updateKeyguardHidden(event.mTimeStamp);
                } break;
                default: {
                    stats.update(event.mPackage, event.getClassName(),
                            event.mTimeStamp, event.mEventType, event.mInstanceId);
                    if (incrementAppLaunch) {
                        stats.incrementAppLaunchCount(event.mPackage);
                    }
                } break;
            }
        }

        notifyStatsChanged();
    }

    private static final StatCombiner<UsageStats> sUsageStatsCombiner =
            new StatCombiner<UsageStats>() {
                @Override
                public boolean combine(IntervalStats stats, boolean mutable,
                                    List<UsageStats> accResult) {
                    if (!mutable) {
                        accResult.addAll(stats.packageStats.values());
                        return true;
                    }

                    final int statCount = stats.packageStats.size();
                    for (int i = 0; i < statCount; i++) {
                        accResult.add(new UsageStats(stats.packageStats.valueAt(i)));
                    }
                    return true;
                }
            };

    private static final StatCombiner<ConfigurationStats> sConfigStatsCombiner =
            new StatCombiner<ConfigurationStats>() {
                @Override
                public boolean combine(IntervalStats stats, boolean mutable,
                                    List<ConfigurationStats> accResult) {
                    if (!mutable) {
                        accResult.addAll(stats.configurations.values());
                        return true;
                    }

                    final int configCount = stats.configurations.size();
                    for (int i = 0; i < configCount; i++) {
                        accResult.add(new ConfigurationStats(stats.configurations.valueAt(i)));
                    }
                    return true;
                }
            };

    private static final StatCombiner<EventStats> sEventStatsCombiner =
            new StatCombiner<EventStats>() {
                @Override
                public boolean combine(IntervalStats stats, boolean mutable,
                        List<EventStats> accResult) {
                    stats.addEventStatsTo(accResult);
                    return true;
                }
            };

    private static boolean validRange(long currentTime, long beginTime, long endTime) {
        return beginTime <= currentTime && beginTime < endTime;
    }

    /**
     * Generic query method that selects the appropriate IntervalStats for the specified time range
     * and bucket, then calls the {@link com.android.server.usage.UsageStatsDatabase.StatCombiner}
     * provided to select the stats to use from the IntervalStats object.
     */
    @Nullable
    private <T> List<T> queryStats(int intervalType, final long beginTime, final long endTime,
            StatCombiner<T> combiner, boolean skipEvents) {
        if (intervalType == INTERVAL_BEST) {
            intervalType = findBestFitBucket(beginTime, endTime);
        }

        if (intervalType < 0 || intervalType >= mCurrentStats.length) {
            if (DEBUG) {
                Slog.d(TAG, mLogPrefix + "Bad intervalType used " + intervalType);
            }
            return null;
        }

        final IntervalStats currentStats = mCurrentStats[intervalType];

        if (DEBUG) {
            Slog.d(TAG, mLogPrefix + "SELECT * FROM " + intervalType + " WHERE beginTime >= "
                    + beginTime + " AND endTime < " + endTime);
        }

        if (beginTime >= currentStats.endTime) {
            if (DEBUG) {
                Slog.d(TAG, mLogPrefix + "Requesting stats after " + beginTime + " but latest is "
                        + currentStats.endTime);
            }
            // Nothing newer available.
            return null;
        }

        // Truncate the endTime to just before the in-memory stats. Then, we'll append the
        // in-memory stats to the results (if necessary) so as to avoid writing to disk too
        // often.
        final long truncatedEndTime = Math.min(currentStats.beginTime, endTime);

        // Get the stats from disk.
        List<T> results = mDatabase.queryUsageStats(intervalType, beginTime,
                truncatedEndTime, combiner, skipEvents);
        if (DEBUG) {
            Slog.d(TAG, "Got " + (results != null ? results.size() : 0) + " results from disk");
            Slog.d(TAG, "Current stats beginTime=" + currentStats.beginTime +
                    " endTime=" + currentStats.endTime);
        }

        // Now check if the in-memory stats match the range and add them if they do.
        if (beginTime < currentStats.endTime && endTime > currentStats.beginTime) {
            if (DEBUG) {
                Slog.d(TAG, mLogPrefix + "Returning in-memory stats");
            }

            if (results == null) {
                results = new ArrayList<>();
            }
            mDatabase.filterStats(currentStats);
            checkAndGetTimeLocked();
            // Use expected system time derived from elapsed real time rather than raw wall-clock
            // time to prevent sudden clock adjustments (e.g., NTP sync or manual time changes)
            // from skewing in-memory stats duration calculations during combination.
            final long expectedSystemTime = getExpectedSystemTimeLocked();
            combiner.combine(currentStats, true, results, expectedSystemTime);
        }

        if (DEBUG) {
            Slog.d(TAG, mLogPrefix + "Results: " + (results != null ? results.size() : 0));
        }
        return results;
    }

    /**
     * Returns the best fit interval type for the given time range. Defaults to {@link
     * #INTERVAL_DAILY} if there are no stats on disk.
     */
    private int findBestFitBucket(long beginTime, long endTime) {
        int intervalType = mDatabase.findBestFitBucket(beginTime, endTime);
        if (intervalType < 0) {
            // Nothing saved to disk yet, so every stat is just as equal (no rollover has
            // occurred.
            intervalType = INTERVAL_DAILY;
        }
        return intervalType;
    }

    List<UsageStats> queryUsageStats(int bucketType, long beginTime, long endTime) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }
        return queryStats(bucketType, beginTime, endTime, sUsageStatsCombiner, true);
    }

    List<ConfigurationStats> queryConfigurationStats(int bucketType, long beginTime, long endTime) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }
        return queryStats(bucketType, beginTime, endTime, sConfigStatsCombiner, true);
    }

    List<EventStats> queryEventStats(int bucketType, long beginTime, long endTime) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }
        return queryStats(bucketType, beginTime, endTime, sEventStatsCombiner, true);
    }

    UsageEvents queryEvents(final long beginTime, final long endTime, int flags,
            int[] eventTypeFilter, ArraySet<String> pkgNameFilter) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }

        // Ensure valid event type filter.
        final boolean isQueryForAllEvents = ArrayUtils.isEmpty(eventTypeFilter);
        final boolean isQueryForAllPackages = pkgNameFilter == null || pkgNameFilter.isEmpty();
        final boolean[] queryEventFilter = new boolean[Event.MAX_EVENT_TYPE + 1];
        if (!isQueryForAllEvents) {
            for (int eventType : eventTypeFilter) {
                if (eventType < Event.NONE || eventType > Event.MAX_EVENT_TYPE) {
                    throw new IllegalArgumentException("invalid event type: " + eventType);
                }
                queryEventFilter[eventType] = true;
            }
        }
        final ArraySet<String> names = new ArraySet<>();
        List<Event> results = queryStats(INTERVAL_DAILY,
                beginTime, endTime, new StatCombiner<Event>() {
                    @Override
                    public boolean combine(IntervalStats stats, boolean mutable,
                            List<Event> accumulatedResult) {
                        final int startIndex = stats.events.firstIndexOnOrAfter(beginTime);
                        final int size = stats.events.size();

                        for (int i = startIndex; i < size; i++) {
                            Event event = stats.events.get(i);
                            if (event.mTimeStamp >= endTime) {
                                return false;
                            }

                            final int eventType = event.mEventType;
                            if (!isQueryForAllEvents && !queryEventFilter[eventType]) {
                                continue;
                            }

                            if (eventType == Event.SHORTCUT_INVOCATION
                                    && (flags & HIDE_SHORTCUT_EVENTS) == HIDE_SHORTCUT_EVENTS) {
                                continue;
                            }
                            if (eventType == Event.LOCUS_ID_SET
                                    && (flags & HIDE_LOCUS_EVENTS) == HIDE_LOCUS_EVENTS) {
                                continue;
                            }
                            if ((eventType == Event.NOTIFICATION_SEEN
                                    || eventType == Event.NOTIFICATION_INTERRUPTION)
                                    && (flags & OBFUSCATE_NOTIFICATION_EVENTS)
                                    == OBFUSCATE_NOTIFICATION_EVENTS) {
                                event = event.getObfuscatedNotificationEvent();
                            }
                            if ((flags & OBFUSCATE_INSTANT_APPS) == OBFUSCATE_INSTANT_APPS) {
                                event = event.getObfuscatedIfInstantApp();
                            }

                            if (!isQueryForAllPackages && !pkgNameFilter.contains(event.mPackage)) {
                                continue;
                            }

                            if (event.mPackage != null) {
                                names.add(event.mPackage);
                            }
                            if (event.mClass != null) {
                                names.add(event.mClass);
                            }
                            if (event.mTaskRootPackage != null) {
                                names.add(event.mTaskRootPackage);
                            }
                            if (event.mTaskRootClass != null) {
                                names.add(event.mTaskRootClass);
                            }
                            accumulatedResult.add(event);
                        }
                        return true;
                    }
                }, false);

        if (results == null || results.isEmpty()) {
            return null;
        }

        String[] table = names.toArray(new String[names.size()]);
        Arrays.sort(table);
        return new UsageEvents(results, table, true);
    }

    /**
     * Returns a {@link UsageEvents} object whose events list contains only the earliest event seen
     * for each app as well as the earliest event of {@code eventType} seen for each app.
     */
    @Nullable
    UsageEvents queryEarliestAppEvents(final long beginTime, final long endTime,
            final int eventType) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }
        final ArraySet<String> names = new ArraySet<>();
        final ArraySet<String> eventSuccess = new ArraySet<>();
        final List<Event> results = queryStats(INTERVAL_DAILY,
                beginTime, endTime, (stats, mutable, accumulatedResult) -> {
                    final int startIndex = stats.events.firstIndexOnOrAfter(beginTime);
                    final int size = stats.events.size();
                    for (int i = startIndex; i < size; i++) {
                        final Event event = stats.events.get(i);
                        if (event.getTimeStamp() >= endTime) {
                            return false;
                        }
                        if (event.getPackageName() == null) {
                            continue;
                        }
                        if (eventSuccess.contains(event.getPackageName())) {
                            continue;
                        }

                        final boolean firstEvent = names.add(event.getPackageName());

                        if (event.getEventType() == eventType) {
                            accumulatedResult.add(event);
                            eventSuccess.add(event.getPackageName());
                        } else if (firstEvent) {
                            // Save the earliest found event for the app, even if it doesn't match.
                            accumulatedResult.add(event);
                        }
                    }
                    return true;
                }, false);

        if (results == null || results.isEmpty()) {
            return null;
        }
        if (DEBUG) {
            Slog.d(TAG, "Found " + results.size() + " early events for " + names.size() + " apps");
        }

        String[] table = names.toArray(new String[names.size()]);
        Arrays.sort(table);
        return new UsageEvents(results, table, false);
    }

    @Nullable
    UsageEvents queryEventsForPackage(final long beginTime, final long endTime,
            final String packageName, boolean includeTaskRoot) {
        if (!validRange(checkAndGetTimeLocked(), beginTime, endTime)) {
            return null;
        }
        final ArraySet<String> names = new ArraySet<>();
        names.add(packageName);
        final List<Event> results = queryStats(INTERVAL_DAILY,
                beginTime, endTime, (stats, mutable, accumulatedResult) -> {
                    final int startIndex = stats.events.firstIndexOnOrAfter(beginTime);
                    final int size = stats.events.size();
                    for (int i = startIndex; i < size; i++) {
                        final Event event = stats.events.get(i);
                        if (event.mTimeStamp >= endTime) {
                            return false;
                        }

                        if (!packageName.equals(event.mPackage)) {
                            continue;
                        }
                        if (event.mClass != null) {
                            names.add(event.mClass);
                        }
                        if (includeTaskRoot && event.mTaskRootPackage != null) {
                            names.add(event.mTaskRootPackage);
                        }
                        if (includeTaskRoot && event.mTaskRootClass != null) {
                            names.add(event.mTaskRootClass);
                        }
                        accumulatedResult.add(event);
                    }
                    return true;
                }, false);

        if (results == null || results.isEmpty()) {
            return null;
        }

        final String[] table = names.toArray(new String[names.size()]);
        Arrays.sort(table);
        return new UsageEvents(results, table, includeTaskRoot);
    }

    /**
     * Returns a {@link UsageEvents} object whose events list contains only the earliest event seen
     * for the package as well as the earliest event of {@code eventType} seen for the package.
     */
    @Nullable
    UsageEvents queryEarliestEventsForPackage(long beginTime, final long endTime,
            @NonNull final String packageName, final int eventType) {
        final long currentTime = checkAndGetTimeLocked();
        if (!validRange(currentTime, beginTime, endTime)) {
            return null;
        }

        CachedEarlyEvents cachedEvents = mCachedEarlyEvents.get(eventType, packageName);
        if (cachedEvents != null) {
            // We can use this cached event if the previous search time was the exact same
            // or earlier AND the event we previously found was at this current time or
            // afterwards. Since no new events will be added before the cached event,
            // redoing the search will yield the same event.
            if (cachedEvents.searchBeginTime <= beginTime && beginTime <= cachedEvents.eventTime) {
                final int numEvents = cachedEvents.events == null ? 0 : cachedEvents.events.size();
                if ((numEvents == 0
                        || cachedEvents.events.get(numEvents - 1).getEventType() != eventType)
                        && cachedEvents.eventTime < endTime) {
                    // We didn't find a match in the earlier range but this new request is allowing
                    // us to look at events after the previous request's end time, so we may find
                    // something new.
                    beginTime = Math.min(currentTime, cachedEvents.eventTime);
                    // Leave the cachedEvents's searchBeginTime as the earlier begin time to
                    // cache/show that we searched the entire range (the union of the two queries):
                    // [previous query's begin time, current query's end time].
                } else if (cachedEvents.eventTime <= endTime) {
                    if (cachedEvents.events == null) {
                        return null;
                    }
                    return new UsageEvents(cachedEvents.events, new String[]{packageName}, false);
                } else {
                    // Any event we previously found is after the end of this query's range, but
                    // this query starts at the same time (or after) the previous query's begin time
                    // so there is no event to return.
                    return null;
                }
            } else {
                // The previous query isn't helpful in any way for this query. Reset the event data.
                cachedEvents.searchBeginTime = beginTime;
            }
        } else {
            cachedEvents = new CachedEarlyEvents();
            cachedEvents.searchBeginTime = beginTime;
            mCachedEarlyEvents.add(eventType, packageName, cachedEvents);
        }

        final long finalBeginTime = beginTime;
        final List<Event> results = queryStats(INTERVAL_DAILY,
                beginTime, endTime, (stats, mutable, accumulatedResult) -> {
                    final int startIndex = stats.events.firstIndexOnOrAfter(finalBeginTime);
                    final int size = stats.events.size();
                    for (int i = startIndex; i < size; i++) {
                        final Event event = stats.events.get(i);
                        if (event.getTimeStamp() >= endTime) {
                            return false;
                        }

                        if (!packageName.equals(event.getPackageName())) {
                            continue;
                        }
                        if (event.getEventType() == eventType) {
                            accumulatedResult.add(event);
                            // We've found the earliest of eventType. No need to keep going.
                            return false;
                        } else if (accumulatedResult.size() == 0) {
                            // Save the earliest found event, even if it doesn't match.
                            accumulatedResult.add(event);
                        }
                    }
                    return true;
                }, false);

        if (results == null || results.isEmpty()) {
            // There won't be any new events added earlier than endTime, so we can use endTime to
            // avoid querying for events earlier than it.
            cachedEvents.eventTime = Math.min(currentTime, endTime);
            cachedEvents.events = null;
            return null;
        }

        cachedEvents.eventTime = results.get(results.size() - 1).getTimeStamp();
        cachedEvents.events = results;
        return new UsageEvents(results, new String[]{packageName}, false);
    }

    List<AppUsageDuration> queryAppUsageDuration(AppUsageDurationQuery query) {
        final long currentTimeMillis = checkAndGetTimeLocked();
        final long maxQueryAgeMillis = MAX_QUERY_AGE_DAYS * DateUtils.DAY_IN_MILLIS;
        // Add a 1-minute buffer to account for IPC latency and minor clock drift.
        final long minStartTimeMillis = currentTimeMillis - maxQueryAgeMillis
                - DateUtils.MINUTE_IN_MILLIS;
        // Truncate the start time to the oldest available data.
        final long startTimeMillis = Math.max(query.getStartTimeMillis(), minStartTimeMillis);
        final long endTimeMillis = query.getEndTimeMillis();

        if (!validRange(currentTimeMillis, startTimeMillis, endTimeMillis)) {
            return Collections.emptyList();
        }

        // If the interval type is INTERVAL_BEST, find the best interval type early so that
        // StatsCombiner can calculate boundaries correctly.
        final int intervalType = query.getIntervalType() == INTERVAL_BEST
                ? findBestFitBucket(startTimeMillis, endTimeMillis)
                : query.getIntervalType();

        final ZoneId zoneId = ZoneId.systemDefault();

        return queryStats(
                intervalType,
                startTimeMillis,
                endTimeMillis,
                new StatCombiner<AppUsageDuration>() {
                    @Override
                    public boolean combine(
                            IntervalStats stats,
                            boolean mutable,
                            List<AppUsageDuration> accumulatedResult) {
                        return combine(stats, mutable, accumulatedResult, /* queryTimeMillis= */ 0);
                    }

                    @Override
                    public boolean combine(
                            IntervalStats stats,
                            boolean mutable,
                            List<AppUsageDuration> accumulatedResult,
                            long queryTimeMillis) {
                        if (stats.packageStats == null) {
                            return true;
                        }

                        long resultStartTimeMillis = stats.beginTime;
                        long resultEndTimeMillis = stats.endTime;
                        if (intervalType == INTERVAL_DAILY
                                || intervalType == INTERVAL_WEEKLY
                                || intervalType == INTERVAL_MONTHLY
                                || intervalType == INTERVAL_YEARLY) {
                            final ZonedDateTime statStart =
                                    Instant.ofEpochMilli(stats.beginTime)
                                            .atZone(zoneId)
                                            .toLocalDate()
                                            .atStartOfDay(zoneId);
                            resultStartTimeMillis = statStart.toInstant().toEpochMilli();
                            resultEndTimeMillis =
                                    switch (intervalType) {
                                        case INTERVAL_DAILY ->
                                                statStart.plusDays(1).toInstant().toEpochMilli();
                                        case INTERVAL_WEEKLY ->
                                                statStart.plusWeeks(1).toInstant().toEpochMilli();
                                        case INTERVAL_MONTHLY ->
                                                statStart.plusMonths(1).toInstant().toEpochMilli();
                                        // It can only be INTERVAL_YEARLY here.
                                        default ->
                                                statStart.plusYears(1).toInstant().toEpochMilli();
                                    };
                        }

                        final int statCount = stats.packageStats.size();
                        for (int i = 0; i < statCount; i++) {
                            final UsageStats usageStats = stats.packageStats.valueAt(i);
                            long totalTimeVisible = usageStats.mTotalTimeVisible;

                            // If these are the live in-memory stats, add partial usage for running
                            // apps
                            if (mutable && usageStats.hasVisibleActivity()) {
                                totalTimeVisible +=
                                        Math.max(0, queryTimeMillis - usageStats.mLastTimeVisible);
                            }

                            if (totalTimeVisible > 0) {
                                final AppUsageDuration appUsageDuration =
                                        new AppUsageDuration(
                                                usageStats.mPackageName,
                                                totalTimeVisible,
                                                resultStartTimeMillis,
                                                resultEndTimeMillis);
                                accumulatedResult.add(appUsageDuration);
                            }
                        }
                        return true;
                    }
                },
                true);
    }

    void persistActiveStats() {
        if (mStatsChanged) {
            Slog.i(TAG, mLogPrefix + "Flushing usage stats to disk");
            try {
                mDatabase.obfuscateCurrentStats(mCurrentStats);
                mDatabase.writeMappingsLocked();
                for (int i = 0; i < mCurrentStats.length; i++) {
                    mDatabase.putUsageStats(i, mCurrentStats[i]);
                }
                mStatsChanged = false;
            } catch (IOException e) {
                Slog.e(TAG, mLogPrefix + "Failed to persist active stats", e);
            }
        }
    }

    private void rolloverStats(final long currentTimeMillis) {
        final long startTime = SystemClock.elapsedRealtime();
        Slog.i(TAG, mLogPrefix + "Rolling over usage stats");

        // Finish any ongoing events with an END_OF_DAY or ROLLOVER_FOREGROUND_SERVICE event.
        // Make a note of which components need a new CONTINUE_PREVIOUS_DAY or
        // CONTINUING_FOREGROUND_SERVICE entry.
        final Configuration previousConfig =
                mCurrentStats[INTERVAL_DAILY].activeConfiguration;
        ArraySet<String> continuePkgs = new ArraySet<>();
        ArrayMap<String, SparseIntArray> continueActivity =
                new ArrayMap<>();
        ArrayMap<String, ArrayMap<String, Integer>> continueForegroundService =
                new ArrayMap<>();
        for (IntervalStats stat : mCurrentStats) {
            final int pkgCount = stat.packageStats.size();
            for (int i = 0; i < pkgCount; i++) {
                final UsageStats pkgStats = stat.packageStats.valueAt(i);
                if (pkgStats.mActivities.size() > 0
                        || !pkgStats.mForegroundServices.isEmpty()) {
                    if (pkgStats.mActivities.size() > 0) {
                        continueActivity.put(pkgStats.mPackageName,
                                pkgStats.mActivities);
                        stat.update(pkgStats.mPackageName, null,
                                mDailyExpiryDate.getTimeInMillis() - 1,
                                Event.END_OF_DAY, 0);
                    }
                    if (!pkgStats.mForegroundServices.isEmpty()) {
                        continueForegroundService.put(pkgStats.mPackageName,
                                pkgStats.mForegroundServices);
                        stat.update(pkgStats.mPackageName, null,
                                mDailyExpiryDate.getTimeInMillis() - 1,
                                Event.ROLLOVER_FOREGROUND_SERVICE, 0);
                    }
                    continuePkgs.add(pkgStats.mPackageName);
                    notifyStatsChanged();
                }
            }

            stat.updateConfigurationStats(null,
                    mDailyExpiryDate.getTimeInMillis() - 1);
            stat.commitTime(mDailyExpiryDate.getTimeInMillis() - 1);
        }

        persistActiveStats();
        mDatabase.prune(currentTimeMillis);
        loadActiveStats(currentTimeMillis);

        final int continueCount = continuePkgs.size();
        for (int i = 0; i < continueCount; i++) {
            String pkgName = continuePkgs.valueAt(i);
            final long beginTime = mCurrentStats[INTERVAL_DAILY].beginTime;
            for (IntervalStats stat : mCurrentStats) {
                if (continueActivity.containsKey(pkgName)) {
                    final SparseIntArray eventMap =
                            continueActivity.get(pkgName);
                    final int size = eventMap.size();
                    for (int j = 0; j < size; j++) {
                        stat.update(pkgName, null, beginTime,
                                eventMap.valueAt(j), eventMap.keyAt(j));
                    }
                }
                if (continueForegroundService.containsKey(pkgName)) {
                    final ArrayMap<String, Integer> eventMap =
                            continueForegroundService.get(pkgName);
                    final int size = eventMap.size();
                    for (int j = 0; j < size; j++) {
                        stat.update(pkgName, eventMap.keyAt(j), beginTime,
                                eventMap.valueAt(j), 0);
                    }
                }
                stat.updateConfigurationStats(previousConfig, beginTime);
                notifyStatsChanged();
            }
        }
        persistActiveStats();

        final long totalTime = SystemClock.elapsedRealtime() - startTime;
        Slog.i(TAG, mLogPrefix + "Rolling over usage stats complete. Took " + totalTime
                + " milliseconds");
    }

    private void notifyStatsChanged() {
        if (!mStatsChanged) {
            mStatsChanged = true;
            mListener.onStatsUpdated();
        }
    }

    private void notifyNewUpdate() {
        mListener.onNewUpdate(mUserId);
    }

    @VisibleForTesting
    void loadActiveStats(final long currentTimeMillis) {
        // TODO: b/487303884 - Handle timezones changes to ensure files are midnight aligned.
        final boolean isSupervisionPackageUsageApisEnabled = enableSupervisionPackageUsageApis();
        final ZoneId zone = ZoneId.systemDefault();
        final WeekFields weekFields = WeekFields.ISO;

        for (int intervalType = 0; intervalType < mCurrentStats.length; intervalType++) {
            final IntervalStats stats = mDatabase.getLatestUsageStats(intervalType);
            boolean statLoaded = false;

            if (stats != null) {
                if (isSupervisionPackageUsageApisEnabled) {
                    // Note: The enableSupervisionPackageUsageApis flag gates a change in how
                    // intervals are calculated, specifically aligning them to midnight based on the
                    // system's time zone. This change affects all users, not just supervised ones,
                    // when the flag is enabled.
                    LocalDate statDate =
                        Instant.ofEpochMilli(stats.beginTime).atZone(zone).toLocalDate();
                    LocalDate intervalDate;

                    switch (intervalType) {
                        case INTERVAL_DAILY:
                            intervalDate = statDate.plusDays(1);
                            break;
                        case INTERVAL_WEEKLY:
                            intervalDate = statDate.plusWeeks(1).with(weekFields.dayOfWeek(), 1);
                            break;
                        case INTERVAL_MONTHLY:
                            intervalDate = statDate.plusMonths(1).withDayOfMonth(1);
                            break;
                        case INTERVAL_YEARLY:
                            intervalDate = statDate.plusYears(1).withDayOfYear(1);
                            break;
                        default:
                            Slog.wtf(TAG, mLogPrefix + "Unexpected intervalType: " + intervalType);
                            intervalDate = statDate;
                            break;
                    }
                    long intervalStartMillis =
                            intervalDate.atStartOfDay(zone).toInstant().toEpochMilli();
                    if (currentTimeMillis < intervalStartMillis) {
                        statLoaded = true;
                    }
                } else if (currentTimeMillis < stats.beginTime + INTERVAL_LENGTH[intervalType]) {
                    statLoaded = true;
                }

                if (statLoaded) {
                    if (DEBUG) {
                        Slog.d(TAG, mLogPrefix + "Loading existing stats @ " +
                                sDateFormat.format(stats.beginTime) + "(" + stats.beginTime +
                                ") for interval " + intervalType);
                    }
                    mCurrentStats[intervalType] = stats;
                }
            }

            if (!statLoaded) {
                // No good fit remains.
                if (DEBUG) {
                    Slog.d(TAG, "Creating new stats @ " +
                            sDateFormat.format(currentTimeMillis) + "(" +
                            currentTimeMillis + ") for interval " + intervalType);
                }
                mCurrentStats[intervalType] = new IntervalStats();
                mCurrentStats[intervalType].endTime = currentTimeMillis + 1;

                if (isSupervisionPackageUsageApisEnabled) {
                    LocalDate currentDate =
                            Instant.ofEpochMilli(currentTimeMillis).atZone(zone).toLocalDate();
                    LocalDate beginDate = currentDate;

                    switch (intervalType) {
                        case INTERVAL_WEEKLY:
                            beginDate = currentDate.with(weekFields.dayOfWeek(), 1);
                            break;
                        case INTERVAL_MONTHLY:
                            beginDate = currentDate.withDayOfMonth(1);
                            break;
                        case INTERVAL_YEARLY:
                            beginDate = currentDate.withDayOfYear(1);
                            break;
                        case INTERVAL_DAILY:
                            // beginDate is already initialized to currentDate for daily intervals.
                            break;
                    }

                    mCurrentStats[intervalType].beginTime =
                            beginDate.atStartOfDay(zone).toInstant().toEpochMilli();
                } else {
                    mCurrentStats[intervalType].beginTime = currentTimeMillis;
                }
            }
        }

        mStatsChanged = false;
        updateRolloverDeadline();

        // Tell the listener that the stats reloaded, which may have changed idle states.
        mListener.onStatsReloaded();
    }

    /**
     * Updates the scheduled deadline for rolling over daily usage stats.
     *
     * <p>This method determines the timestamp when the current daily usage stats are considered
     * expired and a rollover operation (persisting current stats and starting a new daily bucket)
     * should be triggered. The calculated deadline is stored in {@link #mDailyExpiryDate}.
     */
    private void updateRolloverDeadline() {
        if (enableSupervisionPackageUsageApis()) {
            ZoneId zone = ZoneId.systemDefault();
            long rolloverTimeMillis = Instant.ofEpochMilli(mCurrentStats[INTERVAL_DAILY].beginTime)
                    .atZone(zone)
                    .toLocalDate()
                    .plusDays(1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli();
            mDailyExpiryDate.setTimeInMillis(rolloverTimeMillis);
        } else {
            mDailyExpiryDate.setTimeInMillis(
                    mCurrentStats[INTERVAL_DAILY].beginTime);
            mDailyExpiryDate.addDays(1);
        }
        Slog.i(TAG, mLogPrefix + "Rollover scheduled @ " +
                sDateFormat.format(mDailyExpiryDate.getTimeInMillis()) + "(" +
                mDailyExpiryDate.getTimeInMillis() + ")");
    }

    //
    // -- DUMP related methods --
    //

    void checkin(final IndentingPrintWriter pw) {
        mDatabase.checkinDailyFiles(new UsageStatsDatabase.CheckinAction() {
            @Override
            public boolean checkin(IntervalStats stats) {
                printIntervalStats(pw, stats, false, false, null);
                return true;
            }
        });
    }

    void dump(IndentingPrintWriter pw, List<String> pkgs) {
        dump(pw, pkgs, false);
    }

    void dump(IndentingPrintWriter pw, List<String> pkgs, boolean compact) {
        printLast24HrEvents(pw, !compact, pkgs);
        for (int interval = 0; interval < mCurrentStats.length; interval++) {
            pw.print("In-memory ");
            pw.print(intervalToString(interval));
            pw.println(" stats");
            printIntervalStats(pw, mCurrentStats[interval], !compact, true, pkgs);
        }
        if (CollectionUtils.isEmpty(pkgs)) {
            mDatabase.dump(pw, compact);
        }
    }

    void dumpDatabaseInfo(IndentingPrintWriter ipw) {
        mDatabase.dump(ipw, false);
    }

    void dumpMappings(IndentingPrintWriter ipw) {
        mDatabase.dumpMappings(ipw);
    }

    void deleteDataFor(String pkg) {
        mDatabase.deleteDataFor(pkg);
    }

    void dumpFile(IndentingPrintWriter ipw, String[] args) {
        if (args == null || args.length == 0) {
            // dump all files for every interval for specified user
            final int numIntervals = mDatabase.mSortedStatFiles.length;
            for (int interval = 0; interval < numIntervals; interval++) {
                ipw.println("interval=" + intervalToString(interval));
                ipw.increaseIndent();
                dumpFileDetailsForInterval(ipw, interval);
                ipw.decreaseIndent();
            }
        } else {
            final int interval;
            try {
                final int intervalValue = stringToInterval(args[0]);
                if (intervalValue == -1) {
                    interval = Integer.valueOf(args[0]);
                } else {
                    interval = intervalValue;
                }
            } catch (NumberFormatException nfe) {
                ipw.println("invalid interval specified.");
                return;
            }
            if (interval < 0 || interval >= mDatabase.mSortedStatFiles.length) {
                ipw.println("the specified interval does not exist.");
                return;
            }
            if (args.length == 1) {
                // dump all files in the specified interval
                dumpFileDetailsForInterval(ipw, interval);
            } else {
                // dump details only for the specified filename
                final long filename;
                try {
                    filename = Long.valueOf(args[1]);
                } catch (NumberFormatException nfe) {
                    ipw.println("invalid filename specified.");
                    return;
                }
                final IntervalStats stats = mDatabase.readIntervalStatsForFile(interval, filename);
                if (stats == null) {
                    ipw.println("the specified filename does not exist.");
                    return;
                }
                dumpFileDetails(ipw, stats, Long.valueOf(args[1]));
            }
        }
    }

    private void dumpFileDetailsForInterval(IndentingPrintWriter ipw, int interval) {
        final LongSparseArray<AtomicFile> files = mDatabase.mSortedStatFiles[interval];
        final int numFiles = files.size();
        for (int i = 0; i < numFiles; i++) {
            final long filename = files.keyAt(i);
            final IntervalStats stats = mDatabase.readIntervalStatsForFile(interval, filename);
            dumpFileDetails(ipw, stats, filename);
            ipw.println();
        }
    }

    private void dumpFileDetails(IndentingPrintWriter ipw, IntervalStats stats, long filename) {
        ipw.println("file=" + filename);
        ipw.increaseIndent();
        printIntervalStats(ipw, stats, false, false, null);
        ipw.decreaseIndent();
    }

    static String formatDateTime(long dateTime, boolean pretty) {
        if (pretty) {
            return "\"" + sDateFormat.format(dateTime)+ "\"";
        }
        return Long.toString(dateTime);
    }

    private String formatElapsedTime(long elapsedTime, boolean pretty) {
        if (pretty) {
            return "\"" + DateUtils.formatElapsedTime(elapsedTime / 1000) + "\"";
        }
        return Long.toString(elapsedTime);
    }

    static void printEvent(IndentingPrintWriter pw, Event event, boolean prettyDates) {
        pw.printPair("time", formatDateTime(event.mTimeStamp, prettyDates));
        pw.printPair("type", eventToString(event.mEventType));
        pw.printPair("package", event.mPackage);
        if (event.mClass != null) {
            pw.printPair("class", event.mClass);
        }
        if (event.mConfiguration != null) {
            pw.printPair("config", Configuration.resourceQualifierString(event.mConfiguration));
        }
        if (event.mShortcutId != null) {
            pw.printPair("shortcutId", event.mShortcutId);
        }
        if (event.mEventType == Event.STANDBY_BUCKET_CHANGED) {
            pw.printPair("standbyBucket", event.getAppStandbyBucket());
            pw.printPair("reason", UsageStatsManager.reasonToString(event.getStandbyReason()));
        } else if (event.mEventType == Event.ACTIVITY_RESUMED
                || event.mEventType == Event.ACTIVITY_PAUSED
                || event.mEventType == Event.ACTIVITY_STOPPED) {
            pw.printPair("instanceId", event.getInstanceId());
        }

        if (event.getTaskRootPackageName() != null) {
            pw.printPair("taskRootPackage", event.getTaskRootPackageName());
        }

        if (event.getTaskRootClassName() != null) {
            pw.printPair("taskRootClass", event.getTaskRootClassName());
        }

        if (event.mNotificationChannelId != null) {
            pw.printPair("channelId", event.mNotificationChannelId);
        }

        if ((event.mEventType == Event.USER_INTERACTION) && (event.mExtras != null)) {
            pw.print(event.mExtras.toString());
        }
        pw.printHexPair("flags", event.mFlags);
        pw.println();
    }

    void printLast24HrEvents(IndentingPrintWriter pw, boolean prettyDates,
            final List<String> pkgs) {
        final long endTime = System.currentTimeMillis();
        UnixCalendar yesterday = new UnixCalendar(endTime);
        yesterday.addDays(-1);

        final long beginTime = yesterday.getTimeInMillis();

        List<Event> events = queryStats(INTERVAL_DAILY,
                beginTime, endTime, new StatCombiner<Event>() {
                    @Override
                    public boolean combine(IntervalStats stats, boolean mutable,
                            List<Event> accumulatedResult) {
                        final int startIndex = stats.events.firstIndexOnOrAfter(beginTime);
                        final int size = stats.events.size();
                        for (int i = startIndex; i < size; i++) {
                            if (stats.events.get(i).mTimeStamp >= endTime) {
                                return false;
                            }

                            Event event = stats.events.get(i);
                            if (!CollectionUtils.isEmpty(pkgs) && !pkgs.contains(event.mPackage)) {
                                continue;
                            }
                            accumulatedResult.add(event);
                        }
                        return true;
                    }
                }, false);

        pw.print("Last 24 hour events (");
        if (prettyDates) {
            pw.printPair("timeRange", "\"" + DateUtils.formatDateRange(mContext,
                    beginTime, endTime, sDateFormatFlags) + "\"");
        } else {
            pw.printPair("beginTime", beginTime);
            pw.printPair("endTime", endTime);
        }
        pw.println(")");
        if (events != null) {
            pw.increaseIndent();
            for (Event event : events) {
                printEvent(pw, event, prettyDates);
            }
            pw.decreaseIndent();
        }
    }

    void printEventAggregation(IndentingPrintWriter pw, String label,
            IntervalStats.EventTracker tracker, boolean prettyDates) {
        if (tracker.count != 0 || tracker.duration != 0) {
            pw.print(label);
            pw.print(": ");
            pw.print(tracker.count);
            pw.print("x for ");
            pw.print(formatElapsedTime(tracker.duration, prettyDates));
            if (tracker.curStartTime != 0) {
                pw.print(" (now running, started at ");
                formatDateTime(tracker.curStartTime, prettyDates);
                pw.print(")");
            }
            pw.println();
        }
    }

    void printIntervalStats(IndentingPrintWriter pw, IntervalStats stats,
            boolean prettyDates, boolean skipEvents, List<String> pkgs) {
        if (prettyDates) {
            pw.printPair("timeRange", "\"" + DateUtils.formatDateRange(mContext,
                    stats.beginTime, stats.endTime, sDateFormatFlags) + "\"");
        } else {
            pw.printPair("beginTime", stats.beginTime);
            pw.printPair("endTime", stats.endTime);
        }
        pw.println();
        pw.increaseIndent();
        pw.println("packages");
        pw.increaseIndent();
        final ArrayMap<String, UsageStats> pkgStats = stats.packageStats;
        final int pkgCount = pkgStats.size();
        for (int i = 0; i < pkgCount; i++) {
            final UsageStats usageStats = pkgStats.valueAt(i);
            if (!CollectionUtils.isEmpty(pkgs) && !pkgs.contains(usageStats.mPackageName)) {
                continue;
            }
            pw.printPair("package", usageStats.mPackageName);
            pw.printPair("totalTimeUsed",
                    formatElapsedTime(usageStats.mTotalTimeInForeground, prettyDates));
            pw.printPair("lastTimeUsed", formatDateTime(usageStats.mLastTimeUsed, prettyDates));
            pw.printPair("totalTimeVisible",
                    formatElapsedTime(usageStats.mTotalTimeVisible, prettyDates));
            pw.printPair("lastTimeVisible",
                    formatDateTime(usageStats.mLastTimeVisible, prettyDates));
            pw.printPair("lastTimeComponentUsed",
                    formatDateTime(usageStats.mLastTimeComponentUsed, prettyDates));
            pw.printPair("totalTimeFS",
                    formatElapsedTime(usageStats.mTotalTimeForegroundServiceUsed, prettyDates));
            pw.printPair("lastTimeFS",
                    formatDateTime(usageStats.mLastTimeForegroundServiceUsed, prettyDates));
            pw.printPair("appLaunchCount", usageStats.mAppLaunchCount);
            pw.println();
        }
        pw.decreaseIndent();

        pw.println();
        pw.println("ChooserCounts");
        pw.increaseIndent();
        for (UsageStats usageStats : pkgStats.values()) {
            if (!CollectionUtils.isEmpty(pkgs) && !pkgs.contains(usageStats.mPackageName)) {
                continue;
            }
            pw.printPair("package", usageStats.mPackageName);
            if (usageStats.mChooserCounts != null) {
                final int chooserCountSize = usageStats.mChooserCounts.size();
                for (int i = 0; i < chooserCountSize; i++) {
                    final String action = usageStats.mChooserCounts.keyAt(i);
                    final ArrayMap<String, Integer> counts = usageStats.mChooserCounts.valueAt(i);
                    final int annotationSize = counts.size();
                    for (int j = 0; j < annotationSize; j++) {
                        final String key = counts.keyAt(j);
                        final int count = counts.valueAt(j);
                        if (count != 0) {
                            pw.printPair("ChooserCounts", action + ":" + key + " is " +
                                    Integer.toString(count));
                            pw.println();
                        }
                    }
                }
            }
            pw.println();
        }
        pw.decreaseIndent();

        if (CollectionUtils.isEmpty(pkgs)) {
            pw.println("configurations");
            pw.increaseIndent();
            final ArrayMap<Configuration, ConfigurationStats> configStats = stats.configurations;
            final int configCount = configStats.size();
            for (int i = 0; i < configCount; i++) {
                final ConfigurationStats config = configStats.valueAt(i);
                pw.printPair("config", Configuration.resourceQualifierString(
                        config.mConfiguration));
                pw.printPair("totalTime", formatElapsedTime(config.mTotalTimeActive, prettyDates));
                pw.printPair("lastTime", formatDateTime(config.mLastTimeActive, prettyDates));
                pw.printPair("count", config.mActivationCount);
                pw.println();
            }
            pw.decreaseIndent();
            pw.println("event aggregations");
            pw.increaseIndent();
            printEventAggregation(pw, "screen-interactive", stats.interactiveTracker,
                    prettyDates);
            printEventAggregation(pw, "screen-non-interactive", stats.nonInteractiveTracker,
                    prettyDates);
            printEventAggregation(pw, "keyguard-shown", stats.keyguardShownTracker,
                    prettyDates);
            printEventAggregation(pw, "keyguard-hidden", stats.keyguardHiddenTracker,
                    prettyDates);
            pw.decreaseIndent();
        }

        // The last 24 hours of events is already printed in the non checkin dump
        // No need to repeat here.
        if (!skipEvents) {
            pw.println("events");
            pw.increaseIndent();
            final EventList events = stats.events;
            final int eventCount = events != null ? events.size() : 0;
            for (int i = 0; i < eventCount; i++) {
                final Event event = events.get(i);
                if (!CollectionUtils.isEmpty(pkgs) && !pkgs.contains(event.mPackage)) {
                    continue;
                }
                printEvent(pw, event, prettyDates);
            }
            pw.decreaseIndent();
        }
        pw.decreaseIndent();
    }

    public static String intervalToString(int interval) {
        switch (interval) {
            case INTERVAL_DAILY:
                return "daily";
            case INTERVAL_WEEKLY:
                return "weekly";
            case INTERVAL_MONTHLY:
                return "monthly";
            case INTERVAL_YEARLY:
                return "yearly";
            default:
                return "?";
        }
    }

    private static int stringToInterval(String interval) {
        switch (interval.toLowerCase()) {
            case "daily":
                return INTERVAL_DAILY;
            case "weekly":
                return INTERVAL_WEEKLY;
            case "monthly":
                return INTERVAL_MONTHLY;
            case "yearly":
                return INTERVAL_YEARLY;
            default:
                return -1;
        }
    }

    static String eventToString(int eventType) {
        switch (eventType) {
            case Event.NONE:
                return "NONE";
            case Event.ACTIVITY_PAUSED:
                return "ACTIVITY_PAUSED";
            case Event.ACTIVITY_RESUMED:
                return "ACTIVITY_RESUMED";
            case Event.FOREGROUND_SERVICE_START:
                return "FOREGROUND_SERVICE_START";
            case Event.FOREGROUND_SERVICE_STOP:
                return "FOREGROUND_SERVICE_STOP";
            case Event.ACTIVITY_STOPPED:
                return "ACTIVITY_STOPPED";
            case Event.END_OF_DAY:
                return "END_OF_DAY";
            case Event.ROLLOVER_FOREGROUND_SERVICE:
                return "ROLLOVER_FOREGROUND_SERVICE";
            case Event.CONTINUE_PREVIOUS_DAY:
                return "CONTINUE_PREVIOUS_DAY";
            case Event.CONTINUING_FOREGROUND_SERVICE:
                return "CONTINUING_FOREGROUND_SERVICE";
            case Event.CONFIGURATION_CHANGE:
                return "CONFIGURATION_CHANGE";
            case Event.SYSTEM_INTERACTION:
                return "SYSTEM_INTERACTION";
            case Event.USER_INTERACTION:
                return "USER_INTERACTION";
            case Event.SHORTCUT_INVOCATION:
                return "SHORTCUT_INVOCATION";
            case Event.CHOOSER_ACTION:
                return "CHOOSER_ACTION";
            case Event.NOTIFICATION_SEEN:
                return "NOTIFICATION_SEEN";
            case Event.STANDBY_BUCKET_CHANGED:
                return "STANDBY_BUCKET_CHANGED";
            case Event.NOTIFICATION_INTERRUPTION:
                return "NOTIFICATION_INTERRUPTION";
            case Event.SLICE_PINNED:
                return "SLICE_PINNED";
            case Event.SLICE_PINNED_PRIV:
                return "SLICE_PINNED_PRIV";
            case Event.SCREEN_INTERACTIVE:
                return "SCREEN_INTERACTIVE";
            case Event.SCREEN_NON_INTERACTIVE:
                return "SCREEN_NON_INTERACTIVE";
            case Event.KEYGUARD_SHOWN:
                return "KEYGUARD_SHOWN";
            case Event.KEYGUARD_HIDDEN:
                return "KEYGUARD_HIDDEN";
            case Event.DEVICE_SHUTDOWN:
                return "DEVICE_SHUTDOWN";
            case Event.DEVICE_STARTUP:
                return "DEVICE_STARTUP";
            case Event.USER_UNLOCKED:
                return "USER_UNLOCKED";
            case Event.USER_STOPPED:
                return "USER_STOPPED";
            case Event.LOCUS_ID_SET:
                return "LOCUS_ID_SET";
            case Event.APP_COMPONENT_USED:
                return "APP_COMPONENT_USED";
            default:
                return "UNKNOWN_TYPE_" + eventType;
        }
    }

    byte[] getBackupPayload(String key){
        checkAndGetTimeLocked();
        persistActiveStats();
        return mDatabase.getBackupPayload(key);
    }

    Set<String> applyRestoredPayload(String key, byte[] payload) {
        checkAndGetTimeLocked();
        return mDatabase.applyRestoredPayload(key, payload);
    }
}
