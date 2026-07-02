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

package com.android.server.security.trusttoken;

import android.os.CancellationSignal;

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import platform.test.runner.parameterized.Parameter;
import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.Arrays;
import java.util.Collection;

/** Benchmarks for TrustTokenMasterKey. */
@RunWith(ParameterizedAndroidJunit4.class)
public final class TrustTokenMasterKeyBenchmark {
    private static final String MASTER_KEY_PREFIX = "trust_token_test_";

    /** Returns the test parameters. */
    @Parameters(name = "{0}_keys")
    public static Collection<Object[]> data() {
        return Arrays.asList(new Object[][] {{100}, {500}, {1000}, {1500}, {3000}, {5000}});
    }

    @Parameter public int mNumberOfKeys;

    @Rule public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    TrustTokenMasterKey mMasterKey;

    @Before
    public void setUp() {
        mMasterKey = TrustTokenMasterKey.generateMasterKey(MASTER_KEY_PREFIX);
    }

    @Test
    public void generate_keys() {
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            mMasterKey.generatePerTokenKeys(mNumberOfKeys, new CancellationSignal());
        }
    }
}
