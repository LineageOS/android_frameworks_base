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

package android.view.contentcapture;

import static android.view.contentcapture.flags.Flags.FLAG_CCAPI_NEXT_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.internal.annotations.VisibleForTesting;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * A captured frame of the Content Capture node tree that is backed by a private, local
 * direct {@link ByteBuffer} allocated in the service process space.
 *
 * <p>This frame operates completely disconnected from the double-buffering synchronization
 * locks and does not hold any system read locks. It can be read and traversed asynchronously
 * on background threads without blocking system updates or skipping intermediate frames.
 */
@FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
@SystemApi
public final class LocalContentCaptureFrame extends ContentCaptureFrame implements Parcelable {

    /**
     * Hidden constructor used to initialize the frame copy.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @Hide
    public LocalContentCaptureFrame(
            @NonNull ContentCaptureSingleBuffer singleBuffer, int version) {
        super(singleBuffer, version);
    }

    /**
     * Returns whether this frame is currently active.
     *
     * <p>Note that calling this method is not necessary for a {@link LocalContentCaptureFrame}, as
     * it always returns {@code true}. A local frame is backed by a standalone heap copy of the
     * memory buffer and remains valid indefinitely.
     *
     * @return true always.
     */
    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    @Hide
    public void checkIsActive() {
        // Local frames are never closed/deactivated manually
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(getVersion());
        ByteBuffer sourceBuf = mSingleBuffer.getBuffer();
        int capacity = sourceBuf.capacity();
        byte[] bytes = new byte[capacity];
        ByteBuffer duplicate = sourceBuf.duplicate();
        duplicate.clear();
        duplicate.get(bytes);
        dest.writeBlob(bytes);
    }

    public static final @NonNull Parcelable.Creator<LocalContentCaptureFrame> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public LocalContentCaptureFrame createFromParcel(@NonNull Parcel in) {
                    int version = in.readInt();
                    byte[] bytes = in.readBlob();
                    if (bytes == null) {
                        throw new IllegalArgumentException("Payload bytes are null");
                    }
                    ByteBuffer copyBuf = ByteBuffer.allocateDirect(bytes.length)
                            .order(ByteOrder.nativeOrder());
                    copyBuf.put(bytes);
                    copyBuf.clear();
                    ContentCaptureSingleBuffer singleBufferCopy = new ContentCaptureSingleBuffer(
                            copyBuf, 0, null, null, null, null, false);
                    return new LocalContentCaptureFrame(singleBufferCopy, version);
                }

                @Override
                public LocalContentCaptureFrame[] newArray(int size) {
                    return new LocalContentCaptureFrame[size];
                }
            };
}
