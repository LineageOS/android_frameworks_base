/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.screencapture.record.control.shared.model;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Parameters for customizing the screen recording UI. */
public record RecordingUiParameters(
        @NonNull BooleanSetting selfie,
        @NonNull BooleanSetting markup,
        @NonNull BooleanSetting touches,
        @NonNull BooleanSetting micAudio,
        @NonNull BooleanSetting deviceAudio,
        @NonNull BooleanSetting lowQuality,
        @NonNull BooleanSetting longerDuration,
        @NonNull BooleanSetting hevc,
        boolean isScreenshotAllowed,
        boolean shouldShowPostRecording,
        @NonNull Set<Integer> recordingTargets,
        @Nullable @RecordingTarget Integer defaultRecordingTarget,
        @Nullable CallerParameters caller,
        @Nullable Uri outputUri
) implements Parcelable {

    public RecordingUiParameters(
    ) {
        this(
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                new BooleanSetting(),
                true,
                true,
                Set.of(RecordingTarget.ENTIRE_SCREEN, RecordingTarget.SINGLE_APP),
                null,
                null,
                null);
    }

    public RecordingUiParameters {
        Objects.requireNonNull(selfie, "selfie setting can't be null");
        Objects.requireNonNull(markup, "markup setting can't be null");
        Objects.requireNonNull(touches, "touches setting can't be null");
        Objects.requireNonNull(micAudio, "micAudio setting can't be null");
        Objects.requireNonNull(deviceAudio, "deviceAudio setting can't be null");
        Objects.requireNonNull(lowQuality, "lowQuality setting can't be null");
        Objects.requireNonNull(longerDuration, "longerDuration setting can't be null");
        Objects.requireNonNull(hevc, "hevc setting can't be null");
        require(!recordingTargets.isEmpty(),
                "At least one recording target must be available for recording");
        require(defaultRecordingTarget == null || recordingTargets.contains(defaultRecordingTarget),
                "defaultRecordingTarget must be from recordingTargets when set");
    }

    private RecordingUiParameters(Parcel parcel) {
        this(
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                readBooleanSetting(parcel),
                parcel.readBoolean(),
                parcel.readBoolean(),
                readTargets(parcel),
                parcel.readBoolean() ? parcel.readInt() : null,
                parcel.readBoolean() ? parcel.readParcelable(
                        CallerParameters.class.getClassLoader(),
                        CallerParameters.class) : null,
                parcel.readBoolean()
                        ? parcel.readParcelable(Uri.class.getClassLoader(), Uri.class)
                        : null);
    }

    private static BooleanSetting readBooleanSetting(Parcel parcel) {
        BooleanSetting setting =
                parcel.readParcelable(
                        BooleanSetting.class.getClassLoader(), BooleanSetting.class);
        return setting != null ? setting : new BooleanSetting();
    }

    private static Set<Integer> readTargets(Parcel parcel) {
        int[] targetsArray = parcel.createIntArray();
        if (targetsArray == null || targetsArray.length == 0) {
            return Collections.emptySet();
        }
        Set<Integer> targets = new HashSet<>();
        for (int target : targetsArray) {
            targets.add(target);
        }
        return targets;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeParcelable(selfie, flags);
        dest.writeParcelable(markup, flags);
        dest.writeParcelable(touches, flags);
        dest.writeParcelable(micAudio, flags);
        dest.writeParcelable(deviceAudio, flags);
        dest.writeParcelable(lowQuality, flags);
        dest.writeParcelable(longerDuration, flags);
        dest.writeParcelable(hevc, flags);
        dest.writeBoolean(isScreenshotAllowed);
        dest.writeBoolean(shouldShowPostRecording);
        int[] targetsArray = new int[recordingTargets.size()];
        int i = 0;
        for (Integer target : recordingTargets) {
            targetsArray[i++] = target;
        }
        dest.writeIntArray(targetsArray);
        dest.writeBoolean(defaultRecordingTarget != null);
        if (defaultRecordingTarget != null) {
            dest.writeInt(defaultRecordingTarget);
        }
        dest.writeBoolean(caller != null);
        if (caller != null) {
            dest.writeParcelable(caller, flags);
        }
        dest.writeBoolean(outputUri != null);
        if (outputUri != null) {
            dest.writeParcelable(outputUri, flags);
        }
    }

    public static final Creator<RecordingUiParameters> CREATOR =
            new Creator<>() {
                @Override
                public RecordingUiParameters createFromParcel(Parcel parcel) {
                    return new RecordingUiParameters(parcel);
                }

                @Override
                public RecordingUiParameters[] newArray(int size) {
                    return new RecordingUiParameters[size];
                }
            };

    private static void require(boolean predicate, String message) {
        if (!predicate) {
            throw new IllegalArgumentException(message);
        }
    }
}
