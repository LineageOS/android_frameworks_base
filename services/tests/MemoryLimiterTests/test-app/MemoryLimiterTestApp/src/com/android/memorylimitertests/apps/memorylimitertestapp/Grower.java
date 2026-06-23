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

package com.android.memorylimitertests.apps.memorylimitertestapp;

import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.util.Log;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A class that can add or remove "bloat" memory to a process.  The memory is all native so it can
 * grow without hitting the JVM heap limits.
 */
class Grower implements AutoCloseable {

    // 1M
    static final int MEG = 1024 * 1024;

    // The scale: blocks are 10MB in size.
    final int mScale = 10;

    // The memory that is currently in use.  This is implemented as a list of 1M arrays.  There
    // is no reason to be fast or efficient.  The array is merely holding memory to bloat the
    // application.
    final ArrayList<SharedMemory> mMemory = new ArrayList<>();

    // The log tag.  Unlike most classes, this is supplied by the constructor.
    final String mTag;

    // An executor for adjusting memory.  The thread pool consists of a single thread, which
    // serializes jobs.  All memory growth happens asynchronously.
    ExecutorService mMemoryService = Executors.newFixedThreadPool(1);

    Grower(String tag) {
        mTag = tag;
    }

    public void close() {
        while (mMemory.size() > 0) {
            deleteBlock();
        }
        mMemoryService.shutdown();
    }

    // A function that is called to report status.  The default logs the message; override for
    // fancier UX.
    void status(String msg) {
        Log.i(mTag, msg);
    }

    // Report progress on growth.
    void reportSize() {
        status(String.format("%dMB", mMemory.size() * mScale));
    }

    // Add a block to the bloat memory.  Allocation is in native memory to avoid JVM restrictions.
    // The direct arrays are filled with random numbers to make compaction in zram inefficient.
    private void addBlock() throws ErrnoException {
        final int bytes = mScale * MEG;
        SharedMemory mem = SharedMemory.create(null, bytes);
        ByteBuffer b = mem.mapReadWrite();
        for (int i = 0; i < bytes; i++) {
            b.put(i, (byte) ThreadLocalRandom.current().nextInt(0, 256));
        }
        mMemory.add(mem);
    }

    // Remove a block from the bloat memory.  The only tricky part is that the shared memory must
    // be closed, or it will linger in the system.
    private void deleteBlock() {
        SharedMemory mem = mMemory.get(0);
        mMemory.remove(0);
        mem.close();
    }

    // Wait for delay seconds.  Ignore exceptions.  The delay can be zero.
    private void wait(int delay) {
        if (delay > 0) {
            SystemClock.sleep(delay);
        }
    }

    // A special adjustment routine that grows without bound.  This is an infinite loop that exits
    // when the process is killed. This method grows memory in 10MB chunks with a programmable
    // delay in between.  This causes the growth to be slow enough that the application is not
    // killed by a system OOM before the MemoryLimiter can get to it.
    void growForeverJob(int delay) {
        if (delay < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        Log.i(mTag, "Adjusting memory to infinite");
        try {
            while (true) {
                addBlock();
                reportSize();
                wait(delay);
            }
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        } finally {
            // This line of code will never execute unless there is some error.
            Log.e(mTag, "Infinite memory growth interrupted");
        }
    }

    void growMemoryToKill(int delay) {
        var unused = mMemoryService.submit(() -> growForeverJob(delay));
    }

    // Add <size>MB to the bloat memory.  The delay has units of seconds and is the time between
    // block allocations.
    void growMemoryJob(int size, int delay) {
        if (size < 0) {
            throw new IllegalArgumentException("size must be non-negative");
        }
        if (delay < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        final int blocks = size / mScale;
        Log.i(mTag, String.format("Growing memory by %dMB, delay=%ds", size, delay));

        try {
            status(String.format("Adding %dMB", size));
            for (int i = 0; i < blocks; i++) {
                addBlock();
                reportSize();
                wait(delay);
            }
            reportSize();
            Log.i(mTag, String.format("Memory set to %dMB (%d blocks)", size, mMemory.size()));
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        }
    }

    void growMemory(int size, int delay) {
        var unused = mMemoryService.submit(() -> growMemoryJob(size, delay));
    }

    // Change the bloat memory to <size> MB.  The target is absolute, not relative.  The delay has
    // units of seconds and is the time between allocations.
    void setMemoryJob(int size, int delay) {
        if (size < 0) {
            throw new IllegalArgumentException("size must be non-negative");
        }
        if (delay < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        Log.i(mTag, String.format("Adjusting memory to %dMB, delay=%ds", size, delay));
        final int blocks = size / mScale;

        while (mMemory.size() > blocks) {
            deleteBlock();
        }
        try {
            for (int j = mMemory.size(); j < blocks; j++) {
                addBlock();
                wait(delay);
            }
            reportSize();
            Log.i(mTag, String.format("Memory set to %dMB (%d blocks)", size, mMemory.size()));
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        }
    }

    void setMemory(int size, int delay) {
        var unused = mMemoryService.submit(() -> setMemoryJob(size, delay));
    }
}
