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

package com.android.server.timezonedetector;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.timezone.CountryTimeZones;
import android.timezone.CountryTimeZones.TimeZoneMapping;
import android.timezone.TimeZoneFinder;
import android.util.ArrayMap;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Implementation of the home time zone detector.
 *
 * <p>Known limitations: The Home Time Zone (HTZ) detection algorithm faces a structural limitation
 * when evaluating devices equipped with Dual IMSI SIM cards. When the SIM card decides to use its
 * fallback profile to attach to the network, the modem presents this secondary identity to the
 * Android OS. This hardware behavior creates a false "roaming" state. In this case, the HTZ
 * algorithm will directly resolve to the single time zone of that fallback country.
 */
public class HomeTimeZoneDetectorImpl implements HomeTimeZoneDetector {

    /**
     * The minimum number of days the device must be in the home country before the home time zone
     * can be confidently detected.
     */
    private static final int MIN_DAYS_LOCAL_LIMIT = 3;

    /**
     * The minimum number of days the device must be roaming before a new time zone can be
     * confidently detected.
     */
    private static final int MIN_DAYS_ROAMING_LIMIT = 7;

    /**
     * The maximum number of days to wait before forcing a decision if the confidence threshold
     * hasn't been reached organically.
     */
    private static final int MAX_DAYS_LIMIT = 15;

    /** The decay factor applied to all existing time zone scores every day. */
    private static final float DECAY_FACTOR = 0.9f;

    /** The target confidence threshold required to lock in a time zone. */
    private static final float CONFIDENCE_THRESHOLD = 0.85f;

    /** The fallback confidence threshold used if the max days limit is reached. */
    private static final float MIN_CONFIDENCE_THRESHOLD = 0.70f;

    /**
     * The base daily score increment applied when a time zone is observed. This calculates the
     * exact base value needed to accumulate a {@code CONFIDENCE_THRESHOLD} confidence score
     * precisely on {@code MIN_DAYS_ROAMING_LIMIT}.
     */
    private static final float INCREMENT =
            (float)
                    ((CONFIDENCE_THRESHOLD * (1.0f - DECAY_FACTOR))
                            / (1.0f - Math.pow(DECAY_FACTOR, MIN_DAYS_ROAMING_LIMIT)));

    /**
     * The local multiplier applied to the increment when the device is in its home country. This
     * multiplier ensures the accumulated score reaches the {@code CONFIDENCE_THRESHOLD} strictly on
     * {@code MIN_DAYS_LOCAL_LIMIT}, rather than on {@code MIN_DAYS_ROAMING_LIMIT}.
     */
    private static final float BOOST_MAIN_SIM_COUNTRY =
            (float)
                    ((1.0f - Math.pow(DECAY_FACTOR, MIN_DAYS_ROAMING_LIMIT))
                            / (1.0f - Math.pow(DECAY_FACTOR, MIN_DAYS_LOCAL_LIMIT)));

    @VisibleForTesting
    static final class State {
        Map<String, Float> timeZoneScores = new ArrayMap<>();
        int daysChecked = 0;
        long lastCheckEpochMillis = 0;
    }

    private volatile boolean mIsCancelled = false;

    private final Context mContext;
    private final Callback mCallback;
    private final AtomicFile mStateFile;
    private final @Nullable TelephonyManager mTelephonyManager;
    private final PackageManager mPackageManager;
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private State mState;

    public HomeTimeZoneDetectorImpl(
            Context context, @Nullable TelephonyManager telephonyManager, Callback callback) {
        this(context, telephonyManager, callback, Environment.getDataSystemDirectory());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public HomeTimeZoneDetectorImpl(
            Context context,
            @Nullable TelephonyManager telephonyManager,
            Callback callback,
            File dataDir) {
        mContext = context;
        mTelephonyManager = telephonyManager;
        mCallback = callback;
        mPackageManager = context.getPackageManager();
        File timeDir = new File(dataDir, "time");
        if (!timeDir.exists() && !timeDir.mkdirs()) {
            Slog.e(
                    TimeZoneDetectorService.TAG,
                    "Failed to create time directory for HomeTimeZoneDetector");
        }
        mStateFile = new AtomicFile(new File(timeDir, "home_time_zone_state.xml"));

        readState();
        if (this.mState == null) {
            this.mState = new State();
        }
    }

    @Override
    public void cancel() {
        mIsCancelled = true;
    }

    private void stopDetection() {
        synchronized (mLock) {
            mStateFile.delete();
            mState = null;
        }
    }

    @Override
    @RequiresPermission(Manifest.permission.INTERACT_ACROSS_USERS)
    public void runDetection() {
        synchronized (mLock) {
            try {
                if (mIsCancelled) {
                    return;
                }
                if (isHomeTimeZoneSet() || isHomeTimeZoneOptOut()) {
                    stopDetection();
                    return;
                }
                runSimpleDetection();
            } finally {
                mCallback.onDetectionFinished();
            }
        }
    }

    /**
     * Before any complex math is run, the system evaluates the device's current state to see if a
     * HTZ detector can infer the time zone immediately or even whether it should stop.
     */
    @RequiresPermission(Manifest.permission.INTERACT_ACROSS_USERS)
    private void runSimpleDetection() {
        if (mIsCancelled) {
            return;
        }

        if (!isTelephonySupported() || !isSimInstalled()) {
            runAdvancedDetection();
            return;
        }

        String simCountryIso = getSimCountryIso();
        if (TextUtils.isEmpty(simCountryIso)) {
            runAdvancedDetection();
            return;
        }

        List<String> timeZones = getTimeZonesForCountry(simCountryIso);

        if (timeZones.size() == 1) {
            setHomeTimeZoneIfRequired(timeZones.getFirst());
        } else {
            runAdvancedDetection();
        }
    }

    /** Over multiple days, observation scores are accumulated to reach a confidence threshold. */
    @RequiresPermission(Manifest.permission.INTERACT_ACROSS_USERS)
    private void runAdvancedDetection() {
        if (mIsCancelled) {
            return;
        }

        long currentTimeMillis = System.currentTimeMillis();
        String currentZone = TimeZone.getDefault().getID();

        // 1. Fetch IPC/Telephony data outside the lock to avoid ANRs and contention
        boolean isLocal = isDeviceInMainSimCountry();
        String simCountryIso = getSimCountryIso();
        List<String> simZones = getTimeZonesForCountry(simCountryIso);

        String defaultSimZone = null;
        if (!simZones.isEmpty()) {
            CountryTimeZones countryTimeZones =
                    TimeZoneFinder.getInstance()
                            .lookupCountryTimeZones(simCountryIso.toLowerCase(Locale.ROOT));
            if (countryTimeZones != null) {
                defaultSimZone = countryTimeZones.getDefaultTimeZoneId();
            }
        }

        String zoneToSet = null;

        // 2. Perform synchronized state updates
        synchronized (mLock) {
            if (mState.lastCheckEpochMillis > 0
                    && isWithinMinimumInterval(mState.lastCheckEpochMillis, currentTimeMillis)) {
                return;
            }

            mState.daysChecked++;
            mState.lastCheckEpochMillis = currentTimeMillis;

            // Apply decay to all existing scores. Avoid replaceAll() lambda allocations
            // for GC perf.
            for (Map.Entry<String, Float> entry : mState.timeZoneScores.entrySet()) {
                entry.setValue(entry.getValue() * DECAY_FACTOR);
            }

            // Add new value based on Local vs Roaming
            float dailyValue = (isLocal ? BOOST_MAIN_SIM_COUNTRY : 1.0f) * INCREMENT;
            float currentScore = mState.timeZoneScores.getOrDefault(currentZone, 0.0f);
            mState.timeZoneScores.put(currentZone, currentScore + dailyValue);

            zoneToSet = evaluateTimeZoneScoresLocked(simCountryIso, simZones, defaultSimZone);
        }

        // 3. Perform actions and IO outside the lock
        if (zoneToSet != null) {
            setHomeTimeZoneIfRequired(zoneToSet);
        } else {
            writeState();
        }
    }

    /**
     * Evaluates the current time zone scores to determine the best matching time zone. If the
     * highest score is greater or equal to the CONFIDENCE_THRESHOLD, it returns this time zone as
     * the detected location. If MAX_DAYS_LIMIT is reached, it returns a fallback time zone
     * based on the provided SIM country and time zone hierarchy. Returns null if undecided.
     */
    @GuardedBy("mLock")
    private String evaluateTimeZoneScoresLocked(
            String simCountryIso, List<String> simZones, String defaultSimZone) {
        if (mState.timeZoneScores.isEmpty()) {
            return null;
        }

        // Find max entry manually to avoid Collections.max() Comparator overhead in system server
        String topZone = null;
        float topScore = -1.0f;
        for (Map.Entry<String, Float> entry : mState.timeZoneScores.entrySet()) {
            if (entry.getValue() > topScore) {
                topScore = entry.getValue();
                topZone = entry.getKey();
            }
        }

        if (topScore >= CONFIDENCE_THRESHOLD) {
            return topZone;
        }

        // Not confident enough yet, wait for more data (up to MAX_DAYS_LIMIT days)
        if (mState.daysChecked < MAX_DAYS_LIMIT) {
            return null;
        }

        if (topScore >= MIN_CONFIDENCE_THRESHOLD) {
            return topZone;
        }

        if (!simZones.isEmpty()) {
            String bestSimZone = null;
            float bestSimScore = 0.0f;

            for (String zone : simZones) {
                Float score = mState.timeZoneScores.get(zone);

                if (score != null && score > bestSimScore) {
                    bestSimScore = score;
                    bestSimZone = zone;
                }
            }

            if (bestSimZone != null) {
                // Pick the best scored time zone of default SIM's country
                return bestSimZone;
            } else if (!TextUtils.isEmpty(defaultSimZone)) {
                // Default fallback: "standard" time zone of the SIM's main country
                return defaultSimZone;
            }
        }

        // Catch-all: Pick the best scored time zone overall if a SIM country exists
        // (Prevents blindly setting fallback time zones when device has no SIM network state)
        if (!TextUtils.isEmpty(simCountryIso)) {
            return topZone;
        }

        return null;
    }

    @NonNull
    private List<String> getTimeZonesForCountry(@Nullable String countryIso) {
        if (TextUtils.isEmpty(countryIso)) {
            return List.of();
        }

        CountryTimeZones countryTimeZones =
                TimeZoneFinder.getInstance()
                        .lookupCountryTimeZones(countryIso.toLowerCase(Locale.ROOT));

        if (countryTimeZones == null) {
            return List.of();
        }

        List<TimeZoneMapping> mappings =
                countryTimeZones.getEffectiveTimeZoneMappingsAt(System.currentTimeMillis());
        // Avoid Java Stream APIs for system server performance/GC overhead
        List<String> timeZoneIds = new ArrayList<>(mappings.size());
        for (int i = 0; i < mappings.size(); i++) {
            timeZoneIds.add(mappings.get(i).getTimeZoneId());
        }
        return timeZoneIds;
    }

    @RequiresPermission(Manifest.permission.INTERACT_ACROSS_USERS)
    private boolean setHomeTimeZoneIfRequired(String timeZoneId) {
        if (isHomeTimeZoneSet() || isHomeTimeZoneOptOut()) {
            stopDetection();
            return false;
        }

        TimeZoneDetectorService.setHomeTimeZone(mContext, timeZoneId);

        stopDetection();
        return true;
    }

    private boolean isWithinMinimumInterval(long timestamp1, long timestamp2) {
        // 20 hours is used instead of 24 to account for minor variations in execution times
        // and prevent inadvertently dropping a daily update if the job runs slightly early.
        return Math.abs(timestamp1 - timestamp2) < TimeUnit.HOURS.toMillis(20);
    }

    private boolean isHomeTimeZoneSet() {
        return TimeZoneDetectorService.isHomeTimeZoneSet(mContext);
    }

    private boolean isHomeTimeZoneOptOut() {
        return TimeZoneDetectorService.isHomeTimeZoneOptOut(mContext);
    }

    private boolean isTelephonySupported() {
        return mPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY);
    }

    private boolean isSimInstalled() {
        return mTelephonyManager != null
                && mTelephonyManager.getSimState() == TelephonyManager.SIM_STATE_READY;
    }

    @VisibleForTesting
    void setDaysCheckedForTests(int days) {
        synchronized (mLock) {
            if (mState != null) {
                mState.daysChecked = days;
            }
        }
    }

    @VisibleForTesting
    State getStateForTests() {
        synchronized (mLock) {
            return mState;
        }
    }

    @VisibleForTesting
    void clearLastCheckEpochMillisForTests() {
        synchronized (mLock) {
            if (mState != null) {
                mState.lastCheckEpochMillis = 0;
            }
        }
    }

    private String getSimCountryIso() {
        return mTelephonyManager != null ? mTelephonyManager.getSimCountryIso() : null;
    }

    private String getNetworkCountryIso() {
        return mTelephonyManager != null ? mTelephonyManager.getNetworkCountryIso() : null;
    }

    private boolean isDeviceInMainSimCountry() {
        String simCountry = getSimCountryIso();
        String networkCountry = getNetworkCountryIso();

        return simCountry != null && simCountry.equalsIgnoreCase(networkCountry);
    }

    @VisibleForTesting
    void writeState() {
        State snapshot;
        synchronized (mLock) {
            if (mState == null) {
                return;
            }
            snapshot = new State();
            snapshot.daysChecked = mState.daysChecked;
            snapshot.lastCheckEpochMillis = mState.lastCheckEpochMillis;
            snapshot.timeZoneScores.putAll(mState.timeZoneScores);
        }

        FileOutputStream fos = null;
        try {
            fos = mStateFile.startWrite();
            TypedXmlSerializer serializer = Xml.resolveSerializer(fos);
            serializer.startDocument(null, true);
            serializer.startTag(null, "state");
            serializer.attributeInt(null, "daysChecked", snapshot.daysChecked);
            serializer.attributeLong(null, "lastCheckEpochMillis", snapshot.lastCheckEpochMillis);
            for (Map.Entry<String, Float> entry : snapshot.timeZoneScores.entrySet()) {
                serializer.startTag(null, "tz");
                serializer.attribute(null, "id", entry.getKey());
                serializer.attributeFloat(null, "score", entry.getValue());
                serializer.endTag(null, "tz");
            }
            serializer.endTag(null, "state");
            serializer.endDocument();
            mStateFile.finishWrite(fos);
        } catch (IOException e) {
            mStateFile.failWrite(fos);
        }
    }

    @VisibleForTesting
    void readState() {
        if (!mStateFile.getBaseFile().exists()) {
            return;
        }

        State parsedState = null;
        try (FileInputStream fis = mStateFile.openRead()) {
            TypedXmlPullParser parser = Xml.resolvePullParser(fis);
            int type;
            while ((type = parser.next()) != TypedXmlPullParser.END_DOCUMENT) {
                if (type == TypedXmlPullParser.START_TAG && "state".equals(parser.getName())) {
                    parsedState = new State();
                    parsedState.daysChecked = parser.getAttributeInt(null, "daysChecked");
                    parsedState.lastCheckEpochMillis =
                            parser.getAttributeLong(null, "lastCheckEpochMillis");
                } else if (type == TypedXmlPullParser.START_TAG
                        && "tz".equals(parser.getName())) {
                    String id = parser.getAttributeValue(null, "id");
                    float score = parser.getAttributeFloat(null, "score");
                    if (parsedState != null) {
                        parsedState.timeZoneScores.put(id, score);
                    }
                }
            }
        } catch (Exception e) {
            // Start fresh if unreadable
            parsedState = null;

            Slog.w(
                    TimeZoneDetectorService.TAG,
                    "Failed to read home time zone state file: " + e.getMessage());
        }

        synchronized (mLock) {
            mState = parsedState;
        }
    }
}
