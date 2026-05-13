/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.app.Activity;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * This application acts as a client that provides data to the SharedFileClientTest.
 */
public class TestActivity extends Activity {

    static final String TAG = "MemoryLimiterTestApp";

    // Self.
    static final String SELF = "com.android.memorylimitertests.apps.memorylimitertestapp";

    // The broadcast receiver for instructions.
    ClientTestReceiver mReceiver;

    // The display field.
    TextView mDisplayField;

    // The list view.
    ListView mListView;

    // A list of tests: this app can be run interactively.
    Test[] mTests = new Test[] {
        new Test("Add 256MB") {
            void run() {
                growMemory(256, 0);
            }
        },
        new Test("Add 2048MB") {
            void run() {
                growMemory(2048, 0);
            }
        },
        new Test("Add 4096MB") {
            void run() {
                growMemory(4096, 0);
            }
        },
        new Test("Add 6144MB") {
            void run() {
                growMemory(6144, 0);
            }
        },
        new Test("Add 8192MB") {
            void run() {
                growMemory(8192, 0);
            }
        },
        new Test("Grow forever (but slowly)") {
            void run() {
                growMemoryToKill(2);
            }
        },
    };

    abstract static class Test {
        String mName;
        Test(String n) {
            mName = n;
        }
        abstract void run();
    }

    // An executor for adjusting memory.  The thread pool consists ofa single thread, which
    // serializes jobs.
    ExecutorService mMemoryService = Executors.newFixedThreadPool(1);

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);

        setContentView(R.layout.activity_test);
        mDisplayField = findViewById(R.id.display_field);
        mListView = findViewById(android.R.id.list);

        String[] labels = new String[mTests.length];
        for (int i = 0; i < mTests.length; i++) {
            labels[i] = mTests[i].mName;
        }
        mListView.setAdapter(new ArrayAdapter<String>(this,
                R.layout.test_list_item, labels));

        updateDisplayField("0MB");

        mListView.setOnItemClickListener((parent, view, position, id) -> {
            Test t = mTests[position];
            Log.e(TAG, "Test: " + t.mName);
            t.run();
        });

        mReceiver = new ClientTestReceiver(this);
        IntentFilter memFilter = new IntentFilter(SELF + ".MEMORY");
        IntentFilter exitFilter = new IntentFilter(SELF + ".EXIT");
        int flags = Context.RECEIVER_EXPORTED;
        registerReceiver(mReceiver, memFilter, flags);
        registerReceiver(mReceiver, exitFilter, flags);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mReceiver != null) {
            unregisterReceiver(mReceiver);
        }
    }

    // 1M
    static final int MEG = 1024 * 1024;

    // The memory that is currently in use.  This is implemented as a list of 1M arrays.  There
    // is no reason to be fast or efficient.  The array is merely holding memory to bloat the
    // application.
    final ArrayList<ByteBuffer> mMemory = new ArrayList<>();

    private void reportSize(int scale) {
        updateDisplayField(String.format("%dMB", mMemory.size() * scale));
    }

    private void addBlock(int bytes) throws ErrnoException {
        SharedMemory mem = SharedMemory.create(null, bytes);
        ByteBuffer b = mem.mapReadWrite();
        for (int i = 0; i < bytes; i++) {
            b.put(i, (byte) ThreadLocalRandom.current().nextInt(0, 256));
        }
        mMemory.add(b);
    }

    // Wait for delay seconds.  Ignore exceptions.  The delay can be zero.
    private void wait(int delay) {
        if (delay > 0) {
            try {
                Thread.sleep(delay * 1000);
            } catch (InterruptedException e) {
                // Meh.  Ignore and keep going.
            }
        }
    }

    // A special adjustment routine that grows without bound.  This is an infinite loop that exits
    // when the process is killed.  This growth method allocates shared memory rather than rather
    // than direct byte buffers.  The shared memory does not contribute to the JVM heap and can,
    // therefore, grow past the heap limit.
    //
    // This method grows memory in 10MB chunks with a small delay in between.  This causes the
    // growth to be slow enough that the application is not killed by a system OOM before the
    // MemoryLimiter can get to it.
    void adjustMemoryToKill(int delay) {
        final int scale = 10;
        final int bytes = scale * MEG;
        Log.i(TAG, "Adjusting memory to infinite");
        try {
            while (true) {
                addBlock(bytes);
                reportSize(scale);
                wait(delay);
            }
        } catch (ErrnoException e) {
            Log.e(TAG, "Growth interrupted: " + e);
            updateDisplayField("ERROR");
        } finally {
            // This line of code will never execute unless there is some error.
            Log.e(TAG, "Infinite memory growth interrupted");
        }
    }

    // Change the bloat memory to <size> units. The units are 1M.  The target is absolute, not
    // relative.  The delay has units of seconds and is the time between 1M allocations.
    // Allocation is in native memory to avoid JVM restrictions.  The direct arrays are filled
    // with random numbers to make compaction in zram inefficient.
    // As a special case, a size of 0 means "grow forever".
    void adjustMemory(int size, int delay) {
        final int scale = 10;
        final int bytes = scale * MEG;
        final int blocks = size / scale;

        Log.i(TAG, String.format("Adjusting memory to %dMB, delay=%ds", blocks, delay));

        try {
            updateDisplayField(String.format("Adding %dMB", size));
            for (int i = 0; i < blocks; i++) {
                addBlock(bytes);
                reportSize(scale);
                wait(delay);
            }
            reportSize(scale);
            Log.i(TAG, String.format("Memory set to %dMB (%d blocks)", size, mMemory.size()));
        } catch (ErrnoException e) {
            Log.e(TAG, "Growth interrupted: " + e);
            updateDisplayField("ERROR");
        }
    }

    // Change the bloat memory to <size> units. The units are 1M.  The target is absolute, not
    // relative.  The delay has units of seconds and is the time between 1M allocations.
    // Allocation is in native memory to avoid JVM restrictions.  The direct arrays are filled
    // with random numbers to make compaction in zram inefficient.
    // As a special case, a size of 0 means "grow forever".
    void adjustMemoryUpDown(int size, int delay) {
        final int scale = 10;
        final int bytes = scale * MEG;
        final int blocks = size / scale;

        Log.i(TAG, String.format("Adjusting memory to %dMB, delay=%ds", blocks, delay));

        updateDisplayField(String.format("Adding %dMB", size));
        while (mMemory.size() > blocks) {
            mMemory.remove(0);
        }
        try {
            for (int j = mMemory.size(); j < blocks; j++) {
                addBlock(bytes);
                wait(delay);
            }
            reportSize(scale);
            Log.i(TAG, String.format("Memory set to %dMB (%d blocks)", size, mMemory.size()));
        } catch (ErrnoException e) {
            Log.e(TAG, "Growth interrupted: " + e);
            updateDisplayField("ERROR");
        }
    }

    void setMemory(int size, int delay) {
        // Adjust the memory in a separate thread.  The allocations may take some time, and that
        // can lead to an ANR if synchronous with the broadcast intent reply.
        Runnable myTask = () -> {
            adjustMemoryUpDown(size, delay);
        };

        // Submit the task for execution.  The Future<> is discarded.
        mMemoryService.submit(myTask);
    }

    void growMemoryToKill(int delay) {
        // Adjust the memory in a separate thread to avoid an input ANR.
        Runnable myTask = () -> {
            adjustMemoryToKill(delay);
        };

        // Submit the task for execution.  The Future<> is discarded.
        mMemoryService.submit(myTask);
    }

    void growMemory(int size, int delay) {
        // Adjust the memory in a separate thread to avoid an input ANR.
        Runnable myTask = () -> {
            adjustMemory(size, delay);
        };

        // Submit the task for execution.  The Future<> is discarded.
        mMemoryService.submit(myTask);
    }

    /**
     * Updates the display field text. Must be safe to call from any thread.
     */
    public void updateDisplayField(String text) {
        runOnUiThread(() -> {
            if (mDisplayField != null) {
                mDisplayField.setText(text);
            }
        });
    }
}
