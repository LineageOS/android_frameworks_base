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
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Models the status of a screen recording.
 */
public abstract class Status implements Parcelable {

    public static final int STATUS_STOPPED = 1;
    public static final int STATUS_CANCELLED = 2;
    public static final int STATUS_STARTED = 3;
    public static final int STATUS_SAVED = 4;
    public static final int STATUS_NOT_SAVED = 5;

    /**
     * Current status of a screen recording. One of the STATUS_*
     */
    public final int status;

    private Status(int status) {
        if (status != STATUS_STOPPED
                && status != STATUS_CANCELLED
                && status != STATUS_STARTED
                && status != STATUS_SAVED
                && status != STATUS_NOT_SAVED
        ) {
            throw new IllegalArgumentException("Unknown status=" + status);
        }
        this.status = status;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(status);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Emitted when user closes the UI without starting the recording
     */
    public static Status cancelled() {
        return BasicStatus.CANCELLED;
    }

    /**
     * Emitted when user starts the recording
     */
    public static Status started() {
        return BasicStatus.STARTED;
    }

    /**
     * Emitted when user stops the recording.
     */
    public static Status stopped() {
        return BasicStatus.STOPPED;
    }

    /**
     * Emitted when System UI finishes saving a screen recording
     */
    public static Status saved(@NonNull Uri uri) {
        Objects.requireNonNull(uri, "uri can't be null");
        return new Saved(uri);
    }


    /**
     * Emitted when System UI couldn't save a screen recording
     */
    public static Status notSaved() {
        return BasicStatus.NOT_SAVED;
    }

    public static final Parcelable.Creator<Status> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public Status createFromParcel(Parcel source) {
                    int statusValue = source.readInt();
                    return switch (statusValue) {
                        case STATUS_STOPPED -> stopped();
                        case STATUS_STARTED -> started();
                        case STATUS_CANCELLED -> cancelled();
                        case STATUS_SAVED -> {
                            final Uri uri =
                                    source.readParcelable(
                                            Uri.class.getClassLoader(), Uri.class);
                            Objects.requireNonNull(uri, "failed to read uri from parcel");
                            yield saved(uri);
                        }
                        case STATUS_NOT_SAVED -> notSaved();
                        default -> throw new IllegalArgumentException(
                                "Unknown status=" + statusValue);
                    };
                }

                @Override
                public Status[] newArray(int size) {
                    return new Status[size];
                }
            };

    /**
     * @see Status#saved(Uri)
     */
    public static final class Saved extends Status {
        @NonNull
        public final Uri uri;

        private Saved(@NonNull Uri uri) {
            super(STATUS_SAVED);
            this.uri = uri;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeParcelable(uri, flags);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            return Objects.equals(uri, ((Saved) o).uri);
        }

        @Override
        public int hashCode() {
            return Objects.hash(uri);
        }

        @Override
        public String toString() {
            return "Saved(uri=" + uri + ")";
        }
    }


    private static final class BasicStatus extends Status {

        private static final Status CANCELLED = new BasicStatus(STATUS_CANCELLED, "Cancelled");
        private static final Status STARTED = new BasicStatus(STATUS_STARTED, "Started");
        private static final Status STOPPED = new BasicStatus(STATUS_STOPPED, "Stopped");
        private static final Status NOT_SAVED = new BasicStatus(STATUS_NOT_SAVED, "Not saved");

        private final String mStringRepresentation;

        private BasicStatus(int status, String stringRepresentation) {
            super(status);
            mStringRepresentation = stringRepresentation;
        }

        @Override
        public int hashCode() {
            return status;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            return ((Status) o).status == status;
        }

        @Override
        public String toString() {
            return mStringRepresentation;
        }
    }
}
