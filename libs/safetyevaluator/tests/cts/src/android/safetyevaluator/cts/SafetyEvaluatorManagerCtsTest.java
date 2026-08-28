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

package android.safetyevaluator.cts;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.res.Resources;
import android.text.TextUtils;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;

import com.android.extensions.safetyevaluator.SafetyEvaluatorExtensions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** CTS device tests for Safety Evaluator platform integration. */
@MediumTest
@RunWith(AndroidJUnit4.class)
public class SafetyEvaluatorManagerCtsTest {

    private Context mContext;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        int resId =
                Resources.getSystem()
                        .getIdentifier("config_defaultSafetyEvaluatorService", "string", "android");
        String defaultService = resId > 0 ? Resources.getSystem().getString(resId) : null;
        assumeTrue(
                "Safety Evaluator service is not configured on this device",
                !TextUtils.isEmpty(defaultService));
    }

    @Test
    public void testSafetyEvaluatorExtensions_isAvailableWhenEnabled() {
        SafetyEvaluatorExtensions extensions = SafetyEvaluatorExtensions.getInstance(mContext);
        assertThat(extensions).isNotNull();
    }

    @Test
    public void testSafetyEvaluatorExtensions_getVersion() {
        assertThat(SafetyEvaluatorExtensions.getVersion()).isAtLeast(1);
    }
}
