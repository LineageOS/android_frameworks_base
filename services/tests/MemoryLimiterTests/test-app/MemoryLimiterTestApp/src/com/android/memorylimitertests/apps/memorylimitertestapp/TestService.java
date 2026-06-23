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

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;
import android.util.Log;

public class TestService extends Service {
    private static final String TAG = "MemoryLimiterTestService";

    String mSelf = "";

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


    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String mSelf = getPackageName() + ":extra";

        IntentFilter memFilter = new IntentFilter(mSelf + ".MEMORY");
        IntentFilter exitFilter = new IntentFilter(mSelf + ".EXIT");
        int receiverFlags = Context.RECEIVER_EXPORTED;
        registerReceiver(mReceiver, memFilter, receiverFlags);
        registerReceiver(mReceiver, exitFilter, receiverFlags);

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        unregisterReceiver(mReceiver);
        mGrower.close();
    }

    // The class that grow process memory up or down.  All methods are asynchronous and do not
    // block the caller.
    Grower mGrower = new Grower(TAG);
}
