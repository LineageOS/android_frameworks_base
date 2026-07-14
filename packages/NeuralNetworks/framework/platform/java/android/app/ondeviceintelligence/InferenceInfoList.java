/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.ondeviceintelligence;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents a list of {@link InferenceInfo} that can be transferred via Binder, using SharedMemory
 * optimization when the payload size is large.
 */
@Hide
public final class InferenceInfoList implements Parcelable {
    private static final String TAG = "InferenceInfoList";
    private static final int SHARED_MEMORY_THRESHOLD_BYTES = 100 * 1024; // 100 KB

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private List<InferenceInfo> mInferenceInfos;

    @GuardedBy("mLock")
    private final @Nullable SharedMemory mSharedMemory;

    private final int mSharedMemorySize;

    /** Constructs a new {@link InferenceInfoList} wrapping the given list. */
    public InferenceInfoList(@NonNull List<InferenceInfo> inferenceInfos) {
        synchronized (mLock) {
            mInferenceInfos = Objects.requireNonNull(inferenceInfos);
            mSharedMemory = null;
            mSharedMemorySize = -1;
        }
    }

    /** Returns the wrapped list of {@link InferenceInfo}s. */
    @NonNull
    public List<InferenceInfo> getInferenceInfos() {
        synchronized (mLock) {
            if (mInferenceInfos == null) {
                if (mSharedMemorySize >= 0 && mSharedMemory != null) {
                    mInferenceInfos = readInferenceInfosFromSharedMemory();
                }
                if (mInferenceInfos == null) {
                    mInferenceInfos = new ArrayList<>();
                }
            }
            return mInferenceInfos;
        }
    }

    @GuardedBy("mLock")
    private List<InferenceInfo> readInferenceInfosFromSharedMemory() {
        ByteBuffer buffer = null;
        try {
            buffer = mSharedMemory.mapReadOnly();
            byte[] bytes = new byte[mSharedMemorySize];
            buffer.get(bytes);
            Parcel parcel = Parcel.obtain();
            try {
                parcel.unmarshall(bytes, 0, bytes.length);
                parcel.setDataPosition(0);
                return parcel.createTypedArrayList(InferenceInfo.CREATOR);
            } finally {
                parcel.recycle();
            }
        } catch (RuntimeException | ErrnoException e) {
            Log.e(TAG, "Failed to map SharedMemory. InferenceInfo data is lost.", e);
            return null;
        } finally {
            if (buffer != null) {
                SharedMemory.unmap(buffer);
            }
            mSharedMemory.close();
        }
    }

    @Override
    public int describeContents() {
        return Parcelable.CONTENTS_FILE_DESCRIPTOR;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        synchronized (mLock) {
            if (mInferenceInfos == null && mSharedMemory != null) {
                dest.writeInt(mSharedMemorySize);
                dest.writeTypedObject(mSharedMemory, flags);
                return;
            }

            List<InferenceInfo> inferenceInfos = getInferenceInfos();
            byte[] bytes = serializeInferenceInfos(inferenceInfos);
            if (bytes.length > SHARED_MEMORY_THRESHOLD_BYTES) {
                SharedMemory sharedMemory = writeInferenceInfosToSharedMemory(bytes);
                if (sharedMemory != null) {
                    try {
                        dest.writeInt(bytes.length);
                        dest.writeTypedObject(sharedMemory, flags);
                    } finally {
                        sharedMemory.close();
                    }
                    return;
                }
            }
            dest.writeInt(-1);
            dest.writeTypedList(inferenceInfos);
        }
    }

    @Nullable
    private SharedMemory writeInferenceInfosToSharedMemory(byte[] bytes) {
        SharedMemory sharedMemory = null;
        ByteBuffer buffer = null;
        try {
            sharedMemory = SharedMemory.create(/* debugName= */ "InferenceInfoList", bytes.length);
            buffer = sharedMemory.mapReadWrite();
            buffer.put(bytes);
            SharedMemory.unmap(buffer);
            buffer = null;
            sharedMemory.setProtect(OsConstants.PROT_READ);
            return sharedMemory;
        } catch (RuntimeException | ErrnoException e) {
            Log.e(TAG, "Failed to create SharedMemory", e);
            if (sharedMemory != null) {
                sharedMemory.close();
            }
            return null;
        } finally {
            if (buffer != null) {
                SharedMemory.unmap(buffer);
            }
        }
    }

    public static final @NonNull Creator<InferenceInfoList> CREATOR =
            new Creator<InferenceInfoList>() {
                @Override
                public InferenceInfoList createFromParcel(Parcel in) {
                    return new InferenceInfoList(in);
                }

                @Override
                public InferenceInfoList[] newArray(int size) {
                    return new InferenceInfoList[size];
                }
            };

    private InferenceInfoList(Parcel in) {
        synchronized (mLock) {
            int size = in.readInt();
            if (size >= 0) {
                mSharedMemorySize = size;
                mSharedMemory = in.readTypedObject(SharedMemory.CREATOR);
                mInferenceInfos = null;
            } else {
                mSharedMemorySize = -1;
                mSharedMemory = null;
                List<InferenceInfo> inferenceInfos = new ArrayList<>();
                in.readTypedList(inferenceInfos, InferenceInfo.CREATOR);
                mInferenceInfos = inferenceInfos;
            }
        }
    }

    private byte[] serializeInferenceInfos(List<InferenceInfo> inferenceInfos) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedList(inferenceInfos);
            return parcel.marshall();
        } finally {
            parcel.recycle();
        }
    }
}
