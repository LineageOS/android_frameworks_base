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

    // The display field.
    private TextView mDisplayField;

    // The list view.
    private ListView mListView;

    // The memory-grower.
    private Grower mGrower;

    private static final long MB = 1024L * 1024;

    // A list of tests: this app can be run interactively.  All growth must be in multiples of
    // 10MB.
    private Test[] mTests = new Test[] {
        new Test("Add 250MB") {
            void run() {
                mGrower.growMemory(250 * MB, 0);
            }
        },
        new Test("Add 2000MB") {
            void run() {
                mGrower.growMemory(2000 * MB, 0);
            }
        },
        new Test("Add 4000MB") {
            void run() {
                mGrower.growMemory(4000 * MB, 0);
            }
        },
        new Test("Add 6000MB") {
            void run() {
                mGrower.growMemory(6000 * MB, 0);
            }
        },
        new Test("Add 8000MB") {
            void run() {
                mGrower.growMemory(8000 * MB, 0);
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
        mGrower = new Grower(this, mSelf, TAG);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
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
}
