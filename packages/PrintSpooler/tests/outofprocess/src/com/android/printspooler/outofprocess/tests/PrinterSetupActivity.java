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

package com.android.printspooler.outofprocess.tests;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.print.PrinterInfo;

/** Activity used to simulate printer setup. */
public class PrinterSetupActivity extends Activity {
    /** Lock for {@link #sCallback} */
    private static final Object sLock = new Object();

    /** Currently registered callback for _all_ setup activities. */
    private static PrinterSetupCallback sCallback = null;

    /**
     * Set a new callback called when the setup activity is launched.
     *
     * @param callback The new callback or null, if the callback should be unregistered.
     */
    public static void setCallback(PrinterSetupCallback callback) {
        synchronized (sLock) {
            sCallback = callback;
        }
    }

    /** Callback executed for this activity. Set via {@link #setCallBack}. */
    public interface PrinterSetupCallback {
        /** Called during onCreate. */
        PrinterInfo executePrinterSetupActivity();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent result = new Intent();

        int code = getIntent().getIntExtra("INTENT_RESULT_CODE", Activity.RESULT_OK);

        synchronized (sLock) {
            if (sCallback != null) {
                PrinterInfo printer = sCallback.executePrinterSetupActivity();
                if (printer != null) {
                    result.putExtra("INTENT_EXTRA_PRINTER", printer);
                }
            }
        }

        if (getIntent().hasExtra("INTENT_RESULT_CODE")) {
            if (result.hasExtra("INTENT_EXTRA_PRINTER")) {
                setResult(code, result);
            } else {
                setResult(code);
            }
        }
        finish();
    }
}
