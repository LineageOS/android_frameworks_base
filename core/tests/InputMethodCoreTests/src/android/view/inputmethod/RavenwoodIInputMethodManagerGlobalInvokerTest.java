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

package android.view.inputmethod;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeTrue;

import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Ravenwood-only unit tests for {@link IInputMethodManagerGlobalInvoker} to verify
 * that it safely behaves as a no-op when running on Ravenwood.
 */
@RunWith(AndroidJUnit4.class)
public class RavenwoodIInputMethodManagerGlobalInvokerTest {

    @BeforeClass
    public static void beforeClass() {
        assumeTrue(RavenwoodRule.isOnRavenwood());
    }

    @Test
    public void testServiceIsNull() {
        assertThat(IInputMethodManagerGlobalInvoker.getService()).isNull();
        assertThat(IInputMethodManagerGlobalInvoker.getImeTrackerService()).isNull();
        assertThat(IInputMethodManagerGlobalInvoker.isAvailable()).isFalse();
    }

    @Test
    public void testMethodsDoNotThrow() {
        IInputMethodManagerGlobalInvoker.startImeTrace(null);
        IInputMethodManagerGlobalInvoker.stopImeTrace(null);
    }
}
