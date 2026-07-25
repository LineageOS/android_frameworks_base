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

package android.util.apk;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.system.ErrnoException;
import android.system.Os;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Abstraction for reading APK contents from a {@link FileChannel} and optional
 * {@link FileDescriptor}.
 *
 * <p>Supports constructing from a {@link RandomAccessFile}, a {@link FileDescriptor}, or a
 * {@link FileChannel}.
 *
 * @hide
 */
class ApkChannel implements AutoCloseable {
    private final FileChannel mChannel;
    private final FileDescriptor mFd;
    private final AutoCloseable mCloseable;

    private ApkChannel(@NonNull FileChannel channel, @Nullable FileDescriptor fd,
            @Nullable AutoCloseable closeable) {
        mChannel = channel;
        mFd = fd;
        mCloseable = closeable;
    }

    @NonNull
    public static ApkChannel of(@NonNull RandomAccessFile raf) {
        FileDescriptor fd = null;
        try {
            fd = raf.getFD();
        } catch (IOException ignored) {
        }
        return new ApkChannel(raf.getChannel(), fd, null /* closeable */);
    }

    @NonNull
    public static ApkChannel of(@NonNull FileChannel channel) {
        return new ApkChannel(channel, null /* fd */, null /* closeable */);
    }

    @NonNull
    public static ApkChannel of(@NonNull FileChannel channel, @Nullable FileDescriptor fd) {
        return new ApkChannel(channel, fd, null /* closeable */);
    }

    @NonNull
    public static ApkChannel open(@NonNull FileDescriptor fd) throws IOException {
        try {
            FileDescriptor dupFd = Os.dup(fd);
            FileInputStream fis = new FileInputStream(dupFd);
            return new ApkChannel(fis.getChannel(), dupFd, fis);
        } catch (ErrnoException e) {
            throw new IOException("Failed to dup file descriptor", e);
        }
    }

    @NonNull
    public FileChannel getChannel() {
        return mChannel;
    }

    @Nullable
    public FileDescriptor getFD() {
        return mFd;
    }

    public long size() throws IOException {
        return mChannel.size();
    }

    public long position() throws IOException {
        return mChannel.position();
    }

    public FileChannel position(long newPosition) throws IOException {
        return mChannel.position(newPosition);
    }

    public int read(ByteBuffer dst) throws IOException {
        return mChannel.read(dst);
    }

    public void readFully(@NonNull ByteBuffer dst) throws IOException {
        while (dst.hasRemaining()) {
            int bytesRead = mChannel.read(dst);
            if (bytesRead == -1) {
                throw new java.io.EOFException("EOF reached before buffer was fully filled");
            }
        }
    }

    public void readFully(@NonNull ByteBuffer dst, long position) throws IOException {
        long currentPosition = position;
        while (dst.hasRemaining()) {
            int bytesRead = mChannel.read(dst, currentPosition);
            if (bytesRead == -1) {
                throw new java.io.EOFException("EOF reached before buffer was fully filled");
            }
            currentPosition += bytesRead;
        }
    }

    @Override
    public void close() throws Exception {
        if (mCloseable != null) {
            mCloseable.close();
        }
    }
}

