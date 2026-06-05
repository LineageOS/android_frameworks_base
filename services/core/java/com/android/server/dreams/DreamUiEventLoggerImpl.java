/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.dreams;

import android.annotation.Hide;
import android.util.MathUtils;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.UiEventLogger;
import com.android.internal.util.FrameworkStatsLog;

/**
 * Standard implementation of DreamUiEventLogger, writing to FrameworkStatsLog.
 *
 * <p>See DreamUiEventReported atom in atoms.proto for more context.
 */
@Hide
public class DreamUiEventLoggerImpl implements DreamUiEventLogger {
    private final String[] mLoggableDreamPrefixes;
    private final Injector mInjector;

    @Hide
    @VisibleForTesting
    public interface Injector {
        /** Writes a DreamUiEventReported atom to statsd. */
        void write(
                int atom,
                int uid,
                int eventId,
                int instanceId,
                String dreamComponentName,
                int deviceAngle);
    }

    DreamUiEventLoggerImpl(String[] loggableDreamPrefixes) {
        this(
                loggableDreamPrefixes,
                (atom, uid, eventId, instanceId, dreamComponentName, deviceAngle) -> {
                    FrameworkStatsLog.write(
                            atom, uid, eventId, instanceId, dreamComponentName, deviceAngle);
                });
    }

    @VisibleForTesting
    DreamUiEventLoggerImpl(String[] loggableDreamPrefixes, Injector injector) {
        mLoggableDreamPrefixes = loggableDreamPrefixes;
        mInjector = injector;
    }

    @Override
    public void log(UiEventLogger.UiEventEnum event, String dreamComponentName, int deviceAngle) {
        final int eventID = event.getId();
        if (eventID <= 0) {
            return;
        }

        mInjector.write(
                FrameworkStatsLog.DREAM_UI_EVENT_REPORTED,
                /* uid = 1 */ 0,
                /* event_id = 2 */ eventID,
                /* instance_id = 3 */ 0,
                /* dream_component_name = 4 */
                isFirstPartyDream(dreamComponentName) ? dreamComponentName : "other",
                /* device_angle_degrees = 5 */ sanitizeAngle(deviceAngle));
    }

    private static int sanitizeAngle(int deviceAngle) {
        if (deviceAngle == INVALID_ANGLE) {
            return INVALID_ANGLE;
        }
        return MathUtils.constrain(deviceAngle, 0, 360);
    }

    private boolean isFirstPartyDream(String dreamComponentName) {
        for (int i = 0; i < mLoggableDreamPrefixes.length; ++i) {
            if (dreamComponentName.startsWith(mLoggableDreamPrefixes[i])) {
                return true;
            }
        }
        return false;
    }
}
