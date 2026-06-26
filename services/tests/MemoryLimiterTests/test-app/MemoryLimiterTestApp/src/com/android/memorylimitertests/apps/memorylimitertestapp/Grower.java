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

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SharedMemory;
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
public class Grower implements AutoCloseable {

    // 1M
    private static final int MB = 1024 * 1024;

    // The block size.  Memory growth requests are truncated to the block size.  The value is
    // public so that clients can compile against it.  The value must fit with an int.
    public static final int BLOCK_SIZE = 10 * MB;

    // The context in which this Grower lives.
    final Context mContext;

    // The memory that is currently in use.  This is implemented as a list of 1M arrays.  There
    // is no reason to be fast or efficient.  The array is merely holding memory to bloat the
    // application.
    final ArrayList<Block> mMemory = new ArrayList<>();

    // The log tag.  Unlike most classes, this is supplied by the constructor.
    final String mTag;

    // The receiver for growth commands.
    final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (action.contains(".MEMORY")) {
                long size = intent.getLongExtra("size", 0);
                long delay = intent.getLongExtra("delay", 0);
                Log.i(mTag, String.format("handling memory size=%d delay=%d", size, delay));
                setMemory(size, delay);
            } else if (action.contains(".EXIT")) {
                // Hard exit.  The test program is testing how the memory limiter responds to
                // process exits.
                Log.i(mTag, "handling exit request");
                System.exit(0);
            } else {
                Log.w(mTag, "unexpected intent: " + intent.toString());
            }
        }
    };

    // An executor for adjusting memory.  The thread pool consists of a single thread, which
    // serializes jobs.  All memory growth happens asynchronously with respect to the application
    // main thread.
    final ExecutorService mMemoryService = Executors.newFixedThreadPool(1);

    Grower(Context context, String self, String tag) {
        mContext = context;
        mTag = tag;

        IntentFilter memFilter = new IntentFilter(self + ".MEMORY");
        IntentFilter exitFilter = new IntentFilter(self + ".EXIT");
        int flags = Context.RECEIVER_EXPORTED;
        mContext.registerReceiver(mReceiver, memFilter, flags);
        mContext.registerReceiver(mReceiver, exitFilter, flags);
    }

    public void close() {
        while (mMemory.size() > 0) {
            deleteBlock();
        }
        mMemoryService.shutdownNow();
        mContext.unregisterReceiver(mReceiver);
    }

    // Convert blocks to MB.
    private int blocksToMb(int blocks) {
        return (blocks * BLOCK_SIZE) / MB;
    }

    // A function that is called to report status.  The default logs the message; override for
    // fancier UX.
    void status(String msg) {
        Log.i(mTag, msg);
    }

    // Report progress on growth.
    void reportSize() {
        status(String.format("%dMB", blocksToMb(mMemory.size())));
    }

    // One block of bloat memory. This class exists primarily to wrap the close() method.
    private static class Block {
        final int mBytes;
        final SharedMemory mShared;
        final ByteBuffer mBuffer;

        Block(int bytes) throws ErrnoException {
            mBytes = bytes;
            mShared = SharedMemory.create(null, bytes);
            mBuffer = mShared.mapReadWrite();
            tickle();
        }

        void close() {
            SharedMemory.unmap(mBuffer);
            mShared.close();
        }

        // Touch the memory, forcing it out of swap.
        void tickle() {
            for (int i = 0; i < mBytes; i++) {
                mBuffer.put(i, (byte) ThreadLocalRandom.current().nextInt(0, 256));
            }
        }
    }

    // Add a block to the bloat memory.  Allocation is in native memory to avoid JVM restrictions.
    // The direct arrays are filled with random numbers to make compaction in zram inefficient.
    private void addBlock() throws ErrnoException {
        mMemory.add(new Block(BLOCK_SIZE));
    }

    // Remove a block from the bloat memory.  The only tricky part is that the shared memory must
    // be closed, or it will linger in the system.
    private void deleteBlock() {
        Block block = mMemory.get(0);
        mMemory.remove(0);
        block.close();
    }

    // Wait for delay milliseconds.  The function throws if the wait was interrupted.
    private void pause(long delayMs) throws InterruptedException {
        if (delayMs > 0) {
            Thread.sleep(delayMs);
        }
    }

    // A special adjustment routine that grows without bound.  This is an infinite loop that exits
    // when the process is killed. This method grows memory with a programmable delay in between.
    // This causes the growth to be slow enough that the application is not killed by a system OOM
    // before the MemoryLimiter can get to it.  The delay has units of milliseconds.
    private void growForeverJob(long delayMs) {
        if (delayMs < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        Log.i(mTag, "Adjusting memory to infinite");
        try {
            while (true) {
                addBlock();
                reportSize();
                pause(delayMs);
            }
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        } catch (InterruptedException e) {
            Log.i(mTag, "Growth interrupted: " + e);
        } finally {
            // This line of code will never execute unless there is some error.
            Log.e(mTag, "Infinite memory growth interrupted");
        }
    }

    void growMemoryToKill(long delayMs) {
        var unused = mMemoryService.submit(() -> growForeverJob(delayMs));
    }

    // Add size bytes to the bloat memory.  The size is rounded down to a multiple of BLOCK_SIZE.
    // The delay has units of milliseconds and is the time between block allocations.
    private void growMemoryJob(long size, long delayMs) {
        if (size < 0) {
            throw new IllegalArgumentException("size must be non-negative");
        }
        if (delayMs < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        final int blocks = (int) (size / BLOCK_SIZE);
        Log.i(mTag, String.format("MEMORY: growing memory by %dMB, delay=%dms",
                        blocksToMb(blocks), delayMs));

        try {
            status(String.format("Adding %dMB", blocksToMb(blocks)));
            for (int i = 0; i < blocks; i++) {
                addBlock();
                reportSize();
                pause(delayMs);
            }
            reportSize();
            Log.i(mTag, String.format("MEMORY: grew to %dMB", blocksToMb(mMemory.size())));
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        } catch (InterruptedException e) {
            Log.i(mTag, "Growth interrupted: " + e);
        }
    }

    void growMemory(long size, long delayMs) {
        var unused = mMemoryService.submit(() -> growMemoryJob(size, delayMs));
    }

    // Change the bloat memory to be <size> bytes.  The target is absolute, not relative, so bloat
    // memory can be released.  The size is rounded down to a multiple of BLOCK_SIZE. The delay
    // has units of milliseconds and is the time between allocations.
    private void setMemoryJob(long size, long delayMs) {
        if (size < 0) {
            throw new IllegalArgumentException("size must be non-negative");
        }
        if (delayMs < 0) {
            throw new IllegalArgumentException("delay must be non-negative");
        }

        final int blocks = (int) (size / BLOCK_SIZE);
        Log.i(mTag, String.format("MEMORY: setting memory to %dMB, delay=%dms",
                blocksToMb(blocks), delayMs));

        while (mMemory.size() > blocks) {
            deleteBlock();
        }
        try {
            for (int j = mMemory.size(); j < blocks; j++) {
                addBlock();
                pause(delayMs);
            }
            reportSize();
            Log.i(mTag, String.format("MEMORY: set to %dMB", blocksToMb(mMemory.size())));
        } catch (ErrnoException e) {
            Log.e(mTag, "Growth interrupted: " + e);
            status("ERROR");
        } catch (InterruptedException e) {
            Log.i(mTag, "Growth interrupted: " + e);
        }
    }

    void setMemory(long size, long delayMs) {
        var unused = mMemoryService.submit(() -> setMemoryJob(size, delayMs));
    }
}
