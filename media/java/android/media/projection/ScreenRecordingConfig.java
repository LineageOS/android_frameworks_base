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
package android.media.projection;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.media.projection.flags.Flags;

import java.util.Objects;

/**
 * Configuration parameters for requesting a system-managed screen recording via
 * {@link MediaProjectionManager#startScreenRecorder(ScreenRecordingConfig)}.
 */
@FlaggedApi(Flags.FLAG_SCREEN_RECORDING_AS_A_SERVICE)
public final class ScreenRecordingConfig implements Parcelable {
    private final Uri mCustomSaveLocationUri;
    private final PendingIntent mCompletionIntent;

    private ScreenRecordingConfig(Uri customSaveLocationUri, PendingIntent completionIntent) {
        this.mCustomSaveLocationUri = customSaveLocationUri;
        this.mCompletionIntent = completionIntent;
    }

    private ScreenRecordingConfig(Parcel in) {
        mCustomSaveLocationUri = in.readTypedObject(Uri.CREATOR);
        mCompletionIntent = in.readTypedObject(PendingIntent.CREATOR);
    }

    /**
     * Returns the optional content resolver Uri used to store the screen recording.
     *
     * <p>If this is omitted (or returns {@code null}), the output video will be saved
     * to the default system screen recording location. To receive the URI of the saved
     * video, the caller needs to set a mutable completion {@link PendingIntent} using
     * {@link PendingIntent#FLAG_MUTABLE}. The system will attach the URI to the payload intent
     * data field (retrievable via {@link Intent#getData()}) when firing the completion intent.
     *
     * <p><b>Output Format</b>: The active system recorder writes the captured video directly
     * to the file descriptor of this Uri, completely ignoring the file extension. The
     * output video format is determined by the system recorder, but it is guaranteed to be
     * a standard format that is playable and decodable on the device itself. Callers
     * should programmatically inspect the actual MIME type of the written file
     * post-recording before processing or sharing.
     */
    @Nullable
    public Uri getCustomSaveLocationUri() {
        return mCustomSaveLocationUri;
    }

    /**
     * Returns the intent fired by the system to notify the calling application once the
     * recording is finished.
     *
     * @see Builder#setCompletionIntent(PendingIntent)
     */
    @Nullable
    public PendingIntent getCompletionIntent() {
        return mCompletionIntent;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ScreenRecordingConfig that = (ScreenRecordingConfig) o;
        return Objects.equals(mCustomSaveLocationUri, that.mCustomSaveLocationUri)
                && Objects.equals(mCompletionIntent, that.mCompletionIntent);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mCustomSaveLocationUri, mCompletionIntent);
    }

    @Override
    public String toString() {
        return "ScreenRecordingConfig{"
                + "mCustomSaveLocationUri=" + mCustomSaveLocationUri
                + ", mCompletionIntent=" + mCompletionIntent
                + '}';
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mCustomSaveLocationUri, flags);
        dest.writeTypedObject(mCompletionIntent, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @NonNull
    public static final Creator<ScreenRecordingConfig> CREATOR = new Creator<>() {
        @Override
        public ScreenRecordingConfig createFromParcel(Parcel in) {
            return new ScreenRecordingConfig(in);
        }

        @Override
        public ScreenRecordingConfig[] newArray(int size) {
            return new ScreenRecordingConfig[size];
        }
    };

    /**
     * Builder for {@link ScreenRecordingConfig}.
     */
    @FlaggedApi(Flags.FLAG_SCREEN_RECORDING_AS_A_SERVICE)
    public static final class Builder {
        private Uri mCustomSaveLocationUri;
        private PendingIntent mCompletionIntent;

        public Builder() {
        }

        /**
         * Sets the custom save location URI.
         *
         * <p>If this is omitted, the output video will be saved to the default system
         * screen recording location. To receive the URI of the saved video, the caller
         * needs to set a mutable completion {@link PendingIntent} using
         * {@link PendingIntent#FLAG_MUTABLE}. The system will attach the URI as data to
         * the payload intent when firing the completion intent.
         *
         * <p><b>Output Format</b>: The active system recorder writes the captured video directly
         * to the file descriptor of this Uri, completely ignoring the file extension. The
         * output video format is determined by the system recorder, but it is guaranteed to be
         * a standard format that is playable and decodable on the device itself. Callers
         * should programmatically inspect the actual MIME type of the written file
         * post-recording before processing or sharing.
         *
         * @param uri The custom save location URI. Must not be null.
         * @return This builder.
         */
        @NonNull
        public Builder setCustomSaveLocationUri(@NonNull Uri uri) {
            mCustomSaveLocationUri = Objects.requireNonNull(uri, "uri must not be null");
            return this;
        }

        /**
         * Sets an optional intent to be fired by the system to notify the calling
         * application once the recording is finished.
         *
         * <p>Developers can construct this {@code PendingIntent} to point to an Activity,
         * BroadcastReceiver, or Service in their own app. If omitted, the default system
         * post-recording notification will handle the finished recording. If the caller
         * relies on the default system screen recording location (by not setting a custom save
         * location URI) and wishes to receive the saved video's URI, this {@code PendingIntent}
         * needs to be mutable. For example, to launch an Activity:
         * <pre>
         * Intent intent = new Intent(context, MainActivity.class);
         * PendingIntent pendingIntent = PendingIntent.getActivity(context, 0, intent,
         *         PendingIntent.FLAG_MUTABLE);
         * </pre>
         *
         * <p>The target component can then retrieve the saved video's {@link Uri} from the
         * intent data field via {@link Intent#getData()}.
         *
         * @param intent The intent to fire when the recording finishes. Must not be null.
         * @return This builder.
         */
        @NonNull
        public Builder setCompletionIntent(@NonNull PendingIntent intent) {
            mCompletionIntent = Objects.requireNonNull(intent, "intent must not be null");
            return this;
        }

        /**
         * Builds the {@link ScreenRecordingConfig}.
         */
        @NonNull
        public ScreenRecordingConfig build() {
            return new ScreenRecordingConfig(mCustomSaveLocationUri, mCompletionIntent);
        }
    }
}
