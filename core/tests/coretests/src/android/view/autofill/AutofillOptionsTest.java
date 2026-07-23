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

package android.view.autofill;

import android.content.AutofillOptions;
import android.os.Parcel;
import android.util.Log;

import com.google.common.truth.Expect;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Test for {@link AutofillOptions}, which is in {@code android.content}, but we put it in
 * this directory so we can easily run it
 */
@RunWith(JUnit4.class)
public class AutofillOptionsTest {
    @Rule
    public Expect mExpect = Expect.create();

    @Test
    public void testInstantiation() {
        AutofillOptions options = new AutofillOptions(Log.VERBOSE, true);

        mExpect.that(options.loggingLevel).isEqualTo(Log.VERBOSE);
        mExpect.that(options.compatModeEnabled).isTrue();
    }

    @Test
    public void testParceling() {
        AutofillOptions options = new AutofillOptions(Log.VERBOSE, true);

        Parcel p = Parcel.obtain();
        try {
            options.writeToParcel(p, 0);
            p.setDataPosition(0);

            var options2 = AutofillOptions.CREATOR.createFromParcel(p);

            mExpect.that(options2.loggingLevel).isEqualTo(Log.VERBOSE);
            mExpect.that(options2.compatModeEnabled).isTrue();
        } finally {
            p.recycle();
        }
    }

    @Test
    public void testDump() {
        AutofillOptions options = new AutofillOptions(Log.VERBOSE, true);

        // Make sure toString / dump are callable and returns non-empty
        mExpect.that(options.toString()).isNotEmpty();

        var stringWriter = new StringWriter();
        var printWriter = new PrintWriter(stringWriter);

        options.dumpShort(printWriter);
        mExpect.that(stringWriter.toString()).isNotEmpty();
    }
}
