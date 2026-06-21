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
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

/**
 * This application acts as a client that provides data to the SharedFileClientTest.
 */
public class TestActivity extends Activity {

    static final String TAG = "MemoryLimiterTestApp";

    // Self.
    static final String SELF = "com.android.memorylimitertests.apps.memorylimitertestapp";

    // The broadcast receiver for instructions.
    BroadcastReceiver mReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                final String action = intent.getAction();
                if (action.contains(".MEMORY")) {
                    int size = intent.getIntExtra("size", 0);
                    int delay = intent.getIntExtra("delay", 0);
                    Log.i(TAG, "handling memory size " + size + "MB, delay " + delay + "s");
                    if (size > 0) {
                        mGrower.setMemory(size, delay);
                    }
                } else if (action.contains(".EXIT")) {
                    // Hard exit.  The test program is testing how the memory limiter responds to
                    // process exits.
                    Log.i(TAG, "handling exit request");
                    System.exit(0);
                } else {
                    Log.w(TAG, "unexpected intent: " + intent.toString());
                }
            }
        };

    // The display field.
    TextView mDisplayField;

    // The list view.
    ListView mListView;

    // A list of tests: this app can be run interactively.
    Test[] mTests = new Test[] {
        new Test("Add 256MB") {
            void run() {
                mGrower.growMemory(256, 0);
            }
        },
        new Test("Add 2048MB") {
            void run() {
                mGrower.growMemory(2048, 0);
            }
        },
        new Test("Add 4096MB") {
            void run() {
                mGrower.growMemory(4096, 0);
            }
        },
        new Test("Add 6144MB") {
            void run() {
                mGrower.growMemory(6144, 0);
            }
        },
        new Test("Add 8192MB") {
            void run() {
                mGrower.growMemory(8192, 0);
            }
        },
        new Test("Grow forever (but slowly)") {
            void run() {
                mGrower.growMemoryToKill(2);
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

        String mSelf = getPackageName();
        Log.i(TAG, "Package name " + mSelf);

        IntentFilter memFilter = new IntentFilter(SELF + ".MEMORY");
        IntentFilter exitFilter = new IntentFilter(SELF + ".EXIT");
        int flags = Context.RECEIVER_EXPORTED;
        registerReceiver(mReceiver, memFilter, flags);
        registerReceiver(mReceiver, exitFilter, flags);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(mReceiver);
        mGrower.close();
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

    // The class that grow process memory up or down.  All methods are asynchronous and do not
    // block the caller.
    Grower mGrower = new Grower(TAG) {
            @Override
            void status(String msg) {
                updateDisplayField(msg);
            }};
}
